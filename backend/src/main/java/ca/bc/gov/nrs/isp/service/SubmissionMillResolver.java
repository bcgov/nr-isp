package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NoneInEffect;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NotAvailableToAccount;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.SeveralInEffect;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Finds which mill version an uploaded report's mill number stands for, and whether the user may
 * report for it. A report names only a mill number, and one number can have several versions, each
 * with its own owner and period, so this is what stops one company seeing or sending another's
 * sales.
 *
 * The version in effect on the last day of the report month owns the month. The answer never
 * depends on the order of rows: zero or several versions in effect are their own answers.
 *
 * Every query that fails throws, and the exception reaches the caller unchanged. A failure is
 * never answered as "no mill in effect" or "not approved", which would reject or accept a file
 * because of a fault in the system.
 */
@Service
@Profile("oracle")
public class SubmissionMillResolver {

  private final MillRepository millRepository;

  public SubmissionMillResolver(MillRepository millRepository) {
    this.millRepository = millRepository;
  }

  /**
   * Resolves the mill number for the report month within the user's clients.
   *
   * The checks run in an order that tells a submitter nothing about another client's mill:
   *
   * 1. Find the versions in effect on the month's last day. Unless the user is staff, there must
   *    be at least one and each must belong to one of the user's clients; otherwise the answer
   *    is {@link NotAvailableToAccount}, whatever the rows hold.
   * 2. None in effect, which only staff can reach, is {@link NoneInEffect}; several is {@link
   *    SeveralInEffect}.
   * 3. With exactly one, look for reports for the month on the number's other versions. If one
   *    of those versions belongs to a client outside the user's scope, the answer is {@link
   *    NotAvailableToAccount}, so another client's report is never disclosed.
   * 4. Only then read approval and the filed reports for that version and month.
   *
   * This is for a preview. It always runs in a serializable transaction of its own, because
   * joining a caller's would silently keep the caller's isolation. Every query then sees the same
   * data: a mill reassigned between two of them cannot pair its former client's access with its new
   * client's report status. A final save uses {@link #lockAndResolveMillForFinalSave} instead.
   */
  @Transactional(
      readOnly = true,
      propagation = Propagation.REQUIRES_NEW,
      isolation = Isolation.SERIALIZABLE)
  public SubmissionMillResolution resolveMillForReportMonth(
      long millNumber, YearMonth reportMonth, ClientScope clientScope) {
    return resolve(millNumber, reportMonth, clientScope);
  }

  private SubmissionMillResolution resolve(
      long millNumber, YearMonth reportMonth, ClientScope clientScope) {
    Objects.requireNonNull(reportMonth, "reportMonth");
    Objects.requireNonNull(clientScope, "clientScope");

    List<Mill> versionsInEffect =
        millRepository.findVersionsInEffectOn(millNumber, dayThatDecidesTheMill(reportMonth));
    if (!clientScope.isUnrestricted() && versionsInEffect.isEmpty()) {
      return new NotAvailableToAccount();
    }
    if (!versionsInEffect.stream()
        .allMatch(version -> scopeCovers(clientScope, version.clientNumber()))) {
      return new NotAvailableToAccount();
    }
    if (versionsInEffect.isEmpty()) {
      return new NoneInEffect();
    }
    if (versionsInEffect.size() > 1) {
      return new SeveralInEffect();
    }

    Mill mill = versionsInEffect.getFirst();
    List<String> clientNumbersOfOtherVersionsWithReport =
        millRepository.findClientNumbersOfOtherVersionsWithReportForMonth(
            millNumber, mill.millId(), reportMonth);
    if (!clientNumbersOfOtherVersionsWithReport.stream()
        .allMatch(clientNumber -> scopeCovers(clientScope, clientNumber))) {
      return new NotAvailableToAccount();
    }
    boolean reportMonthApproved =
        millRepository.hasApprovedReportForMonth(mill.millId(), reportMonth);
    return new Resolved(
        mill.millId(),
        mill.millNumber(),
        mill.millName(),
        mill.clientNumber(),
        mill.clientLocnCode(),
        mill.ispSellPriceZoneCode(),
        mill.revisionCount(),
        reportMonth,
        reportMonthApproved,
        !clientNumbersOfOtherVersionsWithReport.isEmpty(),
        millRepository.findReportsOfMillForMonth(mill.millId(), reportMonth));
  }

  /**
   * The final save's form of {@link #resolveMillForReportMonth}, for the transaction that writes
   * the report. Call it before that transaction writes anything.
   *
   * It locks every version of the mill number, as Mills changes do, so until the transaction
   * ends no Mills change and no other final save for the number can change the answer. It then
   * resolves again with the user's current scope, so a grant removed since the preview takes
   * effect, and refuses the save when the version it resolves is not the one previewed: another
   * {@code MILL_ID}, client or revision. Because the scope check comes first, that refusal is only
   * ever about a mill the user may see.
   *
   * The lock holds back only writers that take it first: this application's Mills changes and
   * final saves. A writer that changes {@code MILL} or {@code MILL_REPORT} without locking the
   * mill's versions first, such as a staff approval that does not take the lock, can still change
   * the answer before this transaction commits.
   *
   * @param previewedMill what the preview resolved, from {@link Resolved#asPreviewed()}
   * @throws StaleRevisionException when the resolved version is not the one previewed; the client
   *     should preview the file again
   * @throws org.springframework.transaction.IllegalTransactionStateException when called outside a
   *     transaction, where the lock would be released before anything is written
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public SubmissionMillResolution lockAndResolveMillForFinalSave(
      long millNumber,
      YearMonth reportMonth,
      ClientScope clientScope,
      PreviewedSubmissionMill previewedMill) {
    Objects.requireNonNull(previewedMill, "previewedMill");

    millRepository.lockVersionsOfMillNumber(millNumber);
    SubmissionMillResolution resolution = resolve(millNumber, reportMonth, clientScope);
    if (resolution instanceof Resolved resolved && !resolved.asPreviewed().equals(previewedMill)) {
      throw new StaleRevisionException(
          "Mill "
              + millNumber
              + " changed after your preview, so nothing was saved. Preview the file again.");
    }
    return resolution;
  }

  /**
   * The day whose version owns the whole report month: the month's last day, 29 February in a leap
   * year. A version that takes over during the month files for all of it, and the earlier owner
   * cannot file for a month that ends after their version expires.
   *
   * Provisional, pending the business owner's confirmation. The schema cannot represent a
   * mid-month split between two owners.
   */
  static LocalDate dayThatDecidesTheMill(YearMonth reportMonth) {
    return reportMonth.atEndOfMonth();
  }

  /**
   * Whether the user may see a mill version of this client. Only the client number counts: a grant
   * for a forest client covers every one of its locations. Provisional, pending the business
   * owner's confirmation; FAM grants cannot name a location.
   */
  private static boolean scopeCovers(ClientScope clientScope, String clientNumber) {
    return clientScope.permits(clientNumber);
  }
}
