package ca.bc.gov.nrs.isp.dto;

import java.time.YearMonth;

/**
 * A row of the staff Search: one {@code MILL_REPORT_SUBMISSION} attached to its report.
 *
 * @param millReportSubmissionId the ISP submission number
 * @param millReportId the report (mill and month) the submission belongs to
 * @param submissionId the tracking number, from ESF or a direct upload; null for staff entry
 * @param millReportUpdateUserid who last changed the report
 */
public record SearchSubmission(
    long millReportSubmissionId,
    long millReportId,
    Long submissionId,
    SubmissionSource submissionSource,
    String millReportStatusCode,
    YearMonth reportMonth,
    long millNumber,
    String millName,
    String ispSellPriceZoneCode,
    String contactName,
    String contactPhoneNumber,
    String millReportUpdateUserid) {}
