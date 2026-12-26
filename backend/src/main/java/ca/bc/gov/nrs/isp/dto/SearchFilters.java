package ca.bc.gov.nrs.isp.dto;

import java.time.YearMonth;
import java.util.List;

/**
 * The Search filters, bound from the query string. Each is optional, but the service requires at
 * least one.
 *
 * @param millIds {@code MILL_ID}s; cannot be combined with zones
 * @param sellPriceZoneCodes the mills' zones; cannot be combined with mill IDs
 * @param millReportStatusCode the report status
 * @param fromReportMonth the earliest report month, inclusive
 * @param toReportMonth the latest report month, inclusive
 */
public record SearchFilters(
    List<Long> millIds,
    List<String> sellPriceZoneCodes,
    String millReportStatusCode,
    YearMonth fromReportMonth,
    YearMonth toReportMonth) {}
