package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.SubmissionSource;
import ca.bc.gov.nrs.isp.exception.MillReportProblemsException;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportHeaderValidator;
import ca.bc.gov.nrs.isp.millreportvalidation.StoredChipLine;
import ca.bc.gov.nrs.isp.millreportvalidation.StoredLineValidator;
import ca.bc.gov.nrs.isp.millreportvalidation.StoredLumberLine;
import ca.bc.gov.nrs.isp.repository.MillReportDecisionRepository;
import ca.bc.gov.nrs.isp.repository.MillReportDecisionRepository.LockedReport;
import ca.bc.gov.nrs.isp.repository.MillReportDecisionRepository.LockedSubmission;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository.OpenFlag;
import ca.bc.gov.nrs.isp.security.AuditUserId;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Approves and rejects mill report submissions. The statuses a decision starts from and ends at
 * are fixed here and never taken from the request, and every check runs in the transaction that
 * records the decision, while it holds locks on the submission and its report.
 *
 * The lines are read without a lock, because whoever saves a line also updates its submission in
 * the same transaction, in the original ISP too. A line saved first raises the submission's
 * revision count, so the decision is refused. A line saved second waits for the decision, then puts
 * the report back to draft. Either way no approved report holds a line that was not checked. Locks
 * on the lines would not stop a new line being added, and could deadlock with the original ISP.
 *
 * Two people deciding on one submission take turns. The first decision raises the submission's
 * revision count, so the second no longer matches the one its user read and is refused.
 */
@Service
@Profile("oracle")
public class MillReportDecisionService {

  private static final Logger log = LoggerFactory.getLogger(MillReportDecisionService.class);

  private static final String WAITING_FOR_DECISION = "INB";

  /** A submission goes back to the lobby when staff save its report as a draft. */
  private static final Set<String> REJECTABLE_SUBMISSION_STATUSES =
      Set.of("LOB", WAITING_FOR_DECISION);

  private static final String APPROVED_REPORT = "APP";

  /** Processing, or unapproved after an earlier approval. */
  private static final Set<String> APPROVABLE_REPORT_STATUSES = Set.of("PRO", "UAP");

  /** The size of {@code MILL_REPORT_SUBMISSION.COMMENTS}, which is set in bytes. */
  private static final int REASON_MAX_BYTES = 4000;

  private static final int MOST_PROBLEMS_LISTED = 10;

  private final MillReportDecisionRepository decisionRepository;
  private final SubmissionListRepository submissionListRepository;
  private final MillRepository millRepository;
  private final MillReportHeaderValidator millReportHeaderValidator;
  private final StoredLineValidator storedLineValidator;
  private final LumberReferenceFacts lumberReferenceFacts;
  private final ChipLineFacts chipLineFacts;

  public MillReportDecisionService(
      MillReportDecisionRepository decisionRepository,
      SubmissionListRepository submissionListRepository,
      MillRepository millRepository,
      MillReportHeaderValidator millReportHeaderValidator,
      StoredLineValidator storedLineValidator,
      LumberReferenceFacts lumberReferenceFacts,
      ChipLineFacts chipLineFacts) {
    this.decisionRepository = decisionRepository;
    this.submissionListRepository = submissionListRepository;
    this.millRepository = millRepository;
    this.millReportHeaderValidator = millReportHeaderValidator;
    this.storedLineValidator = storedLineValidator;
    this.lumberReferenceFacts = lumberReferenceFacts;
    this.chipLineFacts = chipLineFacts;
  }

  /**
   * Approves the submission's report, so that its sales count. Refused when the submission is not
   * waiting for a decision, when the user was the last to change it, or when the report has errors
   * or flags that nobody has overridden.
   *
   * @param revisionCount the submission's revision the user read
   * @param auditUserId the approver's {@code AuditUserId}, such as {@code IDIR\JSMITH}
   */
  @Transactional
  public void approveSubmission(
      long millReportSubmissionId, int revisionCount, String auditUserId) {
    LockedSubmission submission =
        lockUnchangedSubmission(millReportSubmissionId, revisionCount, "approved");
    LockedReport report = lockReportOrNull(submission);
    if (report == null
        || !WAITING_FOR_DECISION.equals(submission.submissionStatusCode())
        || !APPROVABLE_REPORT_STATUSES.contains(report.millReportStatusCode())) {
      throw new ValidationConstraintViolationException(
          "Submission " + millReportSubmissionId + " is not waiting for approval.");
    }
    if (AuditUserId.isSameUser(submission.updateUserid(), auditUserId)) {
      throw new ValidationConstraintViolationException(
          "You were the last person to change submission "
              + millReportSubmissionId
              + ", so someone else must approve it.");
    }
    refuseReportWithProblems(submission, report);
    decisionRepository.approve(millReportSubmissionId, report.millReportId(), auditUserId);
    log.info("Submission {} approved by {}", millReportSubmissionId, auditUserId);
  }

  /**
   * Rejects a submission the mill sent in and deletes its report and lines, so that none of its
   * sales count and the mill can submit the month again. Refused for a report staff entered, which
   * has nobody to send it back to, and for an approved one, whose sales already count.
   *
   * @param revisionCount the submission's revision the user read
   * @param reason why, for the mill to read; it replaces the comment the mill sent, which the
   *     submission's audit rows keep
   * @param auditUserId the user's {@code AuditUserId}, such as {@code IDIR\JSMITH}
   */
  @Transactional
  public void rejectSubmission(
      long millReportSubmissionId, int revisionCount, String reason, String auditUserId) {
    int reasonBytes = reason.strip().getBytes(StandardCharsets.UTF_8).length;
    if (reasonBytes > REASON_MAX_BYTES) {
      throw new ValidationConstraintViolationException(
          String.format(
              Locale.ROOT,
              "The reason is too long to store: it takes %,d bytes and the limit is %,d.",
              reasonBytes,
              REASON_MAX_BYTES));
    }
    LockedSubmission submission =
        lockUnchangedSubmission(millReportSubmissionId, revisionCount, "rejected");
    if (submission.submissionId() == null) {
      throw new ValidationConstraintViolationException(
          "Submission "
              + millReportSubmissionId
              + " was entered by staff, so it cannot be rejected.");
    }
    LockedReport report = lockReportOrNull(submission);
    if (!REJECTABLE_SUBMISSION_STATUSES.contains(submission.submissionStatusCode())
        || (report != null && APPROVED_REPORT.equals(report.millReportStatusCode()))) {
      throw new ValidationConstraintViolationException(
          "Submission "
              + millReportSubmissionId
              + " is already approved or rejected, so it cannot be rejected.");
    }
    decisionRepository.rejectAndDeleteReport(submission, reason.strip(), auditUserId);
    log.info("Submission {} rejected by {}", millReportSubmissionId, auditUserId);
  }

  /**
   * The submission, locked, provided it is still as the user saw it and is decided here.
   *
   * Submissions that came through ESF are decided in the original ISP, which tells ESF the outcome.
   * Nothing here does, so a decision made here would leave the mill waiting for an answer.
   */
  private LockedSubmission lockUnchangedSubmission(
      long millReportSubmissionId, int revisionCount, String decision) {
    LockedSubmission submission =
        decisionRepository
            .lockSubmission(millReportSubmissionId)
            .orElseThrow(
                () ->
                    new StaleRevisionException(
                        "Submission "
                            + millReportSubmissionId
                            + " no longer exists, so it was not "
                            + decision
                            + "."));
    if (submission.revisionCount() != revisionCount) {
      throw new StaleRevisionException(
          "Submission "
              + millReportSubmissionId
              + " was changed by "
              + submission.updateUserid()
              + " after you opened it, so it was not "
              + decision
              + ". Review it again first.");
    }
    if (SubmissionSource.fromSubmissionId(submission.submissionId()) == SubmissionSource.ESF) {
      throw new ValidationConstraintViolationException(
          "Submission "
              + millReportSubmissionId
              + " came through ESF, so it must be "
              + decision
              + " in the original ISP, which tells the mill the outcome.");
    }
    return submission;
  }

  private LockedReport lockReportOrNull(LockedSubmission submission) {
    return submission.millReportId() == null
        ? null
        : decisionRepository.lockReport(submission.millReportId());
  }

  /**
   * Refuses a report with an error, then one with an open flag. The flags stored with the report
   * are the ones the Inbox shows, and any of them blocks. The lines are also checked afresh, which
   * finds what was never flagged when they were saved. Both are listed together, so staff do not
   * correct one only to be refused for the other.
   */
  private void refuseReportWithProblems(LockedSubmission submission, LockedReport report) {
    long millReportSubmissionId = submission.millReportSubmissionId();
    List<MillReportFinding> periodErrors =
        millReportHeaderValidator.validateReportPeriod(
            report.reportYear(), report.reportMonth(), null);
    if (!periodErrors.isEmpty()) {
      throw hasErrors(millReportSubmissionId, periodErrors);
    }
    LocalDate reportMonthLastDay =
        YearMonth.of(report.reportYear(), report.reportMonth()).atEndOfMonth();
    Mill mill = millRepository.findById(report.millId()).orElseThrow();
    if (mill.effectiveDate().isAfter(reportMonthLastDay)
        || mill.expiryDate().isBefore(reportMonthLastDay)) {
      throw hasErrors(
          millReportSubmissionId,
          List.of(
              MillReportFinding.reportError(
                  null,
                  MillReportHeaderValidator.MILL_NOT_IN_EFFECT,
                  "Mill "
                      + mill.millNumber()
                      + " is not in effect on "
                      + reportMonthLastDay
                      + ".")));
    }

    List<MillReportFinding> findings =
        lineFindings(millReportSubmissionId, mill.ispSellPriceZoneCode(), reportMonthLastDay);
    List<MillReportFinding> errors =
        findings.stream().filter(MillReportFinding::isBlockingError).toList();
    if (!errors.isEmpty()) {
      throw hasErrors(millReportSubmissionId, errors);
    }
    List<String> openFlags = describeOpenFlags(millReportSubmissionId, findings);
    if (!openFlags.isEmpty()) {
      throw new MillReportProblemsException(
          "Submission "
              + millReportSubmissionId
              + " cannot be approved until its flags are corrected or overridden: "
              + list(openFlags));
    }
  }

  /**
   * The stored flags, then the ones just found. A stored flag of a kind that was found again is left
   * out, because the finding says the same and names the line.
   */
  private List<String> describeOpenFlags(
      long millReportSubmissionId, List<MillReportFinding> foundFlags) {
    Set<String> foundFlagCodes =
        foundFlags.stream().map(MillReportFinding::code).collect(Collectors.toSet());
    Stream<String> flagsOnlyStored =
        submissionListRepository
            .findOpenFlags(List.of(millReportSubmissionId))
            .getOrDefault(millReportSubmissionId, List.of())
            .stream()
            .filter(flag -> !foundFlagCodes.contains(flag.messageName()))
            .map(OpenFlag::description);
    return Stream.concat(
            flagsOnlyStored, foundFlags.stream().map(MillReportDecisionService::describe))
        .toList();
  }

  private List<MillReportFinding> lineFindings(
      long millReportSubmissionId, String sellPriceZoneCode, LocalDate reportMonthLastDay) {
    LumberReferenceFacts lumberFacts =
        RememberedAnswers.of(LumberReferenceFacts.class, lumberReferenceFacts);
    ChipLineFacts chipFacts = RememberedAnswers.of(ChipLineFacts.class, chipLineFacts);
    List<MillReportFinding> findings = new ArrayList<>();
    int position = 0;
    for (StoredLumberLine line :
        decisionRepository.findLumberLines(millReportSubmissionId, reportMonthLastDay)) {
      position++;
      findings.addAll(
          storedLineValidator.validateLumberLine(
              line, position, sellPriceZoneCode, reportMonthLastDay, lumberFacts));
    }
    position = 0;
    for (StoredChipLine line :
        decisionRepository.findChipLines(millReportSubmissionId, reportMonthLastDay)) {
      position++;
      findings.addAll(
          storedLineValidator.validateChipLine(
              line, position, sellPriceZoneCode, reportMonthLastDay, chipFacts));
    }
    return findings;
  }

  private static MillReportProblemsException hasErrors(
      long millReportSubmissionId, List<MillReportFinding> errors) {
    return new MillReportProblemsException(
        "Submission "
            + millReportSubmissionId
            + " cannot be approved until its errors are corrected: "
            + list(errors.stream().map(MillReportDecisionService::describe).toList()));
  }

  private static String describe(MillReportFinding finding) {
    if (finding.submittedDetail() == null) {
      return finding.message();
    }
    String lineType =
        finding.submittedDetail().detailType() == DetailType.LUMBER ? "Lumber line " : "Chip line ";
    return lineType + finding.submittedDetail().positionInFile() + ": " + finding.message();
  }

  private static String list(List<String> problems) {
    String listed =
        problems.stream()
            .limit(MOST_PROBLEMS_LISTED)
            .map(problem -> problem.endsWith(".") ? problem : problem + ".")
            .collect(Collectors.joining(" "));
    int notListed = problems.size() - MOST_PROBLEMS_LISTED;
    return notListed > 0 ? listed + " And " + notListed + " more." : listed;
  }
}
