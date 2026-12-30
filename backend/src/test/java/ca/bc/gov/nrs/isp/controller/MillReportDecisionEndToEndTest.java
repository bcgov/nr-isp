package ca.bc.gov.nrs.isp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.security.IspRoles;
import ca.bc.gov.nrs.isp.service.MillReportDecisionService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Approve and reject from controller to SQL, against H2 in Oracle mode. Each test starts from one
 * submission that can be approved or rejected, and changes the one thing it is about.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:decisions-e2e;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations="
          + "classpath:db/isp-schema.sql,classpath:db/mill-report-decision-schema.sql",
      "spring.sql.init.data-locations="
          + "classpath:db/mill-report-reference-data.sql,classpath:db/mill-report-decision-data.sql"
    })
@AutoConfigureMockMvc
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class MillReportDecisionEndToEndTest {

  private static final long SUBMISSION = 5000;
  private static final long REPORT = 1000;
  private static final long DIRECT_UPLOAD_TRACKING_NUMBER = 5_000_001;
  private static final String APPROVER = "IDIR\\JSMITH";

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private MillReportDecisionService millReportDecisionService;
  @Autowired private TransactionTemplate transactionTemplate;

  /** A direct upload for March 2026 with a CLS, a non-CLS and a chip line and nothing wrong. */
  @BeforeEach
  void startWithOneSubmissionWaitingForADecision() {
    for (String table :
        List.of(
            "MILL_REPORT_FLAG",
            "MILL_REPORT_LUMBER_DETAIL",
            "MILL_REPORT_CHIP_DETAIL",
            "MILL_REPORT_SUBMISSION",
            "MILL_REPORT")) {
      jdbcTemplate.update("DELETE FROM THE." + table);
    }
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT VALUES (?, 50, 'PRO', 2026, 3, 1, 'BCEID\\CLERK1', "
            + "DATE '2026-04-02', 'BCEID\\CLERK1', DATE '2026-04-02')",
        REPORT);
    insertSubmission(SUBMISSION);
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_LUMBER_DETAIL VALUES (100, ?, NULL, 1, 'R', '2B', NULL, "
            + "10, 5000, 500, 2, 4, 'Y', 'N')",
        SUBMISSION);
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_LUMBER_DETAIL VALUES (150, ?, '3E', 2, 'NC', NULL, NULL, "
            + "10, 5000, 500, 38, 89, 'N', 'N')",
        SUBMISSION);
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_CHIP_DETAIL VALUES (200, ?, 'CB', 'SPF', 10, NULL, "
            + "10, 1000, 100, 'N', NULL)",
        SUBMISSION);
  }

  private void insertSubmission(long millReportSubmissionId) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_SUBMISSION VALUES (?, ?, ?, 'INB', 'Pat Example', "
            + "'2505550100', 'Sent late', 1, 'BCEID\\CLERK1', DATE '2026-04-02', "
            + "'BCEID\\CLERK1', DATE '2026-04-02')",
        millReportSubmissionId,
        REPORT,
        DIRECT_UPLOAD_TRACKING_NUMBER);
  }

  private void setSubmission(String assignment) {
    jdbcTemplate.update("UPDATE THE.MILL_REPORT_SUBMISSION SET " + assignment);
  }

  private void setReport(String assignment) {
    jdbcTemplate.update("UPDATE THE.MILL_REPORT SET " + assignment);
  }

  private void setLumberLine(long lineId, String assignment) {
    jdbcTemplate.update(
        "UPDATE THE.MILL_REPORT_LUMBER_DETAIL SET "
            + assignment
            + " WHERE MILL_REPORT_LUMBER_DETAIL_ID = ?",
        lineId);
  }

  private void insertLumberLineFlag(long flagId, long lineId) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_FLAG VALUES (?, 1, ?, NULL, NULL)", flagId, lineId);
  }

  private void insertSubmissionFlag(long flagId) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT_FLAG VALUES (?, 2, NULL, NULL, ?)", flagId, SUBMISSION);
  }

  private ResultActions decide(String decision, String body) throws Exception {
    return mvc.perform(
        post("/api/mill-report-submissions/" + SUBMISSION + "/" + decision)
            .with(
                jwt()
                    .jwt(
                        token ->
                            token
                                .claim("idir_username", "JSMITH")
                                .claim("identity_provider", "idir"))
                    .authorities(new SimpleGrantedAuthority(IspRoles.ISP_APPROVER)))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions approve() throws Exception {
    return decide("approve", "{\"revisionCount\": 1}");
  }

  private ResultActions reject() throws Exception {
    return decide("reject", "{\"revisionCount\": 1, \"reason\": \" Wrong month \"}");
  }

  private Map<String, Object> submission() {
    return jdbcTemplate.queryForMap(
        "SELECT * FROM THE.MILL_REPORT_SUBMISSION WHERE MILL_REPORT_SUBMISSION_ID = ?",
        SUBMISSION);
  }

  private int rowCount(String table) {
    return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM THE." + table, Integer.class);
  }

  private void assertNothingChanged(String submissionStatusCode, String millReportStatusCode) {
    assertThat(submission())
        .containsEntry("ISP_SUBMISSION_STATUS_CODE", submissionStatusCode)
        .containsEntry("COMMENTS", "Sent late")
        .extractingByKey("REVISION_COUNT")
        .hasToString("1");
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM THE.MILL_REPORT"))
        .containsEntry("ISP_MILL_REPORT_STATUS_CODE", millReportStatusCode)
        .extractingByKey("REVISION_COUNT")
        .hasToString("1");
    assertThat(rowCount("MILL_REPORT_LUMBER_DETAIL")).isEqualTo(2);
    assertThat(rowCount("MILL_REPORT_CHIP_DETAIL")).isEqualTo(1);
  }

  private void assertApprovalRefused(String message) throws Exception {
    approve().andExpect(status().isBadRequest()).andExpect(content().string(message));
    assertNothingChanged("INB", "PRO");
  }

  @ParameterizedTest
  @ValueSource(strings = {"PRO", "UAP"})
  void approvalCompletesTheSubmissionAndApprovesItsReport(String millReportStatusCode)
      throws Exception {
    setReport("ISP_MILL_REPORT_STATUS_CODE = '" + millReportStatusCode + "'");

    approve().andExpect(status().isNoContent());

    assertThat(submission())
        .containsEntry("ISP_SUBMISSION_STATUS_CODE", "COM")
        .containsEntry("UPDATE_USERID", APPROVER)
        .containsEntry("ENTRY_USERID", "BCEID\\CLERK1")
        .containsEntry("COMMENTS", "Sent late")
        .extractingByKey("REVISION_COUNT")
        .hasToString("2");
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM THE.MILL_REPORT"))
        .containsEntry("ISP_MILL_REPORT_STATUS_CODE", "APP")
        .containsEntry("UPDATE_USERID", APPROVER)
        .containsEntry("ENTRY_USERID", "BCEID\\CLERK1")
        .extractingByKey("REVISION_COUNT")
        .hasToString("2");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM THE.MILL_REPORT r, THE.MILL_REPORT_SUBMISSION s "
                    + "WHERE r.UPDATE_TIMESTAMP > DATE '2026-04-02' "
                    + "AND s.UPDATE_TIMESTAMP > DATE '2026-04-02'",
                Integer.class))
        .isEqualTo(1);
    assertThat(rowCount("MILL_REPORT_LUMBER_DETAIL")).isEqualTo(2);
  }

  @Test
  void aReportStaffEnteredCanBeApproved() throws Exception {
    setSubmission("SUBMISSION_ID = NULL, UPDATE_USERID = 'IDIR\\OTHER'");

    approve().andExpect(status().isNoContent());
  }

  @ParameterizedTest
  @ValueSource(strings = {"IDIR\\JSMITH", "idir\\jsmith"})
  void nobodyApprovesWhatTheyLastChanged(String lastChangedBy) throws Exception {
    setSubmission("UPDATE_USERID = '" + lastChangedBy + "'");

    assertApprovalRefused(
        "You were the last person to change submission 5000, so someone else must approve it.");
  }

  @ParameterizedTest
  @CsvSource({"LOB, DFT", "COM, APP", "REJ, PRO", "INB, DFT", "INB, APP", "INB, CAN"})
  void onlyAReportWaitingForADecisionIsApproved(
      String submissionStatusCode, String millReportStatusCode) throws Exception {
    setSubmission("ISP_SUBMISSION_STATUS_CODE = '" + submissionStatusCode + "'");
    setReport("ISP_MILL_REPORT_STATUS_CODE = '" + millReportStatusCode + "'");

    approve()
        .andExpect(status().isBadRequest())
        .andExpect(content().string("Submission 5000 is not waiting for approval."));

    assertNothingChanged(submissionStatusCode, millReportStatusCode);
  }

  @Test
  void aStatusInTheRequestChangesNothing() throws Exception {
    setReport("ISP_MILL_REPORT_STATUS_CODE = 'DFT'");

    decide(
            "approve",
            """
            {"revisionCount": 1, "ispSubmissionStatusCode": "INB",
             "ispMillReportStatusCode": "PRO"}
            """)
        .andExpect(status().isBadRequest());

    assertNothingChanged("INB", "DFT");
  }

  @Test
  void aReportWithLineErrorsIsNotApprovedEvenWhenTheLinesAreOverridden() throws Exception {
    setLumberLine(
        100,
        "LUMBER_GRADE_CODE = 'XP', ISP_TREE_SPECIES_ID = NULL, OVERRIDE_IND = 'Y'");
    setLumberLine(150, "ISP_LUMBER_VOL_CONV_FACTOR_ID = NULL");
    jdbcTemplate.update("UPDATE THE.MILL_REPORT_CHIP_DETAIL SET CHIP_DESTINATION_ID = NULL");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its errors are corrected:"
            + " Lumber line 1: Species is missing."
            + " Lumber line 1: Grade XP is not in effect on 2026-03-31."
            + " Lumber line 2: Volume code is missing, so the volume has not been converted."
            + " Chip line 1: Destination is missing.");
  }

  @Test
  void aVolumeCodeMustFitTheLinesThicknessAndWidth() throws Exception {
    setLumberLine(150, "WIDTH = 140");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its errors are corrected: Lumber line 2: Volume"
            + " code 3E is not in effect for this thickness and width on 2026-03-31.");
  }

  @Test
  void aLongListOfProblemsIsCutShort() throws Exception {
    for (int lineId = 300; lineId < 312; lineId++) {
      jdbcTemplate.update(
          "INSERT INTO THE.MILL_REPORT_LUMBER_DETAIL VALUES (?, ?, NULL, NULL, 'R', '2B', NULL, "
              + "10, 5000, 500, 2, 4, 'Y', 'N')",
          lineId,
          SUBMISSION);
    }

    approve()
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(containsString("Lumber line 12: Species is missing. And 2 more.")));
  }

  @Test
  void aReportWithStoredFlagsIsNotApprovedUntilTheLineIsOverridden() throws Exception {
    insertLumberLineFlag(1, 100);

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its flags are corrected or overridden:"
            + " Negative volume.");

    setLumberLine(100, "OVERRIDE_IND = 'Y'");
    approve().andExpect(status().isNoContent());
  }

  @Test
  void overridingALineDoesNotClearAFlagOnTheWholeSubmission() throws Exception {
    insertSubmissionFlag(1);
    setLumberLine(100, "OVERRIDE_IND = 'Y'");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its flags are corrected or overridden:"
            + " Total volume does not match the lines.");
  }

  /** Staff can save a line without the upload rules ever flagging it. */
  @Test
  void anUnusualLineBlocksApprovalWithoutAStoredFlagUntilItIsOverridden() throws Exception {
    setLumberLine(100, "VOLUME = -10, AVERAGE_UNIT_PRICE = 1000");
    jdbcTemplate.update("UPDATE THE.MILL_REPORT_CHIP_DETAIL SET AVERAGE_UNIT_PRICE = 49.99");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its flags are corrected or overridden:"
            + " Lumber line 1: Volume is negative."
            + " Lumber line 1: Average price is above the usual range."
            + " Chip line 1: Average price is below the usual range.");

    setLumberLine(100, "OVERRIDE_IND = 'Y'");
    jdbcTemplate.update("UPDATE THE.MILL_REPORT_CHIP_DETAIL SET OVERRIDE_IND = 'Y'");
    approve().andExpect(status().isNoContent());
  }

  /**
   * One refusal names everything to put right, so staff are not refused again for a flag that was
   * there the first time. A stored flag the check finds again is listed once, with its line.
   */
  @Test
  void storedFlagsAndNewlyFoundOnesAreListedTogether() throws Exception {
    insertSubmissionFlag(1);
    insertLumberLineFlag(2, 100);
    setLumberLine(100, "VOLUME = -10, AVERAGE_UNIT_PRICE = 1000");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its flags are corrected or overridden:"
            + " Total volume does not match the lines."
            + " Lumber line 1: Volume is negative."
            + " Lumber line 1: Average price is above the usual range.");
  }

  @Test
  void theMillMustBeInEffectAtTheEndOfTheReportMonth() throws Exception {
    setReport("MILL_ID = 100");

    assertApprovalRefused(
        "Submission 5000 cannot be approved until its errors are corrected: Mill 1002 is not in"
            + " effect on 2026-03-31.");
  }

  @ParameterizedTest
  @CsvSource({
    "2010, 3, Report year 2010 must be between 2011 and",
    "2026, 13, Report month 13 must be between 1 and 12."
  })
  void theReportMustBeForAMonthThatIspTakesReportsFor(int year, int month, String message)
      throws Exception {
    setReport("REPORT_YEAR = " + year + ", REPORT_MONTH = " + month);

    approve()
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(message)));
    assertNothingChanged("INB", "PRO");
  }

  @ParameterizedTest
  @ValueSource(strings = {"INB, PRO", "INB, UAP", "LOB, DFT"})
  void rejectionKeepsTheSubmissionAndDeletesItsReportAndLines(String statuses) throws Exception {
    setSubmission("ISP_SUBMISSION_STATUS_CODE = '" + statuses.split(", ")[0] + "'");
    setReport("ISP_MILL_REPORT_STATUS_CODE = '" + statuses.split(", ")[1] + "'");
    insertLumberLineFlag(1, 100);
    jdbcTemplate.update("INSERT INTO THE.MILL_REPORT_FLAG VALUES (2, 1, NULL, 200, NULL)");
    insertSubmissionFlag(3);

    reject().andExpect(status().isNoContent());

    assertThat(submission())
        .containsEntry("ISP_SUBMISSION_STATUS_CODE", "REJ")
        .containsEntry("MILL_REPORT_ID", null)
        .containsEntry("COMMENTS", "Wrong month")
        .containsEntry("CONTACT_NAME", "Pat Example")
        .containsEntry("UPDATE_USERID", APPROVER)
        .containsEntry("ENTRY_USERID", "BCEID\\CLERK1")
        .extractingByKey("REVISION_COUNT")
        .hasToString("2");
    assertThat(submission().get("SUBMISSION_ID"))
        .hasToString(String.valueOf(DIRECT_UPLOAD_TRACKING_NUMBER));
    assertThat(rowCount("MILL_REPORT")).isZero();
    assertThat(rowCount("MILL_REPORT_LUMBER_DETAIL")).isZero();
    assertThat(rowCount("MILL_REPORT_CHIP_DETAIL")).isZero();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT MILL_REPORT_FLAG_ID FROM THE.MILL_REPORT_FLAG", Long.class))
        .containsExactly(3L);
  }

  @Test
  void aReportWithErrorsAndFlagsCanBeRejectedByWhoeverLastChangedIt() throws Exception {
    setSubmission("UPDATE_USERID = 'IDIR\\JSMITH'");
    setLumberLine(100, "ISP_TREE_SPECIES_ID = NULL, VOLUME = -10");

    reject().andExpect(status().isNoContent());
  }

  @ParameterizedTest
  @CsvSource({"COM, APP", "INB, APP", "REJ, PRO"})
  void anApprovedOrRejectedSubmissionIsNotRejected(
      String submissionStatusCode, String millReportStatusCode) throws Exception {
    setSubmission("ISP_SUBMISSION_STATUS_CODE = '" + submissionStatusCode + "'");
    setReport("ISP_MILL_REPORT_STATUS_CODE = '" + millReportStatusCode + "'");

    reject()
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "Submission 5000 is already approved or rejected, so it cannot be"
                        + " rejected."));

    assertNothingChanged(submissionStatusCode, millReportStatusCode);
  }

  @Test
  void aReportStaffEnteredIsNotRejected() throws Exception {
    setSubmission("SUBMISSION_ID = NULL");

    reject()
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string("Submission 5000 was entered by staff, so it cannot be rejected."));

    assertNothingChanged("INB", "PRO");
  }

  @ParameterizedTest
  @CsvSource({"approve, approved", "reject, rejected"})
  void aSubmissionFromEsfIsDecidedInTheOriginalIsp(String decision, String decided)
      throws Exception {
    setSubmission("SUBMISSION_ID = 258985");

    decide(decision, "{\"revisionCount\": 1, \"reason\": \"Wrong month\"}")
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "Submission 5000 came through ESF, so it must be "
                        + decided
                        + " in the original ISP, which tells the mill the outcome."));

    assertNothingChanged("INB", "PRO");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"revisionCount\": 1}",
        "{\"revisionCount\": 1, \"reason\": \"  \"}",
        "{\"reason\": \"Wrong month\"}"
      })
  void aRejectionNeedsAReasonAndARevision(String body) throws Exception {
    decide("reject", body).andExpect(status().isBadRequest());

    assertNothingChanged("INB", "PRO");
  }

  /** Each é takes two of the column's 4,000 bytes. */
  @Test
  void aReasonThatDoesNotFitItsColumnIsRefused() throws Exception {
    decide("reject", "{\"revisionCount\": 1, \"reason\": \"" + "é".repeat(2001) + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "The reason is too long to store: it takes 4,002 bytes and the limit is"
                        + " 4,000."));

    assertNothingChanged("INB", "PRO");
  }

  /** Oracle allows two submissions to name one report, so the report must survive for the other. */
  @Test
  void aRejectionThatCannotDeleteTheReportChangesNothing() throws Exception {
    insertSubmission(5050);

    reject().andExpect(status().isBadRequest());

    assertNothingChanged("INB", "PRO");
  }

  @ParameterizedTest
  @CsvSource({"approve, approved", "reject, rejected"})
  void aSubmissionChangedAfterItWasReadIsRefused(String decision, String decided)
      throws Exception {
    decide(decision, "{\"revisionCount\": 0, \"reason\": \"Wrong month\"}")
        .andExpect(status().isConflict())
        .andExpect(
            content()
                .string(
                    "Submission 5000 was changed by BCEID\\CLERK1 after you opened it, so it was"
                        + " not "
                        + decided
                        + ". Review it again first."));

    assertNothingChanged("INB", "PRO");
  }

  @Test
  void aSubmissionThatNoLongerExistsIsRefused() throws Exception {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT_LUMBER_DETAIL");
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT_CHIP_DETAIL");
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT_SUBMISSION");

    approve()
        .andExpect(status().isConflict())
        .andExpect(
            content().string("Submission 5000 no longer exists, so it was not approved."));
  }

  /**
   * Starts the second decision while the first is uncommitted, checks that it waits, then commits
   * the first and checks that the second is refused for naming who decided before it.
   */
  private void assertSecondDecisionWaitsAndIsRefused(
      Runnable firstDecision, Runnable secondDecision) {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      Future<?> second =
          transactionTemplate.execute(
              status -> {
                firstDecision.run();
                Future<?> waiting = executor.submit(secondDecision);
                assertThatThrownBy(() -> waiting.get(300, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
                return waiting;
              });
      assertThatThrownBy(second::get)
          .isInstanceOf(ExecutionException.class)
          .hasCauseInstanceOf(StaleRevisionException.class)
          .hasMessageContaining("Submission 5000 was changed by IDIR\\FIRST after you opened it");
    }
  }

  @Test
  void aRejectionThatArrivesDuringAnApprovalLeavesTheReportApproved() {
    assertSecondDecisionWaitsAndIsRefused(
        () -> millReportDecisionService.approveSubmission(SUBMISSION, 1, "IDIR\\FIRST"),
        () ->
            millReportDecisionService.rejectSubmission(
                SUBMISSION, 1, "Wrong month", "IDIR\\SECOND"));

    assertThat(submission()).containsEntry("ISP_SUBMISSION_STATUS_CODE", "COM");
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM THE.MILL_REPORT"))
        .containsEntry("ISP_MILL_REPORT_STATUS_CODE", "APP");
  }

  @Test
  void anApprovalThatArrivesDuringARejectionApprovesNothing() {
    assertSecondDecisionWaitsAndIsRefused(
        () ->
            millReportDecisionService.rejectSubmission(
                SUBMISSION, 1, "Wrong month", "IDIR\\FIRST"),
        () -> millReportDecisionService.approveSubmission(SUBMISSION, 1, "IDIR\\SECOND"));

    assertThat(submission()).containsEntry("ISP_SUBMISSION_STATUS_CODE", "REJ");
    assertThat(rowCount("MILL_REPORT")).isZero();
  }

  /** What the original ISP does to the submission and report in the transaction that saves a line. */
  private void returnReportToDraft(String userid) {
    setSubmission(
        "ISP_SUBMISSION_STATUS_CODE = 'LOB', REVISION_COUNT = REVISION_COUNT + 1, UPDATE_USERID = '"
            + userid
            + "'");
    setReport("ISP_MILL_REPORT_STATUS_CODE = 'DFT', REVISION_COUNT = REVISION_COUNT + 1");
  }

  private void assertReportIsDraft() {
    assertThat(submission()).containsEntry("ISP_SUBMISSION_STATUS_CODE", "LOB");
    assertThat(jdbcTemplate.queryForMap("SELECT * FROM THE.MILL_REPORT"))
        .containsEntry("ISP_MILL_REPORT_STATUS_CODE", "DFT");
  }

  @Test
  void anApprovalThatArrivesAfterALineSaveReachedTheSubmissionIsRefused() {
    assertSecondDecisionWaitsAndIsRefused(
        () -> {
          setLumberLine(100, "VOLUME = -10");
          returnReportToDraft("IDIR\\FIRST");
        },
        () -> millReportDecisionService.approveSubmission(SUBMISSION, 1, "IDIR\\SECOND"));

    assertReportIsDraft();
  }

  /** An approval that waited for the line would deadlock, as the save goes on to wait for it. */
  @Test
  void aLineSaveThatReachesTheSubmissionAfterAnApprovalPutsTheReportBackToDraft() {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      transactionTemplate.executeWithoutResult(
          status -> {
            setLumberLine(100, "VOLUME = -10");
            assertThat(
                    executor.submit(
                        () ->
                            millReportDecisionService.approveSubmission(
                                SUBMISSION, 1, "IDIR\\SECOND")))
                .succeedsWithin(5, TimeUnit.SECONDS);
            assertThat(submission()).containsEntry("ISP_SUBMISSION_STATUS_CODE", "COM");
            returnReportToDraft("IDIR\\FIRST");
          });
    }

    assertReportIsDraft();
  }
}
