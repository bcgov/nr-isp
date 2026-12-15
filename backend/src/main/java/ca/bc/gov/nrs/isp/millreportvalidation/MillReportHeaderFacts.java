package ca.bc.gov.nrs.isp.millreportvalidation;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * The stored facts the header rules need. The rules never query the database themselves; an
 * implementation bound to the submitter's account answers these questions.
 *
 * <p>Each method returns a definite answer or throws. A query that fails, for example because the
 * database is unavailable, must throw: answering "no mill" or "not approved" for a failed query
 * would reject or accept the submitter's file because of a fault in the system. The header rules
 * never catch what these methods throw, so the failure reaches the caller as a system failure and
 * not as a finding.
 */
public interface MillReportHeaderFacts {

  /**
   * Finds the mill that reports under this number for the month ending on the given day.
   *
   * @param millNumber the mill number as submitted
   * @param reportMonthLastDay the last calendar day of the report month, a date with no time or
   *     zone. The mill version in effect on this day owns the month.
   */
  MillForReportMonth findMillForReportMonth(int millNumber, LocalDate reportMonthLastDay);

  /**
   * Whether ministry staff have already approved this mill's report for this month. An approved
   * month cannot be replaced by an upload.
   *
   * @param millId the {@code MILL_ID} from {@link MillForReportMonth.InEffect}
   * @param reportMonth the report's year and month
   */
  boolean isReportMonthApproved(long millId, YearMonth reportMonth);
}
