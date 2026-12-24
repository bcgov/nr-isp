package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.millreportvalidation.MillForReportMonth;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportHeaderFacts;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NoneInEffect;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NotAvailableToAccount;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.SeveralInEffect;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Answers the header rules from one {@link SubmissionMillResolver} lookup made for the signed-in
 * user's clients, and keeps what it answered, so one request resolves the mill once and checks its
 * lines against that same version.
 *
 * The lookup is the preview's {@link SubmissionMillResolver#resolveMillForReportMonth} or the
 * final save's {@link SubmissionMillResolver#lockAndResolveMillForFinalSave}, so the same header
 * rules, including a month already reported under another version of the mill number, run under
 * the final save's lock. Whatever the lookup throws reaches the header rules' caller unchanged.
 */
final class SubmissionMillHeaderFacts implements MillReportHeaderFacts {

  private final BiFunction<Long, YearMonth, SubmissionMillResolution> millLookup;

  /** Null until the header rules ask; they do not ask when the report period is invalid. */
  private SubmissionMillResolution resolution;

  SubmissionMillHeaderFacts(BiFunction<Long, YearMonth, SubmissionMillResolution> millLookup) {
    this.millLookup = Objects.requireNonNull(millLookup, "millLookup");
  }

  @Override
  public MillForReportMonth findMillForReportMonth(int millNumber, LocalDate reportMonthLastDay) {
    YearMonth reportMonth = YearMonth.from(reportMonthLastDay);
    if (!reportMonth.atEndOfMonth().equals(reportMonthLastDay)) {
      throw new IllegalArgumentException(
          "The mill is resolved for the last day of a month, not " + reportMonthLastDay);
    }
    if (resolution != null) {
      throw new IllegalStateException("The mill of a report is resolved once");
    }
    resolution =
        Objects.requireNonNull(millLookup.apply((long) millNumber, reportMonth), "resolution");
    return switch (resolution) {
      case Resolved resolved ->
          new MillForReportMonth.InEffect(
              resolved.millId(), resolved.anotherVersionHasReportForMonth());
      case NoneInEffect noneInEffect -> new MillForReportMonth.NoneInEffect();
      case SeveralInEffect severalInEffect -> new MillForReportMonth.SeveralInEffect();
      case NotAvailableToAccount notAvailableToAccount ->
          new MillForReportMonth.NotAvailableToSubmitter();
    };
  }

  /**
   * Answers only for the mill and month this request resolved, so it cannot be used to learn
   * whether another mill's month is approved.
   */
  @Override
  public boolean isReportMonthApproved(long millId, YearMonth reportMonth) {
    if (!(resolution instanceof Resolved resolved)
        || resolved.millId() != millId
        || !resolved.reportMonth().equals(reportMonth)) {
      throw new IllegalStateException("Only the mill this report resolved to can be asked about");
    }
    return resolved.reportMonthApproved();
  }

  /** What the lookup answered, or empty when the header rules did not ask. */
  Optional<SubmissionMillResolution> resolution() {
    return Optional.ofNullable(resolution);
  }
}
