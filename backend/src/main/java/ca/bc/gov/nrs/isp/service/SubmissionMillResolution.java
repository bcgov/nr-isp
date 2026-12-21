package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.MillReportPreview.FiledMillReport;
import java.time.YearMonth;
import java.util.List;

/**
 * What a mill number in an uploaded report means for the report month and the user's forest
 * clients. {@link SubmissionMillResolver} gives exactly one of these answers, or throws when it
 * cannot find out.
 *
 * A submitter gets an answer other than {@link NotAvailableToAccount} only when every mill
 * version that answer depends on belongs to one of their clients, so no answer tells them anything
 * about another client's mill. Staff see every client and never get {@link NotAvailableToAccount}.
 */
public sealed interface SubmissionMillResolution {

  /**
   * Exactly one version of the mill number is in effect on the last day of the report month, so it
   * owns the whole month, and the user may report for it.
   *
   * The client and location describe this version at lookup time. A version can be reassigned
   * in place, so this result alone cannot authorize access to earlier submissions.
   *
   * @param millId the version's {@code MILL_ID}, which the report and its submission attach to
   * @param clientNumber eight digits, leading zeros kept
   * @param ispSellPriceZoneCode the version's zone, which the range checks use; may be null.
   *     Provisional, pending the business owner's confirmation: the zone of the version in effect
   *     at the month's end, not of the version in effect on the day the report is processed.
   * @param revisionCount the version's {@code REVISION_COUNT}, which the final save compares
   * @param reportMonthApproved whether this version already has a report for the month that staff
   *     have approved, which an upload cannot replace
   * @param anotherVersionHasReportForMonth whether another version of the mill number already has a
   *     report for the month, for example one filed by an earlier owner before a transfer was
   *     recorded. A new report would then make two for one mill and month, so it needs staff.
   * @param reportsAlreadyFiledForMonth reports on this version, read with the ownership and
   *     approval checks so a preview never selects a replacement from a later owner's reports
   */
  record Resolved(
      long millId,
      long millNumber,
      String millName,
      String clientNumber,
      String clientLocnCode,
      String ispSellPriceZoneCode,
      int revisionCount,
      YearMonth reportMonth,
      boolean reportMonthApproved,
      boolean anotherVersionHasReportForMonth,
      List<FiledMillReport> reportsAlreadyFiledForMonth)
      implements SubmissionMillResolution {

    public Resolved {
      reportsAlreadyFiledForMonth = List.copyOf(reportsAlreadyFiledForMonth);
    }

    /** The values the final save checks, to hand back to the client with the preview. */
    public PreviewedSubmissionMill asPreviewed() {
      return new PreviewedSubmissionMill(millId, clientNumber, revisionCount);
    }
  }

  /**
   * No version of the mill number is in effect on the last day of the report month: the number is
   * unknown, or every version has expired or has not started by then. Only staff get this answer.
   */
  record NoneInEffect() implements SubmissionMillResolution {}

  /**
   * Several versions of the mill number are in effect on the last day of the report month, and the
   * user's scope covers all of them. The data is ambiguous and needs staff; the lookup never picks
   * one.
   */
  record SeveralInEffect() implements SubmissionMillResolution {}

  /**
   * The answer a submitter gets for every mill number and month that cannot be tied to their own
   * clients alone: a version in effect belongs to another client, no version is in effect, or the
   * one version in effect is theirs but another client's version already has a report for the month.
   * It carries nothing, so it reveals nothing about which of these applies.
   */
  record NotAvailableToAccount() implements SubmissionMillResolution {}
}
