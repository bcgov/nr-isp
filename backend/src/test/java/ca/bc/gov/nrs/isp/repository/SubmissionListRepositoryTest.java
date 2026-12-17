package ca.bc.gov.nrs.isp.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.dto.InboxFilters;
import ca.bc.gov.nrs.isp.dto.InboxSubmission;
import ca.bc.gov.nrs.isp.dto.SearchFilters;
import ca.bc.gov.nrs.isp.dto.SearchSubmission;
import ca.bc.gov.nrs.isp.dto.StatusCode;
import ca.bc.gov.nrs.isp.dto.SubmissionSource;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository.SortOrder;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs against db/isp-submission-lists-data.sql; its comments describe each row. */
class SubmissionListRepositoryTest {

  private OracleModeDatabase database;
  private SubmissionListRepository repository;

  @BeforeEach
  void setUp() {
    database =
        new OracleModeDatabase(
            "db/isp-submission-lists-schema.sql", "db/isp-submission-lists-data.sql");
    repository = new SubmissionListRepository(database.jdbc);
  }

  @AfterEach
  void tearDown() {
    database.close();
  }

  private static InboxFilters inboxStatus(String submissionStatusCode) {
    return new InboxFilters(null, null, submissionStatusCode, null, null, null);
  }

  private static SearchFilters searchStatus(String millReportStatusCode) {
    return new SearchFilters(null, null, millReportStatusCode, null, null);
  }

  private static List<Long> inboxIds(List<InboxSubmission> rows) {
    return rows.stream().map(InboxSubmission::millReportSubmissionId).toList();
  }

  private static List<Long> searchIds(List<SearchSubmission> rows) {
    return rows.stream().map(SearchSubmission::millReportSubmissionId).toList();
  }

  @Test
  void inboxListsEachSubmissionOnceNewestMonthFirstWithItsFlags() {
    InboxFilters inbox = inboxStatus("INB");

    List<InboxSubmission> rows = repository.findInboxPage(inbox, null, 0, 100);

    // 5000 has three lumber lines, a chip line and six flags, and is still one row.
    assertThat(repository.countInbox(inbox)).isEqualTo(3);
    assertThat(inboxIds(rows)).containsExactly(5100L, 5000L, 5150L);
    assertThat(rows.get(1))
        .isEqualTo(
            new InboxSubmission(
                5000,
                1000L,
                777001L,
                SubmissionSource.ELECTRONIC,
                "INB",
                YearMonth.of(2024, 3),
                1001L,
                "Alpha Sawmill",
                "01",
                "Pat Example",
                "2505550100",
                List.of(
                    "Total volume does not match the lines",
                    "Grade 1 share above range",
                    "Grade 1 share above range",
                    "Negative volume",
                    "Chip price out of range")));
    assertThat(rows.get(0).flagMessages()).isEmpty();
  }

  @Test
  void inboxShowsDetachedRejectionsOnlyWhenFilteringOnRejected() {
    List<InboxSubmission> rejected = repository.findInboxPage(inboxStatus("REJ"), null, 0, 100);

    assertThat(repository.countInbox(inboxStatus("REJ"))).isEqualTo(2);
    assertThat(inboxIds(rejected)).containsExactlyInAnyOrder(5200L, 5250L);
    assertThat(rejected)
        .filteredOn(row -> row.millReportSubmissionId() == 5200)
        .singleElement()
        .isEqualTo(
            new InboxSubmission(
                5200,
                null,
                777004L,
                SubmissionSource.ELECTRONIC,
                "REJ",
                null,
                null,
                null,
                null,
                "Ash Example",
                "2505550103",
                List.of()));

    // Without the rejected status, or with a mill, zone or month filter, it has no report to match.
    assertThat(inboxIds(findInbox(new InboxFilters(null, null, null, 777004L, null, null))))
        .isEmpty();
    assertThat(inboxIds(findInbox(new InboxFilters(null, null, "REJ", 777004L, null, null))))
        .containsExactly(5200L);
    assertThat(inboxIds(findInbox(new InboxFilters(null, List.of("02"), "REJ", null, null, null))))
        .containsExactly(5250L);
    assertThat(
            inboxIds(
                findInbox(
                    new InboxFilters(null, null, "REJ", null, YearMonth.of(1990, 1), null))))
        .containsExactly(5250L);
  }

  @Test
  void inboxMatchesTheWholeEsfTrackingNumber() {
    assertThat(inboxIds(findInbox(new InboxFilters(null, null, null, 777001L, null, null))))
        .containsExactly(5000L);
    assertThat(findInbox(new InboxFilters(null, null, null, 7770L, null, null))).isEmpty();
    assertThat(repository.countInbox(new InboxFilters(null, null, null, 7770L, null, null)))
        .isZero();
  }

  @Test
  void inboxFiltersByMillZoneAndMonths() {
    assertThat(inboxIds(findInbox(new InboxFilters(List.of(50L), null, null, null, null, null))))
        .containsExactly(5050L, 5000L);
    assertThat(
            inboxIds(findInbox(new InboxFilters(null, List.of("01"), "INB", null, null, null))))
        .containsExactly(5000L, 5150L);
    assertThat(
            inboxIds(
                findInbox(
                    new InboxFilters(
                        null, null, null, null, YearMonth.of(2024, 3), YearMonth.of(2024, 4)))))
        .containsExactly(5050L, 5100L, 5000L);
    assertThat(
            inboxIds(
                findInbox(new InboxFilters(null, null, null, null, null, YearMonth.of(2023, 12)))))
        .containsExactly(5150L);
  }

  @Test
  void inboxSortsByAnyListedFieldAndPagesWithAStableTiebreaker() {
    InboxFilters inbox = inboxStatus("INB");

    // By mill number, not name: mill 900 (Zeta) comes first.
    assertThat(inboxIds(repository.findInboxPage(inbox, new SortOrder("millNumber", false), 0, 9)))
        .containsExactly(5150L, 5000L, 5100L);
    assertThat(
            inboxIds(repository.findInboxPage(inbox, new SortOrder("reportMonth", false), 0, 9)))
        .containsExactly(5150L, 5100L, 5000L);
    assertThat(
            inboxIds(repository.findInboxPage(inbox, new SortOrder("contactName", true), 0, 9)))
        .containsExactly(5000L, 5100L, 5150L);
    assertThat(inboxIds(repository.findInboxPage(inbox, null, 1, 2))).containsExactly(5150L);
    assertThatThrownBy(
            () -> repository.findInboxPage(inbox, new SortOrder("CONTACT_NAME; --", false), 0, 9))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage("This list cannot be sorted by CONTACT_NAME; --.");
  }

  @Test
  void anExportReadsEveryRowAndKeepsFlagsPastTheInListLimit() {
    database.jdbc.batchUpdate(
        "INSERT INTO THE.MILL_REPORT_SUBMISSION VALUES (:id, 1000, NULL, 'LOB', NULL, NULL)",
        IntStream.range(0, 1001).mapToObj(i -> Map.of("id", 10_000 + i)).toArray(Map[]::new));
    database.jdbc.batchUpdate(
        "INSERT INTO THE.MILL_REPORT_FLAG VALUES (:id, 3, NULL, NULL, :submissionId)",
        IntStream.range(0, 1001)
            .mapToObj(i -> Map.of("id", 10_000 + i, "submissionId", 10_000 + i))
            .toArray(Map[]::new));

    List<InboxSubmission> lobby = repository.findAllInbox(inboxStatus("LOB"), null);

    assertThat(lobby).hasSize(1001);
    assertThat(lobby)
        .allSatisfy(row -> assertThat(row.flagMessages()).containsExactly("Negative volume"));
  }

  @Test
  void searchListsAttachedReportsByReportStatusWithTheReportsLastEditor() {
    List<SearchSubmission> processing = repository.findSearchPage(searchStatus("PRO"), null, 0, 9);

    assertThat(repository.countSearch(searchStatus("PRO"))).isEqualTo(3);
    assertThat(searchIds(processing)).containsExactly(5250L, 5100L, 5000L);
    assertThat(processing.get(1))
        .isEqualTo(
            new SearchSubmission(
                5100,
                1100,
                777002L,
                SubmissionSource.ELECTRONIC,
                "PRO",
                YearMonth.of(2024, 3),
                1002,
                "Beta Mills",
                "02",
                "Lee Example",
                "2505550101",
                "BCEID\\MILLC"));
  }

  @Test
  void searchNeverShowsDetachedRejectionsAndLabelsStaffEntryManual() {
    SearchFilters everyMonth = new SearchFilters(null, null, null, YearMonth.of(1990, 1), null);

    assertThat(searchIds(repository.findAllSearch(everyMonth, null)))
        .containsExactly(5250L, 5050L, 5100L, 5000L, 5150L);
    assertThat(repository.findAllSearch(searchStatus("APP"), null))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.submissionId()).isNull();
              assertThat(row.submissionSource()).isEqualTo(SubmissionSource.MANUAL);
              assertThat(row.millReportUpdateUserid()).isEqualTo("IDIR\\APPROVERB");
            });
  }

  @Test
  void searchFiltersAndSorts() {
    assertThat(
            searchIds(
                repository.findAllSearch(
                    new SearchFilters(List.of(100L), null, null, null, null),
                    new SortOrder("reportMonth", false))))
        .containsExactly(5100L, 5250L);
    assertThat(
            searchIds(
                repository.findAllSearch(
                    new SearchFilters(null, List.of("01"), null, null, null),
                    new SortOrder("millReportUpdateUserid", true))))
        .containsExactly(5150L, 5000L, 5050L);
    assertThat(repository.countSearch(new SearchFilters(null, List.of("02"), "UAP", null, null)))
        .isZero();
    assertThat(repository.findSearchPage(searchStatus("DFT"), null, 0, 9)).isEmpty();
  }

  @Test
  void statusCodesIncludeEveryCodeOrderedByDescription() {
    assertThat(repository.findSubmissionStatusCodes())
        .containsExactly(
            new StatusCode("COM", "Complete"),
            new StatusCode("INB", "Inbox"),
            new StatusCode("LOB", "Lobby"),
            new StatusCode("REJ", "Rejected"));
    assertThat(repository.findMillReportStatusCodes())
        .extracting(StatusCode::code)
        .containsExactly("APP", "DFT", "PRO", "UAP");
  }

  private List<InboxSubmission> findInbox(InboxFilters filters) {
    return repository.findAllInbox(filters, null);
  }
}
