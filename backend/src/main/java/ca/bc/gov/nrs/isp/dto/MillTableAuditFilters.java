package ca.bc.gov.nrs.isp.dto;

import java.time.YearMonth;
import java.util.List;

/**
 * What the Mill Table Audit report (R10) covers, bound from the query string. Both months are
 * required, and either mills or zones.
 *
 * @param millIds {@code MILL_ID}s; cannot be combined with zones
 * @param sellPriceZoneCodes the zones the mills were in after each change; cannot be combined with
 *     mill IDs
 * @param fromAuditMonth the earliest month of a change, inclusive
 * @param toAuditMonth the latest month of a change, inclusive
 */
public record MillTableAuditFilters(
    List<Long> millIds,
    List<String> sellPriceZoneCodes,
    YearMonth fromAuditMonth,
    YearMonth toAuditMonth) {}
