package ca.bc.gov.nrs.isp.millreportvalidation;

/**
 * Which mill a report is for, found from the mill number in the file and the last day of the
 * report month, and whether the submitter may report for it. Every variant is a definite answer. A
 * lookup that could not finish throws instead of choosing one (see {@link MillReportHeaderFacts}).
 */
public sealed interface MillForReportMonth {

  /**
   * Exactly one version of the mill number is in effect on the last day of the month, and the
   * submitter may report for it.
   *
   * @param millId the {@code MILL_ID} of that version, which owns the whole month's report
   * @param anotherVersionHasReportForMonth whether another version of the same mill number already
   *     has a report for the month. A new report would then make two for one mill and month, which
   *     only ministry staff can sort out. When the other version belongs to another account, the
   *     answer is {@link NotAvailableToSubmitter} instead, so saying so discloses nothing about
   *     another account.
   */
  record InEffect(long millId, boolean anotherVersionHasReportForMonth)
      implements MillForReportMonth {}

  /** No version of the mill number is in effect on the last day of the month. */
  record NoneInEffect() implements MillForReportMonth {}

  /**
   * More than one version of the mill number is in effect on the last day of the month, so the
   * report cannot be attributed until ministry staff correct the mill records.
   */
  record SeveralInEffect() implements MillForReportMonth {}

  /**
   * The submitter's account may not report for this mill number. It is the only answer such an
   * account gets, whatever the mill records hold, so it reveals nothing about other accounts'
   * mills.
   */
  record NotAvailableToSubmitter() implements MillForReportMonth {}
}
