package ca.bc.gov.nrs.isp.repository;

import static java.time.temporal.ChronoUnit.MINUTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import ca.bc.gov.nrs.isp.dto.Mill;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class MillRepositoryTest {

  private static final LocalDate EFFECTIVE = LocalDate.of(2020, 1, 1);
  private static final LocalDate OPEN = LocalDate.of(9999, 12, 31);

  private OracleModeDatabase database;
  private MillRepository repository;

  @BeforeEach
  void setUp() {
    database = new OracleModeDatabase();
    database.jdbc.update(
        "INSERT INTO ISP_SELL_PRICE_ZONE_CODE VALUES "
            + "('01', 'Coast', DATE '2000-01-01', DATE '9999-12-31', CURRENT_TIMESTAMP)",
        Map.of());
    repository = new MillRepository(database.jdbc);
  }

  @AfterEach
  void tearDown() {
    database.close();
  }

  private static Mill mill(long millId, long millNumber, String millName, String username) {
    return new Mill(
        millId, millNumber, millName, null, "00012345", "01", EFFECTIVE, OPEN, "Note", 0, username,
        null, username, null);
  }

  private static Mill version(
      long millId, long millNumber, String clientNumber, LocalDate effective) {
    return new Mill(
        millId, millNumber, "Alpha Mill", null, clientNumber, "01", effective, OPEN, null, 0,
        "JSMITH", null, "JSMITH", null);
  }

  @Test
  void insertsANewMillAtRevisionOneWithEntryAndUpdateAudit() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));

    Mill saved = repository.findById(1).orElseThrow();

    assertThat(saved)
        .usingRecursiveComparison()
        .ignoringFields("entryTimestamp", "updateTimestamp")
        .isEqualTo(
            new Mill(
                1, 100, "Alpha Mill", null, "00012345", "01", EFFECTIVE, OPEN, "Note", 1, "JSMITH",
                null, "JSMITH", null));
    assertThat(saved.entryTimestamp()).isCloseTo(OffsetDateTime.now(), within(1, MINUTES));
    assertThat(saved.updateTimestamp()).isEqualTo(saved.entryTimestamp());
  }

  @Test
  void updatesEverythingButTheNumberAndEntryAuditAndIncrementsTheRevision() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));
    Mill changed =
        new Mill(
            1, 999, "Renamed Mill", "01", "00067890", "02", LocalDate.of(2021, 2, 3),
            LocalDate.of(2030, 4, 5), null, 0, "IGNORED", null, "BJONES", null);

    assertThat(repository.updateIfRevisionMatches(changed, 1)).isEqualTo(1);

    Mill saved = repository.findById(1).orElseThrow();
    assertThat(saved)
        .usingRecursiveComparison()
        .ignoringFields("entryTimestamp", "updateTimestamp")
        .isEqualTo(
            new Mill(
                1, 100, "Renamed Mill", "01", "00067890", "02", LocalDate.of(2021, 2, 3),
                LocalDate.of(2030, 4, 5), null, 2, "JSMITH", null, "BJONES", null));
  }

  @Test
  void leavesAMillAloneWhenTheUpdateExpectsAnOlderRevision() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));
    repository.updateIfRevisionMatches(mill(1, 100, "Second Name", "BJONES"), 1);

    assertThat(repository.updateIfRevisionMatches(mill(1, 100, "Stale Name", "CSTALE"), 1))
        .isZero();

    Mill saved = repository.findById(1).orElseThrow();
    assertThat(saved.millName()).isEqualTo("Second Name");
    assertThat(saved.revisionCount()).isEqualTo(2);
  }

  @Test
  void updatingAMissingMillChangesNothing() {
    assertThat(repository.updateIfRevisionMatches(mill(1, 100, "Alpha Mill", "JSMITH"), 1))
        .isZero();
  }

  @Test
  void listsMillsByName() {
    repository.insert(mill(1, 300, "Charlie Mill", "JSMITH"));
    repository.insert(mill(2, 100, "Alpha Mill", "JSMITH"));
    repository.insert(mill(3, 200, "Bravo Mill", "JSMITH"));

    assertThat(repository.findAll())
        .extracting(Mill::millName)
        .containsExactly("Alpha Mill", "Bravo Mill", "Charlie Mill");
  }

  @Test
  void findsNoMillForAnUnknownId() {
    assertThat(repository.findById(999)).isEmpty();
  }

  @Test
  void locksEveryVersionOfAMillNumberEarliestFirst() {
    repository.insert(version(1, 100, "00012345", LocalDate.of(2020, 1, 1)));
    repository.insert(version(2, 100, "00067890", LocalDate.of(2010, 1, 1)));
    repository.insert(version(3, 200, "00012345", LocalDate.of(2015, 1, 1)));

    assertThat(repository.lockVersionsOfMillNumber(100))
        .extracting(Mill::millId, Mill::clientNumber)
        .containsExactly(tuple(2L, "00067890"), tuple(1L, "00012345"));
    assertThat(repository.lockVersionsOfMillNumber(300)).isEmpty();
  }

  @Test
  void allocatesEachIdAtTheStartOfAFreshBlockOfFifty() {
    // MILL_SEQ starts at 100 in the test schema.
    assertThat(repository.nextMillId()).isEqualTo(5000);
    assertThat(repository.nextMillId()).isEqualTo(5050);
  }

  @Test
  void deletesByIdAndReportsWhetherAMillWasThere() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));

    assertThat(repository.deleteById(1)).isEqualTo(1);
    assertThat(repository.deleteById(1)).isZero();
    assertThat(repository.findAll()).isEmpty();
  }

  @Test
  void locksAMillByIdAndFindsNoneForAnUnknownId() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));

    assertThat(repository.lockById(1)).get().extracting(Mill::millName).isEqualTo("Alpha Mill");
    assertThat(repository.lockById(2)).isEmpty();
  }

  @Test
  void recordsADeletionAsASnapshotOfTheMillWithTheDeletingUser() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));
    repository.updateIfRevisionMatches(mill(1, 100, "Renamed Mill", "BJONES"), 1);
    Mill beforeDelete = repository.lockById(1).orElseThrow();

    repository.insertDeleteAudit(1, "CDELETE");

    List<Map<String, Object>> audit =
        database.jdbc.queryForList("SELECT * FROM THE.MILL_AUDIT", Map.of());
    assertThat(audit).hasSize(1);
    Map<String, Object> row = audit.get(0);
    assertThat(row)
        .containsEntry("MILL_AUDIT_ID", BigDecimal.ONE)
        .containsEntry("AUDIT_ACTION", "DELETE")
        .containsEntry("MILL_ID", BigDecimal.ONE)
        .containsEntry("MILL_NUMBER", BigDecimal.valueOf(100))
        .containsEntry("MILL_NAME", "Renamed Mill")
        .containsEntry("CLIENT_NUMBER", "00012345")
        .containsEntry("CLIENT_LOCN_CODE", "01")
        .containsEntry("COMMENTS", "Note")
        .containsEntry("REVISION_COUNT", BigDecimal.valueOf(2))
        .containsEntry("ENTRY_USERID", "JSMITH")
        .containsEntry("UPDATE_USERID", "CDELETE");
    assertThat(((Timestamp) row.get("EFFECTIVE_DATE")).toLocalDateTime().toLocalDate())
        .isEqualTo(EFFECTIVE);
    assertThat(((Timestamp) row.get("EXPIRY_DATE")).toLocalDateTime().toLocalDate())
        .isEqualTo(OPEN);
    assertThat(((Timestamp) row.get("UPDATE_TIMESTAMP")).toInstant())
        .isEqualTo(beforeDelete.updateTimestamp().toInstant());
    assertThat(((Timestamp) row.get("ENTRY_TIMESTAMP")).toInstant())
        .isCloseTo(Instant.now(), within(1, MINUTES));
  }

  @Test
  void refusesToDeleteAMillWithReports() {
    repository.insert(mill(1, 100, "Alpha Mill", "JSMITH"));
    database.jdbc.update("INSERT INTO THE.MILL_REPORT VALUES (1, 1, 'PRO', 2024, 1, 1)", Map.of());

    assertThatThrownBy(() -> repository.deleteById(1))
        .isInstanceOf(DataIntegrityViolationException.class);
  }
}
