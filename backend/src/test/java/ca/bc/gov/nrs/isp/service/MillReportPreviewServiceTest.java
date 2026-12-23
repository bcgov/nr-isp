package ca.bc.gov.nrs.isp.service;

import static java.util.Collections.nCopies;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

import ca.bc.gov.nrs.isp.dto.MillReportPreview;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.FiledMillReport;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportHeaderValidator;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParseResult;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedLumberLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReportSubmitter;
import ca.bc.gov.nrs.isp.repository.ChipReferenceRepository;
import ca.bc.gov.nrs.isp.repository.LumberReferenceRepository;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.security.IspRoles;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The preview's rules run with the final save's locked mill lookup as well, so a later save gets
 * the same findings, including a month already reported under another version of the mill number.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:mill-report-preview-service;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql",
      "spring.sql.init.data-locations=classpath:db/mill-report-reference-data.sql"
    })
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class MillReportPreviewServiceTest {

  private static final int MILL_NUMBER = 4400;
  private static final int SUBMITTER_LINE = 30;

  @Autowired private MillReportPreviewService previewService;
  @Autowired private SubmissionMillResolver resolver;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;
  @MockitoSpyBean private MillRepository millRepository;
  @MockitoSpyBean private LumberReferenceRepository lumberReferenceRepository;
  @MockitoSpyBean private ChipReferenceRepository chipReferenceRepository;

  @BeforeEach
  void millNumberWithAnOctoberReportOnItsEarlierVersion() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT_SUBMISSION");
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    insertMill(300, "01", "DATE '2020-01-01'", "DATE '2026-10-15'");
    insertMill(301, "02", "DATE '2026-10-16'", "DATE '9999-12-31'");
    jdbcTemplate.update("INSERT INTO THE.MILL_REPORT VALUES (94, 300, 'PRO', 2026, 10, 1)");
  }

  private void insertMill(long millId, String clientLocnCode, String effective, String expiry) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL (MILL_ID, MILL_NUMBER, MILL_NAME, ISP_SELL_PRICE_ZONE_CODE, "
            + "CLIENT_NUMBER, CLIENT_LOCN_CODE, EFFECTIVE_DATE, EXPIRY_DATE, COMMENTS, "
            + "REVISION_COUNT, ENTRY_USERID, ENTRY_TIMESTAMP, UPDATE_USERID, UPDATE_TIMESTAMP) "
            + "VALUES (?, ?, 'Two Version Mill', 'Z1', '00012345', ?, "
            + effective
            + ", "
            + expiry
            + ", NULL, 1, 'IDIR\\STAFFER', CURRENT_TIMESTAMP, 'IDIR\\STAFFER', CURRENT_TIMESTAMP)",
        millId,
        MILL_NUMBER,
        clientLocnCode);
  }

  private static SubmittedMillReport octoberReport(List<SubmittedLumberLine> lumberLines) {
    return octoberReport(lumberLines, List.of());
  }

  private static SubmittedMillReport octoberReport(
      List<SubmittedLumberLine> lumberLines, List<SubmittedChipLine> chipLines) {
    return new SubmittedMillReport(
        14,
        2026,
        10,
        null,
        lumberLines,
        chipLines,
        new SubmittedMillReportSubmitter(
            SUBMITTER_LINE, MILL_NUMBER, "Synthetic Contact", null, "2505550123", null));
  }

  private static SubmittedLumberLine clsLine() {
    return new SubmittedLumberLine(
        16,
        "SP",
        "2B",
        null,
        "2x4",
        null,
        null,
        null,
        16,
        "IN",
        "MBM",
        new BigDecimal("80.000"),
        new BigDecimal("56000.00"),
        null);
  }

  private static SubmittedLumberLine nonClsLine() {
    return new SubmittedLumberLine(
        26,
        "FI",
        null,
        null,
        null,
        "D",
        new BigDecimal("38"),
        new BigDecimal("89"),
        null,
        "MM",
        "MBM",
        new BigDecimal("10.000"),
        new BigDecimal("6000.00"),
        null);
  }

  private static SubmittedChipLine chipLine() {
    return new SubmittedChipLine(
        36,
        "SP",
        null,
        "BDT",
        "N",
        "PGPP",
        null,
        new BigDecimal("300.000"),
        new BigDecimal("30000.00"),
        null);
  }

  /** Lines repeat the same few codes, so a longer report asks no more questions than a short one. */
  @Test
  void identicalLinesAskEachReferenceQuestionOnce() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");

    int questionsForOneOfEachLine = referenceQuestionsAskedForLinesOfEachKind(1);
    assertThat(questionsForOneOfEachLine).isPositive();
    assertThat(referenceQuestionsAskedForLinesOfEachKind(200)).isEqualTo(questionsForOneOfEachLine);
  }

  private int referenceQuestionsAskedForLinesOfEachKind(int lineCount) {
    clearInvocations(lumberReferenceRepository, chipReferenceRepository);
    List<SubmittedLumberLine> lumberLines = new ArrayList<>(nCopies(lineCount, clsLine()));
    lumberLines.addAll(nCopies(lineCount, nonClsLine()));

    MillReportPreview preview = preview(lumberLines, nCopies(lineCount, chipLine()));

    assertThat(preview.blockingErrors()).isEmpty();
    assertThat(preview.totals().chips().lineCount()).isEqualTo(lineCount);
    return mockingDetails(lumberReferenceRepository).getInvocations().size()
        + mockingDetails(chipReferenceRepository).getInvocations().size();
  }

  @Test
  void theNextPreviewSeesACorrectedReferenceTable() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    assertThat(preview(List.of(clsLine()), List.of()).reviewFlags()).isEmpty();

    jdbcTemplate.update(
        "UPDATE THE.ISP_UNIT_RATE_RANGE SET MAX_RATE_PER_CONVERTED_VOLUME = 500"
            + " WHERE ISP_UNIT_RATE_RANGE_ID = 1");
    try {
      assertThat(preview(List.of(clsLine()), List.of()).reviewFlags())
          .extracting(MillReportFinding::code)
          .containsExactly("CLS_RNG_H");
    } finally {
      jdbcTemplate.update(
          "UPDATE THE.ISP_UNIT_RATE_RANGE SET MAX_RATE_PER_CONVERTED_VOLUME = 1000"
              + " WHERE ISP_UNIT_RATE_RANGE_ID = 1");
    }
  }

  private MillReportPreview preview(
      List<SubmittedLumberLine> lumberLines, List<SubmittedChipLine> chipLines) {
    return previewService.previewUploadedMillReport(
        new MillReportXmlParseResult(octoberReport(lumberLines, chipLines), List.of()),
        SubmissionMillResolverTest.submitterFor("00012345"));
  }

  @Test
  void previewCannotOfferAnotherOwnersNewlyApprovedReportForReplacement() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    doAnswer(
            query -> {
              // Commit the transfer and approval on another connection before the report read.
              CompletableFuture.runAsync(
                      () ->
                          transactionTemplate.executeWithoutResult(
                              transaction -> {
                                jdbcTemplate.update(
                                    "UPDATE THE.MILL SET CLIENT_NUMBER = '00067890',"
                                        + " REVISION_COUNT = 2 WHERE MILL_ID = 301");
                                jdbcTemplate.update(
                                    "INSERT INTO THE.MILL_REPORT VALUES (97, 301, 'APP', 2026, 10,"
                                        + " 1)");
                              }))
                  .join();
              return query.callRealMethod();
            })
        .when(millRepository)
        .findReportsOfMillForMonth(301, YearMonth.of(2026, 10));

    MillReportPreview preview =
        previewService.previewUploadedMillReport(
            new MillReportXmlParseResult(octoberReport(List.of(clsLine())), List.of()),
            SubmissionMillResolverTest.submitterFor("00012345"));

    assertThat(preview.mill().clientNumber()).isEqualTo("00012345");
    assertThat(preview.reportsAlreadyFiledForMonth()).isEmpty();
    assertThat(preview.reportToBeReplaced()).isNull();
  }

  @Test
  void underTheFinalSaveLockAMonthReportedUnderAnotherVersionIsStillBlocked() {
    ClientScope scope =
        ClientScope.from(
            List.of(
                new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER),
                new SimpleGrantedAuthority(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + "00012345")));
    PreviewedSubmissionMill previewed = new PreviewedSubmissionMill(301, "00012345", 1);

    MillReportPreview underLock =
        transactionTemplate.execute(
            transaction ->
                previewService.previewParsedMillReport(
                    octoberReport(List.of(clsLine())),
                    (millNumber, reportMonth) ->
                        resolver.lockAndResolveMillForFinalSave(
                            millNumber, reportMonth, scope, previewed)));

    assertThat(underLock.blockingErrors())
        .extracting(MillReportFinding::code)
        .containsExactly(MillReportHeaderValidator.REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD);
    assertThat(underLock.previewedMill()).isEqualTo(previewed);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "  "})
  void lumberNeedsAZoneToBeChecked(String sellPriceZoneCode) {
    assertThat(
            MillReportPreviewService.lumberCannotBeCheckedWithoutZone(
                octoberReport(List.of(clsLine())), sellPriceZoneCode))
        .hasValueSatisfying(
            finding -> {
              assertThat(finding.code())
                  .isEqualTo(MillReportPreviewService.MILL_SELL_PRICE_ZONE_MISSING);
              assertThat(finding.isBlockingError()).isTrue();
              assertThat(finding.xmlLineNumber()).isEqualTo(SUBMITTER_LINE);
              assertThat(finding.message())
                  .isEqualTo(
                      "Mill number 4400 has no selling price zone recorded, so its lumber prices"
                          + " cannot be checked. Please contact the ministry to complete the mill"
                          + " record before you submit lumber.");
            });
  }

  @Test
  void aSaveReplacesTheOnlyReportOrTheOnlyOneThatCameInAsAFile() {
    FiledMillReport keyedIn = new FiledMillReport(1, 1, false);
    FiledMillReport keyedInToo = new FiledMillReport(2, 1, false);
    FiledMillReport fromAFile = new FiledMillReport(3, 1, true);
    FiledMillReport fromAnotherFile = new FiledMillReport(4, 1, true);

    assertThat(MillReportPreviewService.reportASaveWouldReplace(List.of())).isEmpty();
    assertThat(MillReportPreviewService.reportASaveWouldReplace(List.of(keyedIn)))
        .contains(keyedIn);
    assertThat(MillReportPreviewService.reportASaveWouldReplace(List.of(fromAFile)))
        .contains(fromAFile);
    assertThat(MillReportPreviewService.reportASaveWouldReplace(List.of(keyedIn, fromAFile)))
        .contains(fromAFile);
    assertThat(MillReportPreviewService.reportASaveWouldReplace(List.of(keyedIn, keyedInToo)))
        .isEmpty();
    assertThat(
            MillReportPreviewService.reportASaveWouldReplace(List.of(fromAFile, fromAnotherFile)))
        .isEmpty();
  }

  @Test
  void aZoneOrAReportWithoutLumberNeedsNothingMore() {
    assertThat(
            MillReportPreviewService.lumberCannotBeCheckedWithoutZone(
                octoberReport(List.of(clsLine())), "Z1"))
        .isEmpty();
    assertThat(
            MillReportPreviewService.lumberCannotBeCheckedWithoutZone(
                octoberReport(List.of()), null))
        .isEmpty();
  }
}
