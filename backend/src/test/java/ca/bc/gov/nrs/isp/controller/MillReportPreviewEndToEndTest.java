package ca.bc.gov.nrs.isp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The mill report preview from upload to SQL, through the oracle profile's wiring, against H2 in
 * Oracle mode with synthetic reference data. Every preview is checked to leave every row of every
 * table and every sequence as it was.
 *
 * The schema bundle here is a test one: an ESF wrapper whose metadata must come before its
 * content, and an ISP payload that accepts any content. The schema violations here are therefore in
 * the wrapper, and the payload reaches the business rules as the file gives it.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:mill-report-preview-e2e;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql",
      "spring.sql.init.data-locations=classpath:db/mill-report-reference-data.sql",
      "isp.mill-report-xml.schema-files="
          + "mill-report-xml/strict-metadata-schema/esf-strict-metadata.xsd,"
          + "mill-report-xml/any-content-schema/isp-any-content.xsd"
    })
@AutoConfigureMockMvc
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class MillReportPreviewEndToEndTest {

  private static final String PREVIEW = "/api/mill-report-submissions/preview";
  private static final String OWN_CLIENT = "00012345";
  private static final String OTHER_CLIENT = "00067890";
  private static final YearMonth OCTOBER_2026 = YearMonth.of(2026, 10);
  private static final LocalDate OPEN = LocalDate.of(9999, 12, 31);
  private static final String STAFF_ONLY_COMMENT = "Staff-only note about this mill";

  private static final int OWN_MILL_NUMBER = 4200;
  private static final int OTHER_CLIENTS_MILL_NUMBER = 4300;
  private static final int UNKNOWN_MILL_NUMBER = 4301;
  private static final int MILL_NUMBER_WITH_TWO_VERSIONS = 4400;
  private static final int MILL_NUMBER_WITHOUT_ZONE = 4500;

  private static final String CLS_LINE =
      """
      <isp:ISPLumberDetail>
        <isp:species>SP</isp:species>
        <isp:lumberGrade>2B</isp:lumberGrade>
        <isp:size>2x4</isp:size>
        <isp:length>16</isp:length>
        <isp:thickWidthUom>IN</isp:thickWidthUom>
        <isp:volumeUnitOfMeasure>MBM</isp:volumeUnitOfMeasure>
        <isp:volume>80.000</isp:volume>
        <isp:amount>56000.00</isp:amount>
      </isp:ISPLumberDetail>
      """;

  private static final String NON_CLS_LINE =
      """
      <isp:ISPLumberDetail>
        <isp:species>FI</isp:species>
        <isp:finishType>D</isp:finishType>
        <isp:thickness>38</isp:thickness>
        <isp:width>89</isp:width>
        <isp:thickWidthUom>MM</isp:thickWidthUom>
        <isp:volumeUnitOfMeasure>MBM</isp:volumeUnitOfMeasure>
        <isp:volume>10.000</isp:volume>
        <isp:amount>6000.00</isp:amount>
      </isp:ISPLumberDetail>
      """;

  private static final String CHIP_LINE =
      """
      <isp:ISPChipDetail>
        <isp:species>SP</isp:species>
        <isp:unitOfMeasure>BDT</isp:unitOfMeasure>
        <isp:wholeLogInd>N</isp:wholeLogInd>
        <isp:destinationCode>PGPP</isp:destinationCode>
        <isp:volume>300.000</isp:volume>
        <isp:amount>30000.00</isp:amount>
      </isp:ISPChipDetail>
      """;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void startWithKnownMills() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT_SUBMISSION");
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL_AUDIT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    jdbcTemplate.update("DELETE FROM CLIENT_LOCATION");
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00012345', '01')");
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00012345', '02')");
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00067890', '01')");

    insertMill(
        100,
        OWN_MILL_NUMBER,
        "Synthetic Spruce Mill",
        "Z1",
        OWN_CLIENT,
        "01",
        LocalDate.of(2020, 1, 1),
        OPEN);
    insertReport(91, 100, YearMonth.of(2026, 9), "APP", 3);
    insertReport(92, 100, YearMonth.of(2026, 8), "PRO", 2);
    // July has a report keyed in by staff and one that came in as a file.
    insertReport(95, 100, YearMonth.of(2026, 7), "PRO", 1);
    insertSubmission(1, 95, null);
    insertReport(96, 100, YearMonth.of(2026, 7), "PRO", 4);
    insertSubmission(2, 96, 258000L);
    // June has two that came in as files.
    insertReport(97, 100, YearMonth.of(2026, 6), "PRO", 1);
    insertSubmission(3, 97, 258001L);
    insertReport(98, 100, YearMonth.of(2026, 6), "PRO", 1);
    insertSubmission(4, 98, 5000000L);

    insertMill(
        200,
        OTHER_CLIENTS_MILL_NUMBER,
        "Other Client Mill",
        "Z1",
        OTHER_CLIENT,
        "01",
        LocalDate.of(2020, 1, 1),
        OPEN);
    insertReport(93, 200, OCTOBER_2026, "PRO", 1);

    // The number changed hands within the client on 16 October, after the earlier version had
    // already reported October.
    insertMill(
        300,
        MILL_NUMBER_WITH_TWO_VERSIONS,
        "Two Version Mill",
        "Z1",
        OWN_CLIENT,
        "01",
        LocalDate.of(2020, 1, 1),
        LocalDate.of(2026, 10, 15));
    insertMill(
        301,
        MILL_NUMBER_WITH_TWO_VERSIONS,
        "Two Version Mill",
        "Z1",
        OWN_CLIENT,
        "02",
        LocalDate.of(2026, 10, 16),
        OPEN);
    insertReport(94, 300, OCTOBER_2026, "PRO", 1);

    insertMill(
        400,
        MILL_NUMBER_WITHOUT_ZONE,
        "Zoneless Mill",
        null,
        OWN_CLIENT,
        "01",
        LocalDate.of(2020, 1, 1),
        OPEN);
  }

  private void insertMill(
      long millId,
      int millNumber,
      String millName,
      String zone,
      String clientNumber,
      String clientLocnCode,
      LocalDate effective,
      LocalDate expiry) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL (MILL_ID, MILL_NUMBER, MILL_NAME, ISP_SELL_PRICE_ZONE_CODE, "
            + "CLIENT_NUMBER, CLIENT_LOCN_CODE, EFFECTIVE_DATE, EXPIRY_DATE, COMMENTS, "
            + "REVISION_COUNT, ENTRY_USERID, ENTRY_TIMESTAMP, UPDATE_USERID, UPDATE_TIMESTAMP) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 7, 'IDIR\\STAFFER', CURRENT_TIMESTAMP, "
            + "'IDIR\\STAFFER', CURRENT_TIMESTAMP)",
        millId,
        millNumber,
        millName,
        zone,
        clientNumber,
        clientLocnCode,
        Timestamp.valueOf(effective.atStartOfDay()),
        Timestamp.valueOf(expiry.atStartOfDay()),
        STAFF_ONLY_COMMENT);
  }

  private void insertReport(
      long millReportId, long millId, YearMonth month, String status, int revisionCount) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT VALUES (?, ?, ?, ?, ?, ?)",
        millReportId,
        millId,
        status,
        month.getYear(),
        month.getMonthValue(),
        revisionCount);
  }

  private void insertSubmission(long millReportSubmissionId, long millReportId, Long submissionId) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_SUBMISSION VALUES (?, ?, ?)",
        millReportSubmissionId,
        millReportId,
        submissionId);
  }

  private static JwtRequestPostProcessor submitterFor(String clientNumber) {
    return jwt()
        .jwt(
            token ->
                token.claim("bceid_username", "CLERK1").claim("identity_provider", "bceidbusiness"))
        .authorities(
            new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER),
            new SimpleGrantedAuthority(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + clientNumber));
  }

  private static String millReportFileWithContactPhone(
      int millNumber, YearMonth reportMonth, String contactPhone, String... details) {
    return """
    <?xml version="1.0" encoding="UTF-8"?>
    <esf:ESFSubmission xmlns:esf="http://www.for.gov.bc.ca/schema/esf"
        xmlns:isp="http://www.for.gov.bc.ca/schema/isp">
      <esf:submissionMetadata>
        <esf:emailAddress>synthetic.submitter@example.com</esf:emailAddress>
      </esf:submissionMetadata>
      <esf:submissionContent>
        <isp:ISPSubmission>
          <isp:ISPMillReport>
            <isp:reportMonth>%d</isp:reportMonth>
            <isp:reportYear>%d</isp:reportYear>
    %s
          </isp:ISPMillReport>
          <isp:ISPSubmitter>
            <isp:millNumber>%d</isp:millNumber>
            <isp:contactName>Synthetic Contact</isp:contactName>
            <isp:contactPhone>%s</isp:contactPhone>
          </isp:ISPSubmitter>
        </isp:ISPSubmission>
      </esf:submissionContent>
    </esf:ESFSubmission>
    """
        .formatted(
            reportMonth.getMonthValue(),
            reportMonth.getYear(),
            String.join("", details),
            millNumber,
            contactPhone);
  }

  private static String millReportFile(int millNumber, YearMonth reportMonth, String... details) {
    return millReportFileWithContactPhone(millNumber, reportMonth, "2505550123", details);
  }

  /** The 1-based line of the n-th occurrence of the text in the file. */
  private static int lineOf(String file, String text, int occurrence) {
    int index = -1;
    for (int found = 0; found < occurrence; found++) {
      index = file.indexOf(text, index + 1);
    }
    assertThat(index).as(text).isNotNegative();
    return (int) file.substring(0, index).chars().filter(character -> character == '\n').count()
        + 1;
  }

  private ResultActions preview(String file, JwtRequestPostProcessor user) throws Exception {
    return mvc.perform(
        multipart(PREVIEW)
            .file(
                new MockMultipartFile(
                    "file", "report.xml", "application/xml", file.getBytes(StandardCharsets.UTF_8)))
            .with(user));
  }

  /** Previews the file for a submitter of our client, and proves the database did not change. */
  private ResultActions previewChangingNothing(String file) throws Exception {
    return previewChangingNothing(file, submitterFor(OWN_CLIENT));
  }

  private ResultActions previewChangingNothing(String file, JwtRequestPostProcessor user)
      throws Exception {
    Map<String, List<String>> before = databaseState();
    ResultActions result = preview(file, user).andExpect(status().isOk());
    assertThat(databaseState()).isEqualTo(before);
    String body = result.andReturn().getResponse().getContentAsString();
    assertThat(body).doesNotContain(STAFF_ONLY_COMMENT).doesNotContain("STAFFER");
    return result;
  }

  /** Every row of every table, and the next value of every sequence. */
  private Map<String, List<String>> databaseState() {
    Map<String, List<String>> state = new TreeMap<>();
    for (Map<String, Object> table :
        jdbcTemplate.queryForList(
            "SELECT TABLE_SCHEMA, TABLE_NAME FROM INFORMATION_SCHEMA.TABLES "
                + "WHERE TABLE_SCHEMA IN ('PUBLIC', 'THE') AND TABLE_TYPE = 'BASE TABLE'")) {
      String name = table.get("TABLE_SCHEMA") + "." + table.get("TABLE_NAME");
      state.put(
          name,
          jdbcTemplate.queryForList("SELECT * FROM " + name).stream()
              .map(Object::toString)
              .sorted()
              .toList());
    }
    state.put(
        "sequences",
        jdbcTemplate
            .queryForList(
                "SELECT SEQUENCE_SCHEMA, SEQUENCE_NAME, BASE_VALUE FROM"
                    + " INFORMATION_SCHEMA.SEQUENCES")
            .stream()
            .map(Object::toString)
            .sorted()
            .toList());
    return state;
  }

  @Test
  void theDatabaseStateNoticesAChangedRowAndAUsedSequence() {
    Map<String, List<String>> before = databaseState();
    assertThat(before.get("THE.MILL")).hasSize(5);
    assertThat(before.get("THE.MILL_REPORT")).hasSize(8);
    assertThat(before.get("THE.MILL_REPORT_SUBMISSION")).hasSize(4);
    assertThat(before.get("THE.ISP_UNIT_RATE_RANGE")).hasSize(3);
    assertThat(before.get("sequences")).hasSize(2);

    jdbcTemplate.queryForObject("SELECT THE.MILL_SEQ.NEXTVAL FROM DUAL", Long.class);
    assertThat(databaseState()).isNotEqualTo(before);

    Map<String, List<String>> afterSequence = databaseState();
    jdbcTemplate.update("UPDATE THE.MILL_REPORT SET REVISION_COUNT = 4 WHERE MILL_REPORT_ID = 91");
    assertThat(databaseState()).isNotEqualTo(afterSequence);
  }

  @Test
  void previewsAnAcceptableReportWithItsMillLinesAndTotals() throws Exception {
    String file = millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE, NON_CLS_LINE, CHIP_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.fileRead").value(true))
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(jsonPath("$.fileErrors", empty()))
        .andExpect(jsonPath("$.reportYear").value(2026))
        .andExpect(jsonPath("$.reportMonth").value(10))
        .andExpect(jsonPath("$.mill.millNumber").value(OWN_MILL_NUMBER))
        .andExpect(jsonPath("$.mill.millName").value("Synthetic Spruce Mill"))
        .andExpect(jsonPath("$.mill.clientNumber").value(OWN_CLIENT))
        .andExpect(jsonPath("$.mill.clientLocnCode").value("01"))
        .andExpect(jsonPath("$.previewedMill.millId").value(100))
        .andExpect(jsonPath("$.previewedMill.clientNumber").value(OWN_CLIENT))
        .andExpect(jsonPath("$.previewedMill.revisionCount").value(7))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth", empty()))
        .andExpect(jsonPath("$.reportToBeReplaced").value(nullValue()))
        .andExpect(jsonPath("$.lumberLines[0].positionInFile").value(1))
        .andExpect(
            jsonPath("$.lumberLines[0].submitted.xmlLineNumber")
                .value(lineOf(file, "<isp:ISPLumberDetail>", 1)))
        .andExpect(jsonPath("$.lumberLines[0].submitted.species").value("SP"))
        .andExpect(jsonPath("$.lumberLines[0].derived.lumberGroup").value("CLS"))
        .andExpect(jsonPath("$.lumberLines[0].derived.lumberProductCode").value("R"))
        .andExpect(jsonPath("$.lumberLines[0].derived.volumeCode").value("0M"))
        .andExpect(jsonPath("$.lumberLines[0].derived.thickness").value(2))
        .andExpect(jsonPath("$.lumberLines[0].derived.width").value(4))
        .andExpect(jsonPath("$.lumberLines[0].derived.averageUnitPrice").value(700.0))
        .andExpect(jsonPath("$.lumberLines[1].positionInFile").value(2))
        .andExpect(
            jsonPath("$.lumberLines[1].submitted.xmlLineNumber")
                .value(lineOf(file, "<isp:ISPLumberDetail>", 2)))
        .andExpect(jsonPath("$.lumberLines[1].derived.lumberGroup").value("NON_CLS"))
        .andExpect(jsonPath("$.lumberLines[1].derived.lumberProductCode").value("NC"))
        .andExpect(jsonPath("$.lumberLines[1].derived.volumeCode").value("3E"))
        .andExpect(jsonPath("$.chipLines[0].positionInFile").value(1))
        .andExpect(
            jsonPath("$.chipLines[0].submitted.xmlLineNumber")
                .value(lineOf(file, "<isp:ISPChipDetail>", 1)))
        .andExpect(jsonPath("$.chipLines[0].derived.chipRollupCode").value("SPF"))
        .andExpect(jsonPath("$.chipLines[0].derived.volumeCode").value("CB"))
        .andExpect(jsonPath("$.totals.clsLumber.lineCount").value(1))
        .andExpect(jsonPath("$.totals.nonClsLumber.lineCount").value(1))
        .andExpect(jsonPath("$.totals.chips.lineCount").value(1))
        .andExpect(jsonPath("$.blockingErrors", empty()))
        .andExpect(jsonPath("$.reviewFlags", empty()))
        // Values keep the precision they would be stored with.
        .andExpect(
            content()
                .string(containsString("\"convertedVolume\":8.950,\"averageUnitPrice\":670.39")))
        .andExpect(
            content()
                .string(
                    containsString(
                        "\"chips\":{\"lineCount\":1,\"totalSales\":30000.00,\"totalConvertedVolume\":300.000}")))
        .andExpect(
            content()
                .string(
                    containsString(
                        "\"clsLumber\":{\"lineCount\":1,\"totalSales\":56000.00,\"totalConvertedVolume\":80.000}")));
  }

  @Test
  void aFileThatBreaksTheSchemaIsNotRead() throws Exception {
    String file =
        millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE)
            .replaceAll("(?s)<esf:submissionMetadata>.*</esf:submissionMetadata>", "");

    previewChangingNothing(file)
        .andExpect(jsonPath("$.fileRead").value(false))
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(jsonPath("$.fileErrors[0].code").value("SCHEMA_VIOLATION"))
        .andExpect(
            jsonPath("$.fileErrors[0].xmlLineNumber")
                .value(lineOf(file, "<esf:submissionContent>", 1)))
        .andExpect(jsonPath("$.mill").value(nullValue()))
        .andExpect(jsonPath("$.previewedMill").value(nullValue()))
        .andExpect(jsonPath("$.lumberLines", empty()))
        .andExpect(jsonPath("$.totals").value(nullValue()))
        .andExpect(jsonPath("$.blockingErrors", empty()));
  }

  @Test
  void aFileThatIsNotWellFormedOrDeclaresADoctypeIsNotRead() throws Exception {
    String brokenMarkup =
        millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE)
            .replace("<isp:volume>80.000</isp:volume>", "<isp:volume>80.000</isp:amount>");
    previewChangingNothing(brokenMarkup)
        .andExpect(jsonPath("$.fileRead").value(false))
        .andExpect(jsonPath("$.fileErrors[0].code").value("NOT_WELL_FORMED"))
        .andExpect(
            jsonPath("$.fileErrors[0].xmlLineNumber").value(lineOf(brokenMarkup, "80.000", 1)));

    String externalEntity =
        millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE)
            .replace(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<!DOCTYPE x [<!ENTITY secret SYSTEM \"file:///etc/passwd\">]>")
            .replace("Synthetic Contact", "&secret;");
    previewChangingNothing(externalEntity)
        .andExpect(jsonPath("$.fileRead").value(false))
        .andExpect(jsonPath("$.fileErrors[0].code").value("NOT_WELL_FORMED"));
  }

  @Test
  void businessRuleFailuresBlockTheReportAndPointAtTheirLines() throws Exception {
    String file =
        millReportFileWithContactPhone(
            OWN_MILL_NUMBER, OCTOBER_2026, "555", CLS_LINE.replace(">SP<", ">QQ<"), CHIP_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.fileRead").value(true))
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(jsonPath("$.mill.millNumber").value(OWN_MILL_NUMBER))
        .andExpect(
            jsonPath("$.blockingErrors[*].code")
                .value(contains("CONTACT_PHONE_INVALID", "LUMBER_SPECIES_NOT_IN_EFFECT")))
        .andExpect(
            jsonPath("$.blockingErrors[0].xmlLineNumber")
                .value(lineOf(file, "<isp:ISPSubmitter>", 1)))
        .andExpect(jsonPath("$.blockingErrors[0].submittedDetail").value(nullValue()))
        .andExpect(
            jsonPath("$.blockingErrors[1].xmlLineNumber")
                .value(lineOf(file, "<isp:ISPLumberDetail>", 1)))
        .andExpect(jsonPath("$.blockingErrors[1].submittedDetail.detailType").value("LUMBER"))
        .andExpect(jsonPath("$.blockingErrors[1].submittedDetail.positionInFile").value(1))
        .andExpect(jsonPath("$.lumberLines[0].derived.lumberGroup").value("CLS"))
        .andExpect(jsonPath("$.chipLines[0].derived.convertedVolume").value(300.0))
        .andExpect(jsonPath("$.reviewFlags", empty()));
  }

  @Test
  void nonClsProductMustBeInEffectForTheFiledMonth() throws Exception {
    String file = millReportFile(OWN_MILL_NUMBER, YearMonth.of(2025, 12), CLS_LINE, NON_CLS_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(
            jsonPath("$.blockingErrors[*].code")
                .value(contains("LUMBER_NON_CLS_PRODUCT_NOT_IN_EFFECT")))
        .andExpect(jsonPath("$.blockingErrors[0].submittedDetail.positionInFile").value(2))
        .andExpect(jsonPath("$.lumberLines[1].derived.lumberProductCode").value(nullValue()));
  }

  @Test
  void priceFlagsAtTheClsMaximumDoNotDiscloseMinistryLimits() throws Exception {
    String atMaximum = CLS_LINE.replace("56000.00", "80000.00");
    String file = millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, atMaximum);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(jsonPath("$.reviewFlags[*].code").value(contains("CLS_RNG_H")))
        .andExpect(
            jsonPath("$.reviewFlags[0].message")
                .value("The average unit price looks high. Please verify the volume and amount."));
  }

  @Test
  void reviewFlagsAloneLeaveTheReportAcceptable() throws Exception {
    String withGradeDescription =
        CLS_LINE.replace(
            "<isp:lumberGrade>2B</isp:lumberGrade>",
            "<isp:lumberGrade>2B</isp:lumberGrade>\n"
                + "  <isp:gradeDescription>Synthetic premium</isp:gradeDescription>");
    String credit =
        CLS_LINE
            .replace("<isp:length>16</isp:length>", "<isp:length>8</isp:length>")
            .replace("80.000", "-2.000")
            .replace("56000.00", "-1400.00");
    String file = millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, withGradeDescription, credit);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(jsonPath("$.blockingErrors", empty()))
        .andExpect(jsonPath("$.reviewFlags[*].code").value(contains("GRD1", "NEG_VOL", "NEG_AMT")))
        .andExpect(
            jsonPath("$.reviewFlags[*].kind")
                .value(contains("REVIEW_FLAG", "REVIEW_FLAG", "REVIEW_FLAG")))
        .andExpect(jsonPath("$.reviewFlags[0].submittedDetail.positionInFile").value(1))
        .andExpect(jsonPath("$.reviewFlags[1].submittedDetail.positionInFile").value(2))
        .andExpect(jsonPath("$.lumberLines[1].derived.lumberProductCode").value("S"))
        .andExpect(jsonPath("$.totals.clsLumber.lineCount").value(2));
  }

  /**
   * Another client's mill gets the one answer an unknown number gets: nothing about the mill, its
   * reports or its zone, and no line rules.
   */
  @Test
  void anotherClientsMillIsNotAvailableAndRevealsNothing() throws Exception {
    String otherClientsMill = millReportFile(OTHER_CLIENTS_MILL_NUMBER, OCTOBER_2026, CLS_LINE);
    String unknownMill = millReportFile(UNKNOWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE);

    String otherClientsAnswer =
        previewChangingNothing(otherClientsMill)
            .andExpect(jsonPath("$.fileRead").value(true))
            .andExpect(jsonPath("$.acceptable").value(false))
            .andExpect(jsonPath("$.mill").value(nullValue()))
            .andExpect(jsonPath("$.previewedMill").value(nullValue()))
            .andExpect(jsonPath("$.reportsAlreadyFiledForMonth", empty()))
            .andExpect(jsonPath("$.lumberLines[0].derived").value(nullValue()))
            .andExpect(jsonPath("$.totals").value(nullValue()))
            .andExpect(jsonPath("$.blockingErrors[*].code").value(contains("MILL_NOT_AVAILABLE")))
            .andExpect(
                jsonPath("$.blockingErrors[0].message")
                    .value("Mill number 4300 is not available for your account."))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String unknownNumbersAnswer =
        previewChangingNothing(unknownMill).andReturn().getResponse().getContentAsString();

    assertThat(otherClientsAnswer)
        .doesNotContain("Other Client Mill")
        .doesNotContain(OTHER_CLIENT)
        .doesNotContain("Z1");
    assertThat(otherClientsAnswer)
        .isEqualTo(
            unknownNumbersAnswer.replace(
                String.valueOf(UNKNOWN_MILL_NUMBER), String.valueOf(OTHER_CLIENTS_MILL_NUMBER)));
  }

  @Test
  void aMonthAlreadyReportedUnderAnotherVersionOfTheMillNumberIsBlocked() throws Exception {
    String file = millReportFile(MILL_NUMBER_WITH_TWO_VERSIONS, OCTOBER_2026, CLS_LINE, CHIP_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(jsonPath("$.mill.clientLocnCode").value("02"))
        .andExpect(jsonPath("$.previewedMill.millId").value(301))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth", empty()))
        .andExpect(
            jsonPath("$.blockingErrors[*].code")
                .value(contains("REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD")))
        .andExpect(jsonPath("$.lumberLines[0].derived").value(nullValue()))
        .andExpect(jsonPath("$.chipLines[0].derived").value(nullValue()))
        .andExpect(jsonPath("$.totals").value(nullValue()));
  }

  @Test
  void lumberFromAMillWithoutAZoneIsBlockedWhileItsChipsAreChecked() throws Exception {
    String file = millReportFile(MILL_NUMBER_WITHOUT_ZONE, OCTOBER_2026, CLS_LINE, CHIP_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(jsonPath("$.mill.millNumber").value(MILL_NUMBER_WITHOUT_ZONE))
        .andExpect(
            jsonPath("$.blockingErrors[*].code").value(contains("MILL_SELL_PRICE_ZONE_MISSING")))
        .andExpect(
            jsonPath("$.blockingErrors[0].xmlLineNumber")
                .value(lineOf(file, "<isp:ISPSubmitter>", 1)))
        .andExpect(jsonPath("$.lumberLines[0].derived").value(nullValue()))
        .andExpect(jsonPath("$.chipLines[0].derived.convertedVolume").value(300.0))
        .andExpect(jsonPath("$.totals.clsLumber").value(nullValue()))
        .andExpect(jsonPath("$.totals.chips.lineCount").value(1));
  }

  @Test
  void aChipOnlyReportWithoutAZoneKeepsTheEsfIntakeRules() throws Exception {
    String highPrice = CHIP_LINE.replace("30000.00", "90000.00");
    previewChangingNothing(millReportFile(MILL_NUMBER_WITHOUT_ZONE, OCTOBER_2026, highPrice))
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(jsonPath("$.blockingErrors", empty()))
        .andExpect(jsonPath("$.reviewFlags", empty()))
        .andExpect(jsonPath("$.chipLines[0].derived.averageUnitPrice").value(300.0));

    previewChangingNothing(millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, highPrice))
        .andExpect(jsonPath("$.reviewFlags[*].code").value(contains("CH_RNG_H")));
  }

  @Test
  void anApprovedMonthIsBlockedAndShowsTheReportAlreadyFiled() throws Exception {
    previewChangingNothing(millReportFile(OWN_MILL_NUMBER, YearMonth.of(2026, 9), CLS_LINE))
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(
            jsonPath("$.blockingErrors[*].code").value(contains("REPORT_MONTH_ALREADY_APPROVED")))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth[0].millReportId").value(91))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth[0].revisionCount").value(3))
        .andExpect(jsonPath("$.reportToBeReplaced").value(nullValue()))
        .andExpect(jsonPath("$.lumberLines[0].derived").value(nullValue()));
  }

  @Test
  void aMonthWithOneReportNotYetApprovedWarnsThatASaveWouldReplaceIt() throws Exception {
    previewChangingNothing(millReportFile(OWN_MILL_NUMBER, YearMonth.of(2026, 8), CLS_LINE))
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth[0].millReportId").value(92))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth[0].revisionCount").value(2))
        .andExpect(jsonPath("$.reportsAlreadyFiledForMonth[0].receivedElectronically").value(false))
        .andExpect(jsonPath("$.reportToBeReplaced.millReportId").value(92))
        .andExpect(jsonPath("$.lumberLines[0].derived.lumberGroup").value("CLS"));
  }

  @Test
  void ofSeveralReportsASaveWouldReplaceTheOnlyOneThatCameInAsAFile() throws Exception {
    previewChangingNothing(millReportFile(OWN_MILL_NUMBER, YearMonth.of(2026, 7), CLS_LINE))
        .andExpect(jsonPath("$.acceptable").value(true))
        .andExpect(
            jsonPath("$.reportsAlreadyFiledForMonth[*].millReportId").value(contains(95, 96)))
        .andExpect(
            jsonPath("$.reportsAlreadyFiledForMonth[*].receivedElectronically")
                .value(contains(false, true)))
        .andExpect(jsonPath("$.reportToBeReplaced.millReportId").value(96))
        .andExpect(jsonPath("$.reportToBeReplaced.revisionCount").value(4))
        .andExpect(jsonPath("$.blockingErrors", empty()));
  }

  @Test
  void severalReportsThatCameInAsFilesBlockTheMonth() throws Exception {
    String file = millReportFile(OWN_MILL_NUMBER, YearMonth.of(2026, 6), CLS_LINE);

    previewChangingNothing(file)
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(
            jsonPath("$.reportsAlreadyFiledForMonth[*].millReportId").value(contains(97, 98)))
        .andExpect(jsonPath("$.reportToBeReplaced").value(nullValue()))
        .andExpect(
            jsonPath("$.blockingErrors[*].code")
                .value(contains("REPORT_MONTH_HAS_SEVERAL_REPORTS")))
        .andExpect(
            jsonPath("$.blockingErrors[0].message")
                .value(
                    "Mill number 4200 already has 2 reports for 6/2026, and a new file cannot tell"
                        + " which one to replace. Please contact the ministry before you submit for"
                        + " this month."))
        .andExpect(
            jsonPath("$.blockingErrors[0].xmlLineNumber")
                .value(lineOf(file, "<isp:ISPMillReport>", 1)))
        .andExpect(jsonPath("$.lumberLines[0].derived.lumberGroup").value("CLS"));
  }

  @Test
  void anInvalidPeriodSkipsTheMillAndTheLines() throws Exception {
    previewChangingNothing(millReportFile(OWN_MILL_NUMBER, YearMonth.of(2010, 1), CLS_LINE))
        .andExpect(jsonPath("$.acceptable").value(false))
        .andExpect(jsonPath("$.blockingErrors[*].code").value(contains("REPORT_YEAR_OUT_OF_RANGE")))
        .andExpect(jsonPath("$.mill").value(nullValue()))
        .andExpect(jsonPath("$.lumberLines[0].derived").value(nullValue()));
  }

  /** The file and what is wrong with it hold the client's sales, so neither reaches the log. */
  @Test
  void nothingFromTheFileIsLogged(CapturedOutput output) throws Exception {
    String brokenRules =
        millReportFileWithContactPhone(
            OWN_MILL_NUMBER, OCTOBER_2026, "604555", CLS_LINE.replace(">SP<", ">QQ<"));

    previewChangingNothing(brokenRules)
        .andExpect(
            jsonPath("$.blockingErrors[*].code")
                .value(contains("CONTACT_PHONE_INVALID", "LUMBER_SPECIES_NOT_IN_EFFECT")));
    previewChangingNothing(brokenRules.replace("</isp:amount>", "</isp:total>"))
        .andExpect(jsonPath("$.fileErrors[0].code").value("NOT_WELL_FORMED"));

    assertThat(output)
        .doesNotContain("Synthetic Contact")
        .doesNotContain("604555")
        .doesNotContain("56000.00")
        .doesNotContain("QQ")
        .doesNotContain(OWN_CLIENT);
  }

  /** A failed query is never a finding, and the error page says nothing about the database. */
  @Test
  void aFailedQueryIsAServerErrorWithoutTheDatabasesText() throws Exception {
    String file = millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE);
    jdbcTemplate.execute("ALTER TABLE THE.LUMBER_GRADE_CODE RENAME TO LUMBER_GRADE_CODE_AWAY");
    try {
      Throwable failure = catchThrowable(() -> preview(file, submitterFor(OWN_CLIENT)));
      assertThat(failure).hasCauseInstanceOf(DataAccessException.class);
      assertThat(failure).hasStackTraceContaining("LUMBER_GRADE_CODE");

      mvc.perform(
              get("/error")
                  .accept(MediaType.APPLICATION_JSON)
                  .with(
                      request -> {
                        request.setDispatcherType(DispatcherType.ERROR);
                        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 500);
                        request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, failure);
                        return request;
                      }))
          .andExpect(status().isInternalServerError())
          .andExpect(jsonPath("$.error").value("Internal Server Error"))
          .andExpect(jsonPath("$.message").doesNotExist())
          .andExpect(content().string(not(containsString("LUMBER_GRADE_CODE"))));
    } finally {
      jdbcTemplate.execute("ALTER TABLE THE.LUMBER_GRADE_CODE_AWAY RENAME TO LUMBER_GRADE_CODE");
    }
  }

  @Test
  void aSecondFileIsRefusedRatherThanIgnored() throws Exception {
    byte[] report =
        millReportFile(OWN_MILL_NUMBER, OCTOBER_2026, CLS_LINE).getBytes(StandardCharsets.UTF_8);

    mvc.perform(
            multipart(PREVIEW)
                .file(new MockMultipartFile("file", "october.xml", "application/xml", report))
                .file(new MockMultipartFile("file", "november.xml", "application/xml", report))
                .with(submitterFor(OWN_CLIENT)))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
        .andExpect(content().string("Upload one mill report file at a time."));
  }

  @Test
  void anEmptyOrMissingFileIsABadRequest() throws Exception {
    Map<String, List<String>> before = databaseState();
    mvc.perform(
            multipart(PREVIEW)
                .file(new MockMultipartFile("file", "report.xml", "application/xml", new byte[0]))
                .with(submitterFor(OWN_CLIENT)))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
        .andExpect(content().string("Choose a mill report XML file that is not empty."));
    mvc.perform(multipart(PREVIEW).with(submitterFor(OWN_CLIENT)))
        .andExpect(status().isBadRequest());
    assertThat(databaseState()).isEqualTo(before);
  }
}
