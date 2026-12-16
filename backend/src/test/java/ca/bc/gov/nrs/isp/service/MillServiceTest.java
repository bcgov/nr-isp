package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.MillUpdate;
import ca.bc.gov.nrs.isp.dto.NewMill;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.ClientLocationRepository;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MillServiceTest {

  private static final LocalDate EFFECTIVE = LocalDate.of(2020, 1, 1);

  @Mock private MillRepository millRepository;
  @Mock private ClientLocationRepository clientLocationRepository;

  private MillService service;

  @BeforeEach
  void setUp() {
    service = new MillService(millRepository, clientLocationRepository);
  }

  private static NewMill newMill(String clientNumber, String clientLocnCode, LocalDate expiry) {
    return new NewMill(
        100L, "Test Mill", "01", clientNumber, clientLocnCode, EFFECTIVE, expiry, "Comment");
  }

  private static MillUpdate edit(
      String clientNumber, String clientLocnCode, LocalDate expiry, int revisionCount) {
    return new MillUpdate(
        "Edited Mill", "02", clientNumber, clientLocnCode, EFFECTIVE, expiry, "Edited",
        revisionCount);
  }

  private static Mill stored(long millId, int revision, String updateUserid) {
    return new Mill(
        millId, 100, "Existing Mill", "01", "00012345", "01", EFFECTIVE, LocalDate.of(2099, 12, 31),
        null, revision, "SYSTEM", OffsetDateTime.of(2020, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
        updateUserid, OffsetDateTime.of(2024, 3, 4, 10, 0, 0, 0, ZoneOffset.ofHours(-8)));
  }

  /** Another version of mill number 100, in effect from {@code effective} to {@code expiry}. */
  private static Mill otherVersion(long millId, LocalDate effective, LocalDate expiry) {
    return new Mill(
        millId, 100, "Other Owner Mill", "01", "00067890", "02", effective, expiry, null, 1,
        "SYSTEM", null, "SYSTEM", null);
  }

  @Test
  void createsANewMillNumberOpenEndedWithTheUserInBothAuditColumns() {
    Mill inserted = stored(5000, 1, "JSMITH");
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of());
    when(clientLocationRepository.exists("00012345", "01")).thenReturn(true);
    when(millRepository.nextMillId()).thenReturn(5000L);
    when(millRepository.findById(5000)).thenReturn(Optional.of(inserted));

    Mill created = service.createMill(newMill("00012345", "01", null), "JSMITH");

    assertThat(created).isEqualTo(inserted);
    ArgumentCaptor<Mill> row = ArgumentCaptor.forClass(Mill.class);
    verify(millRepository).insert(row.capture());
    assertThat(row.getValue().millId()).isEqualTo(5000);
    assertThat(row.getValue().millNumber()).isEqualTo(100);
    assertThat(row.getValue().expiryDate()).isEqualTo(MillService.OPEN_EXPIRY_DATE);
    assertThat(row.getValue().entryUserid()).isEqualTo("JSMITH");
    assertThat(row.getValue().updateUserid()).isEqualTo("JSMITH");
  }

  @Test
  void refusesToCreateAMillNumberThatAlreadyHasAVersion() {
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(stored(1, 1, "SYSTEM")));

    assertThatThrownBy(() -> service.createMill(newMill("00012345", "01", null), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageStartingWith("Mill number 100 already exists.");
    verify(millRepository, never()).insert(any());
  }

  @Test
  void refusesANewMillAtAnUnknownClientLocation() {
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of());
    when(clientLocationRepository.exists("00099999", "99")).thenReturn(false);

    assertThatThrownBy(() -> service.createMill(newMill("00099999", "99", null), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage("Invalid Client Location Code: 99 for Client Number 00099999 does not exist.");
    verify(millRepository, never()).insert(any());
  }

  @Test
  void refusesANewMillThatExpiresBeforeItTakesEffect() {
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of());

    assertThatThrownBy(
            () ->
                service.createMill(
                    newMill("00012345", "01", LocalDate.of(2019, 12, 31)), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage("Effective date cannot be after expiry date.");
    verify(millRepository, never()).insert(any());
  }

  @Test
  void addsAVersionOfAnExistingNumberWithItsOwnIdAndExpiry() {
    Mill existing = otherVersion(1, LocalDate.of(2010, 1, 1), LocalDate.of(2019, 12, 31));
    Mill inserted = stored(5050, 1, "JSMITH");
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(existing));
    when(clientLocationRepository.exists("00067890", "02")).thenReturn(true);
    when(millRepository.nextMillId()).thenReturn(5050L);
    when(millRepository.findById(5050)).thenReturn(Optional.of(inserted));

    Mill added =
        service.addMillVersion(newMill("00067890", "02", LocalDate.of(2030, 6, 30)), "JSMITH");

    assertThat(added).isEqualTo(inserted);
    ArgumentCaptor<Mill> row = ArgumentCaptor.forClass(Mill.class);
    verify(millRepository).insert(row.capture());
    assertThat(row.getValue().millId()).isEqualTo(5050);
    assertThat(row.getValue().clientNumber()).isEqualTo("00067890");
    assertThat(row.getValue().expiryDate()).isEqualTo(LocalDate.of(2030, 6, 30));
    verify(millRepository, never()).updateIfRevisionMatches(any(), anyInt());
  }

  @Test
  void refusesAVersionOfAMillNumberThatDoesNotExist() {
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of());

    assertThatThrownBy(() -> service.addMillVersion(newMill("00012345", "01", null), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageStartingWith("Mill number 100 does not exist");
    verify(millRepository, never()).insert(any());
  }

  @Test
  void updatesTheIdentifiedVersionAtTheRevisionTheUserRead() {
    Mill current = stored(1, 3, "SYSTEM");
    Mill updated = stored(1, 4, "BJONES");
    when(millRepository.findById(1)).thenReturn(Optional.of(current), Optional.of(updated));
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(
            List.of(
                otherVersion(2, LocalDate.of(2010, 1, 1), LocalDate.of(2019, 12, 31)), current));
    when(millRepository.updateIfRevisionMatches(any(), eq(3))).thenReturn(1);

    Mill saved =
        service.updateMill(1, edit("00012345", "01", LocalDate.of(2030, 6, 30), 3), "BJONES");

    assertThat(saved).isEqualTo(updated);
    verify(clientLocationRepository, never()).exists(anyString(), anyString());
    ArgumentCaptor<Mill> row = ArgumentCaptor.forClass(Mill.class);
    verify(millRepository).updateIfRevisionMatches(row.capture(), eq(3));
    assertThat(row.getValue().millId()).isEqualTo(1);
    assertThat(row.getValue().millNumber()).isEqualTo(100);
    assertThat(row.getValue().millName()).isEqualTo("Edited Mill");
    assertThat(row.getValue().ispSellPriceZoneCode()).isEqualTo("02");
    assertThat(row.getValue().expiryDate()).isEqualTo(LocalDate.of(2030, 6, 30));
    assertThat(row.getValue().updateUserid()).isEqualTo("BJONES");
  }

  @Test
  void refusesANewVersionThatSharesEvenItsFirstDayWithAnother() {
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(List.of(otherVersion(1, LocalDate.of(2010, 1, 1), LocalDate.of(2020, 1, 1))));
    when(clientLocationRepository.exists("00012345", "01")).thenReturn(true);

    assertThatThrownBy(() -> service.addMillVersion(newMill("00012345", "01", null), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage(
            "These dates overlap the version of mill 100 for client 00067890 location 02, in"
                + " effect from 2010-01-01 to 2020-01-01. Versions of one mill number cannot share"
                + " a day: change these dates, or first give that version an earlier expiry"
                + " date.");
    verify(millRepository, never()).nextMillId();
    verify(millRepository, never()).insert(any());
  }

  @Test
  void refusesANewOpenEndedVersionThatStartsBeforeAnotherEnds() {
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(List.of(otherVersion(1, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 6, 30))));
    when(clientLocationRepository.exists("00012345", "01")).thenReturn(true);

    assertThatThrownBy(() -> service.addMillVersion(newMill("00012345", "01", null), "JSMITH"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageStartingWith("These dates overlap");
    verify(millRepository, never()).insert(any());
  }

  @Test
  void addsVersionsThatEndTheDayBeforeOrStartTheDayAfterAnother() {
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(List.of(otherVersion(1, LocalDate.of(2021, 1, 1), LocalDate.of(2023, 12, 31))));
    when(clientLocationRepository.exists("00012345", "01")).thenReturn(true);
    when(millRepository.nextMillId()).thenReturn(5000L, 5050L);
    when(millRepository.findById(anyLong())).thenReturn(Optional.of(stored(5000, 1, "JSMITH")));

    service.addMillVersion(newMill("00012345", "01", LocalDate.of(2020, 12, 31)), "JSMITH");
    service.addMillVersion(
        new NewMill(
            100L, "Test Mill", "01", "00012345", "01", LocalDate.of(2024, 1, 1), null, "Comment"),
        "JSMITH");

    verify(millRepository, times(2)).insert(any());
  }

  @Test
  void refusesAnEditWhoseNewDatesShareADayWithAnotherVersion() {
    Mill current = stored(1, 1, "SYSTEM");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(
            List.of(
                current, otherVersion(2, LocalDate.of(2025, 1, 1), LocalDate.of(9999, 12, 31))));

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "01", LocalDate.of(2025, 1, 1), 1), "BJONES"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageStartingWith("These dates overlap the version of mill 100 for client 00067890");
    verify(millRepository, never()).updateIfRevisionMatches(any(), anyInt());
  }

  @Test
  void savesAnEditThatKeepsTheDatesWhereVersionsAlreadyOverlap() {
    Mill current = stored(1, 1, "SYSTEM");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100))
        .thenReturn(
            List.of(
                current, otherVersion(2, LocalDate.of(2025, 1, 1), LocalDate.of(9999, 12, 31))));
    when(millRepository.updateIfRevisionMatches(any(), eq(1))).thenReturn(1);

    service.updateMill(1, edit("00012345", "01", current.expiryDate(), 1), "BJONES");

    verify(millRepository).updateIfRevisionMatches(any(), eq(1));
  }

  @Test
  void refusesAnEditOfARevisionThatHasSinceChanged() {
    Mill current = stored(1, 4, "BJONES");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(current));

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "01", LocalDate.of(2030, 6, 30), 3), "CSTALE"))
        .isInstanceOf(StaleRevisionException.class)
        .hasMessage(
            "Mill 100 was changed by BJONES after you opened it, so your change was not saved."
                + " Review the current values and make your change again.");
    verify(millRepository, never()).updateIfRevisionMatches(any(), anyInt());
  }

  @Test
  void refusesAnEditWhenTheUpdateFindsTheRevisionGone() {
    Mill current = stored(1, 3, "SYSTEM");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(current));
    when(millRepository.updateIfRevisionMatches(any(), eq(3))).thenReturn(0);

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "01", LocalDate.of(2030, 6, 30), 3), "BJONES"))
        .isInstanceOf(StaleRevisionException.class);
  }

  @Test
  void refusesAnEditOfAMillDeletedSinceItWasRead() {
    when(millRepository.findById(1)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "01", LocalDate.of(2030, 6, 30), 3), "BJONES"))
        .isInstanceOf(StaleRevisionException.class)
        .hasMessageContaining("no longer exists");
  }

  @Test
  void checksAChangedClientLocationOnUpdate() {
    Mill current = stored(1, 1, "SYSTEM");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(current));
    when(clientLocationRepository.exists("00012345", "99")).thenReturn(false);

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "99", LocalDate.of(2030, 6, 30), 1), "BJONES"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageContaining("Invalid Client Location Code");
    verify(millRepository, never()).updateIfRevisionMatches(any(), anyInt());
  }

  @Test
  void refusesAnUpdateThatExpiresBeforeItTakesEffect() {
    Mill current = stored(1, 1, "SYSTEM");
    when(millRepository.findById(1)).thenReturn(Optional.of(current));
    when(millRepository.lockVersionsOfMillNumber(100)).thenReturn(List.of(current));

    assertThatThrownBy(
            () ->
                service.updateMill(
                    1, edit("00012345", "01", LocalDate.of(2019, 12, 31), 1), "BJONES"))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage("Effective date cannot be after expiry date.");
    verify(millRepository, never()).updateIfRevisionMatches(any(), anyInt());
  }

  @Test
  void recordsTheDeletionInTheAuditTableBeforeDeletingTheLockedMill() {
    when(millRepository.lockById(1)).thenReturn(Optional.of(stored(1, 3, "BJONES")));
    when(millRepository.deleteById(1)).thenReturn(1);

    assertThat(service.deleteMill(1, 3, "JSMITH")).isTrue();

    InOrder order = inOrder(millRepository);
    order.verify(millRepository).lockById(1);
    order.verify(millRepository).insertDeleteAudit(1, "JSMITH");
    order.verify(millRepository).deleteById(1);
  }

  @Test
  void refusesToDeleteAMillChangedSinceItWasRead() {
    when(millRepository.lockById(1)).thenReturn(Optional.of(stored(1, 3, "BJONES")));

    assertThatThrownBy(() -> service.deleteMill(1, 2, "JSMITH"))
        .isInstanceOf(StaleRevisionException.class)
        .hasMessage(
            "Mill 100 was changed by BJONES after you opened it, so it was not deleted. Review the"
                + " current values before deleting it.");

    verify(millRepository, never()).insertDeleteAudit(anyLong(), anyString());
    verify(millRepository, never()).deleteById(anyLong());
  }

  @Test
  void deletesAndAuditsNothingForAnUnknownMill() {
    when(millRepository.lockById(999)).thenReturn(Optional.empty());

    assertThat(service.deleteMill(999, 1, "JSMITH")).isFalse();

    verify(millRepository, never()).insertDeleteAudit(anyLong(), anyString());
    verify(millRepository, never()).deleteById(anyLong());
  }

  @Test
  void exportsCsvWithEveryTextFieldQuoted() {
    Mill quoted =
        new Mill(
            1, 100, "Mill \"A\", Ltd", null, "00012345", "01", EFFECTIVE,
            LocalDate.of(9999, 12, 31), "Moved, 2024", 3, "SYSTEM", null, "JSMITH",
            OffsetDateTime.of(2024, 3, 4, 23, 30, 0, 0, ZoneOffset.ofHours(-8)));
    when(millRepository.findAll()).thenReturn(List.of(quoted));

    String csv = new String(service.exportMillsAsCsv(), StandardCharsets.UTF_8);

    assertThat(csv)
        .isEqualTo(
            "Mill Number,Mill Name,Zone,Client Number,Client Location,Comments,Effective Date,"
                + "Expiry Date,Update Date,Update ID\n"
                + "100,\"Mill \"\"A\"\", Ltd\",\"\",\"00012345\",\"01\",\"Moved, 2024\","
                + "2020-01-01,9999-12-31,2024-03-04,\"JSMITH\"\n");
  }

  @Test
  void exportsAPdf() {
    when(millRepository.findAll()).thenReturn(List.of(stored(1, 1, "JSMITH")));

    byte[] pdf = service.exportMillsAsPdf();

    assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
  }
}
