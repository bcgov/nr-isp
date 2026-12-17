package ca.bc.gov.nrs.isp.dto;

import java.time.YearMonth;
import java.util.List;

/**
 * The Inbox filters, bound from the query string. Each is optional, but the service requires at
 * least one.
 *
 * @param millIds {@code MILL_ID}s; cannot be combined with zones
 * @param sellPriceZoneCodes the mills' zones; cannot be combined with mill IDs
 * @param submissionStatusCode the submission status; {@code REJ} also finds rejected submissions
 *     detached from their report
 * @param submissionId an exact ESF tracking number
 * @param fromReportMonth the earliest report month, inclusive
 * @param toReportMonth the latest report month, inclusive
 */
public record InboxFilters(
    List<Long> millIds,
    List<String> sellPriceZoneCodes,
    String submissionStatusCode,
    Long submissionId,
    YearMonth fromReportMonth,
    YearMonth toReportMonth) {}
