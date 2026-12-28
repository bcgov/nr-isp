package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.MillUpdate;
import ca.bc.gov.nrs.isp.dto.NewMill;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.ClientLocationRepository;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import com.lowagie.text.Document;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mill names maintenance. One mill number can have several versions, each a {@code MILL} row with
 * its own {@code MILL_ID}, owner and effective period, for example after the mill changes hands.
 * Adding a mill number and adding a version of an existing one are separate operations, and an edit
 * names the version by {@code MILL_ID} together with the revision count the user read, so it can
 * neither land on another version nor overwrite a change the user has not seen.
 */
@Service
@Profile("oracle")
public class MillService {

  /** Expiry given to a new version that has none: open-ended, matching the column default. */
  static final LocalDate OPEN_EXPIRY_DATE = LocalDate.of(9999, 12, 31);

  /** The largest mill number the report file's schema allows; the smallest is 0. */
  static final long LARGEST_REPORTABLE_MILL_NUMBER = 9999;

  private static final Logger log = LoggerFactory.getLogger(MillService.class);

  private static final String[] EXPORT_HEADERS = {
    "Mill Number",
    "Mill Name",
    "Zone",
    "Client Number",
    "Client Location",
    "Comments",
    "Effective Date",
    "Expiry Date",
    "Update Date",
    "Update ID"
  };

  private static final float[] PDF_COLUMN_WIDTHS = {80, 150, 100, 80, 80, 80, 80, 150, 80, 80};

  private static final DateTimeFormatter EXPORT_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

  private final MillRepository millRepository;
  private final ClientLocationRepository clientLocationRepository;

  public MillService(
      MillRepository millRepository, ClientLocationRepository clientLocationRepository) {
    this.millRepository = millRepository;
    this.clientLocationRepository = clientLocationRepository;
  }

  @Transactional(readOnly = true)
  public List<Mill> getMills() {
    return millRepository.findAll();
  }

  /**
   * Adds a mill number that has no versions yet. It must be one a report file can name, or the mill
   * could never report. Mills already recorded under other numbers can still get new versions.
   *
   * @param auditUserId the user's {@code AuditUserId}, such as {@code IDIR\JSMITH}, for the entry
   *     and update user columns
   */
  @Transactional
  public Mill createMill(NewMill newMill, String auditUserId) {
    if (newMill.millNumber() < 0 || newMill.millNumber() > LARGEST_REPORTABLE_MILL_NUMBER) {
      throw new ValidationConstraintViolationException(
          "Mill number must be from 0 to "
              + LARGEST_REPORTABLE_MILL_NUMBER
              + ", the numbers a mill report can use.");
    }
    List<Mill> versions = lockVersionsForChange(newMill.millNumber());
    if (!versions.isEmpty()) {
      throw new ValidationConstraintViolationException(
          "Mill number "
              + newMill.millNumber()
              + " already exists. To record a new owner or period for it, add a new version of"
              + " that mill number instead.");
    }
    return insertVersion(newMill, versions, auditUserId);
  }

  /**
   * Adds a version of an existing mill number, for example for the mill's owner from a given date.
   *
   * @param auditUserId the user's {@code AuditUserId}, such as {@code IDIR\JSMITH}, for the entry
   *     and update user columns
   */
  @Transactional
  public Mill addMillVersion(NewMill newMill, String auditUserId) {
    List<Mill> versions = lockVersionsForChange(newMill.millNumber());
    if (versions.isEmpty()) {
      throw new ValidationConstraintViolationException(
          "Mill number "
              + newMill.millNumber()
              + " does not exist, so it has no versions to add to. Add it as a new mill instead.");
    }
    return insertVersion(newMill, versions, auditUserId);
  }

  /**
   * Edits one mill version. The edit is refused as stale when the version has changed since the
   * user read it at {@code update.revisionCount()}, or no longer exists.
   *
   * @param auditUserId the user's {@code AuditUserId}, such as {@code IDIR\JSMITH}, for the entry
   *     and update user columns
   */
  @Transactional
  public Mill updateMill(long millId, MillUpdate update, String auditUserId) {
    Mill unlocked = millRepository.findById(millId).orElseThrow(() -> noLongerExists(millId));
    List<Mill> versions = lockVersionsForChange(unlocked.millNumber());
    Mill current =
        versions.stream()
            .filter(version -> version.millId() == millId)
            .findFirst()
            .orElseThrow(() -> noLongerExists(millId));
    if (current.revisionCount() != update.revisionCount()) {
      throw changedSinceRead(
          current,
          "so your change was not saved. Review the current values and make your change again.");
    }

    requireEffectiveNotAfterExpiry(update.effectiveDate(), update.expiryDate());
    // Allow an unrelated edit to an existing shared name.
    if (!current.millName().strip().equalsIgnoreCase(update.millName().strip())) {
      requireAvailableMillName(current.millNumber(), update.millName());
    }
    // Validate the client location only when it changes, so an unrelated edit still saves after
    // the existing CLIENT_LOCATION row is deactivated.
    if (!Objects.equals(current.clientNumber(), update.clientNumber())
        || !Objects.equals(current.clientLocnCode(), update.clientLocnCode())) {
      requireKnownClientLocation(update.clientNumber(), update.clientLocnCode());
    }
    // An edit that keeps the dates leaves the overlaps as they were, so it still saves where
    // versions recorded before this check already overlap.
    if (!current.effectiveDate().equals(update.effectiveDate())
        || !current.expiryDate().equals(update.expiryDate())) {
      refuseOverlap(
          update.effectiveDate(),
          update.expiryDate(),
          versions.stream().filter(version -> version.millId() != millId).toList());
    }

    Mill changed =
        new Mill(
            millId,
            current.millNumber(),
            update.millName(),
            update.ispSellPriceZoneCode(),
            update.clientNumber(),
            update.clientLocnCode(),
            update.effectiveDate(),
            update.expiryDate(),
            update.comments(),
            current.revisionCount(),
            current.entryUserid(),
            current.entryTimestamp(),
            auditUserId,
            null);
    if (millRepository.updateIfRevisionMatches(changed, update.revisionCount()) == 0) {
      throw changedSinceRead(
          current,
          "so your change was not saved. Review the current values and make your change again.");
    }
    log.info("Updated mill {} (ID {})", current.millNumber(), millId);
    return millRepository.findById(millId).orElseThrow();
  }

  /**
   * Deletes the mill and records the deletion in {@code MILL_AUDIT}. Returns false when no mill has
   * the ID. The delete is refused as stale when the mill has changed since the user read it at
   * {@code revisionCount}. The {@code MREP_MILL_FK} foreign key refuses to delete a mill that has
   * sales summary reports; the exception rolls the audit row back with the rest of the transaction.
   *
   * @param auditUserId the deleting user's {@code AuditUserId}, such as {@code IDIR\JSMITH},
   *     recorded in the audit row
   */
  @Transactional
  public boolean deleteMill(long millId, int revisionCount, String auditUserId) {
    Optional<Mill> current = millRepository.lockById(millId);
    if (current.isEmpty()) {
      return false;
    }
    if (current.get().revisionCount() != revisionCount) {
      throw changedSinceRead(
          current.get(), "so it was not deleted. Review the current values before deleting it.");
    }
    millRepository.insertDeleteAudit(millId, auditUserId);
    millRepository.deleteById(millId);
    log.info("Deleted mill ID {} for {}", millId, auditUserId);
    return true;
  }

  @Transactional(readOnly = true)
  public byte[] exportMillsAsCsv() {
    StringBuilder csv = new StringBuilder(String.join(",", EXPORT_HEADERS)).append('\n');
    for (Mill mill : millRepository.findAll()) {
      csv.append(mill.millNumber())
          .append(',')
          .append(quoted(mill.millName()))
          .append(',')
          .append(quoted(mill.ispSellPriceZoneCode()))
          .append(',')
          .append(quoted(mill.clientNumber()))
          .append(',')
          .append(quoted(mill.clientLocnCode()))
          .append(',')
          .append(quoted(mill.comments()))
          .append(',')
          .append(formatDate(mill.effectiveDate()))
          .append(',')
          .append(formatDate(mill.expiryDate()))
          .append(',')
          .append(formatDate(mill.updateTimestamp()))
          .append(',')
          .append(quoted(mill.updateUserid()))
          .append('\n');
    }
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }

  @Transactional(readOnly = true)
  public byte[] exportMillsAsPdf() {
    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
    Document document = new Document(PageSize.A4.rotate());
    PdfWriter.getInstance(document, pdf);
    document.open();
    document.add(new Paragraph("Mills Report"));

    PdfPTable table = new PdfPTable(PDF_COLUMN_WIDTHS);
    table.setWidthPercentage(100);
    table.setSpacingBefore(10);
    table.setHeaderRows(1);
    for (String header : EXPORT_HEADERS) {
      table.addCell(header);
    }
    for (Mill mill : millRepository.findAll()) {
      Stream.of(
              String.valueOf(mill.millNumber()),
              mill.millName(),
              mill.ispSellPriceZoneCode(),
              mill.clientNumber(),
              mill.clientLocnCode(),
              mill.comments(),
              formatDate(mill.effectiveDate()),
              formatDate(mill.expiryDate()),
              formatDate(mill.updateTimestamp()),
              mill.updateUserid())
          .map(value -> Objects.toString(value, ""))
          .forEach(table::addCell);
    }
    document.add(table);
    document.close();
    return pdf.toByteArray();
  }

  /** The versions as the previous mill change left them, locked until this one ends. */
  private List<Mill> lockVersionsForChange(long millNumber) {
    millRepository.lockMillChanges();
    return millRepository.lockVersionsOfMillNumber(millNumber);
  }

  private Mill insertVersion(NewMill newMill, List<Mill> existingVersions, String auditUserId) {
    LocalDate expiryDate = newMill.expiryDate() != null ? newMill.expiryDate() : OPEN_EXPIRY_DATE;
    requireEffectiveNotAfterExpiry(newMill.effectiveDate(), expiryDate);
    requireAvailableMillName(newMill.millNumber(), newMill.millName());
    requireKnownClientLocation(newMill.clientNumber(), newMill.clientLocnCode());
    refuseOverlap(newMill.effectiveDate(), expiryDate, existingVersions);

    long millId = millRepository.nextMillId();
    millRepository.insert(
        new Mill(
            millId,
            newMill.millNumber(),
            newMill.millName(),
            newMill.ispSellPriceZoneCode(),
            newMill.clientNumber(),
            newMill.clientLocnCode(),
            newMill.effectiveDate(),
            expiryDate,
            newMill.comments(),
            0,
            auditUserId,
            null,
            auditUserId,
            null));
    log.info("Created mill {} (ID {})", newMill.millNumber(), millId);
    return millRepository.findById(millId).orElseThrow();
  }

  private void requireAvailableMillName(long millNumber, String millName) {
    if (millRepository.isNameUsedByAnotherMillNumber(millNumber, millName)) {
      throw new ValidationConstraintViolationException("A record with this mill name already exists.");
    }
  }

  private static void requireEffectiveNotAfterExpiry(
      LocalDate effectiveDate, LocalDate expiryDate) {
    if (effectiveDate.isAfter(expiryDate)) {
      throw new ValidationConstraintViolationException(
          "Effective date cannot be after expiry date.");
    }
  }

  /**
   * Refuses an effective period that shares a day with another version of the same mill number, so
   * that at most one version is in effect on any date.
   *
   * Provisional rule, pending the business owner's confirmation: a version is in effect on every
   * day from its effective date to its expiry date, both included, comparing dates without a time
   * of day.
   */
  private static void refuseOverlap(
      LocalDate effectiveDate, LocalDate expiryDate, List<Mill> otherVersionsOfTheMillNumber) {
    for (Mill other : otherVersionsOfTheMillNumber) {
      boolean sharesADay =
          !effectiveDate.isAfter(other.expiryDate()) && !other.effectiveDate().isAfter(expiryDate);
      if (sharesADay) {
        throw new ValidationConstraintViolationException(
            "These dates overlap the version of mill "
                + other.millNumber()
                + " for client "
                + other.clientNumber()
                + " location "
                + other.clientLocnCode()
                + ", in effect from "
                + other.effectiveDate()
                + " to "
                + other.expiryDate()
                + ". Versions of one mill number cannot share a day: change these dates, or first"
                + " give that version an earlier expiry date.");
      }
    }
  }

  private void requireKnownClientLocation(String clientNumber, String clientLocnCode) {
    if (!clientLocationRepository.exists(clientNumber, clientLocnCode)) {
      throw new ValidationConstraintViolationException(
          "Invalid Client Location Code: "
              + clientLocnCode
              + " for Client Number "
              + clientNumber
              + " does not exist.");
    }
  }

  private static StaleRevisionException changedSinceRead(Mill current, String outcome) {
    return new StaleRevisionException(
        "Mill "
            + current.millNumber()
            + " was changed by "
            + current.updateUserid()
            + " after you opened it, "
            + outcome);
  }

  private static StaleRevisionException noLongerExists(long millId) {
    return new StaleRevisionException(
        "The mill you edited (ID "
            + millId
            + ") no longer exists; it was deleted after you opened it. Your change was not saved.");
  }

  /** An RFC 4180 field: quoted, with quotes doubled, so commas and quotes stay in their column. */
  private static String quoted(String value) {
    return value == null ? "\"\"" : "\"" + value.replace("\"", "\"\"") + "\"";
  }

  private static String formatDate(TemporalAccessor date) {
    return date == null ? "" : EXPORT_DATE.format(date);
  }
}
