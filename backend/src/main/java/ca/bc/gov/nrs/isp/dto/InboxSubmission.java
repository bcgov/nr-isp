package ca.bc.gov.nrs.isp.dto;

import java.time.YearMonth;
import java.util.List;

/**
 * A row of the staff Inbox: one {@code MILL_REPORT_SUBMISSION}. A rejected submission detached
 * from its report has no report, month or mill, so those fields are null.
 *
 * @param millReportSubmissionId the ISP submission number
 * @param millReportId the report (mill and month) the submission belongs to
 * @param submissionId the tracking number, from ESF or a direct upload; null for staff entry
 * @param revisionCount what an approval or rejection of the row must send back, so it is refused if
 *     the submission changed after the user saw it
 * @param flagMessages one entry per open flag on the submission and its lumber and chip lines
 */
public record InboxSubmission(
    long millReportSubmissionId,
    Long millReportId,
    Long submissionId,
    SubmissionSource submissionSource,
    String submissionStatusCode,
    int revisionCount,
    YearMonth reportMonth,
    Long millNumber,
    String millName,
    String ispSellPriceZoneCode,
    String contactName,
    String contactPhoneNumber,
    List<String> flagMessages) {

  public InboxSubmission withFlagMessages(List<String> messages) {
    return new InboxSubmission(
        millReportSubmissionId,
        millReportId,
        submissionId,
        submissionSource,
        submissionStatusCode,
        revisionCount,
        reportMonth,
        millNumber,
        millName,
        ispSellPriceZoneCode,
        contactName,
        contactPhoneNumber,
        List.copyOf(messages));
  }
}
