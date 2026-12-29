package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.dto.InboxFilters;
import ca.bc.gov.nrs.isp.dto.InboxSubmission;
import ca.bc.gov.nrs.isp.dto.ResultPage;
import ca.bc.gov.nrs.isp.dto.SearchFilters;
import ca.bc.gov.nrs.isp.dto.SearchSubmission;
import ca.bc.gov.nrs.isp.dto.SubmissionSource;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository.SortOrder;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SubmissionListServiceTest {

  private static final InboxFilters INBOX = new InboxFilters(null, null, "INB", null, null, null);
  private static final SearchFilters PROCESSING = new SearchFilters(null, null, "PRO", null, null);

  @Mock private SubmissionListRepository repository;

  private SubmissionListService service;

  @BeforeEach
  void setUp() {
    service = new SubmissionListService(repository);
  }

  private static InboxSubmission inboxRow(String contactName, List<String> flagMessages) {
    return new InboxSubmission(
        5000,
        1000L,
        777001L,
        SubmissionSource.ESF,
        "INB",
        1,
        YearMonth.of(2024, 3),
        1001L,
        "Alpha, Sawmill",
        "01",
        contactName,
        "2505550100",
        flagMessages);
  }

  @Test
  void anInboxPageCarriesItsTotalsAndAppliesTheSort() {
    when(repository.countInbox(INBOX)).thenReturn(201L);
    when(repository.findInboxPage(INBOX, new SortOrder("millNumber", true), 2, 100))
        .thenReturn(List.of(inboxRow("Pat Example", List.of())));

    ResultPage<InboxSubmission> page = service.getInbox(INBOX, 2, null, "millNumber,DESC");

    assertThat(page.content()).hasSize(1);
    assertThat(page.page()).isEqualTo(2);
    assertThat(page.size()).isEqualTo(100);
    assertThat(page.totalElements()).isEqualTo(201);
    assertThat(page.totalPages()).isEqualTo(3);
  }

  @Test
  void pagingIsNormalizedAndAnEmptyResultSkipsThePageQuery() {
    when(repository.countSearch(PROCESSING)).thenReturn(0L);

    ResultPage<SearchSubmission> page = service.search(PROCESSING, -4, 500, "reportMonth");

    assertThat(page).isEqualTo(new ResultPage<SearchSubmission>(List.of(), 0, 100, 0, 0));
    verify(repository, never()).findSearchPage(any(), any(), anyInt(), anyInt());
    assertThat(service.search(PROCESSING, null, 0, null).size()).isEqualTo(100);
  }

  @Test
  void eachListNeedsAtLeastOneFilter() {
    assertThatThrownBy(
            () ->
                service.getInbox(
                    new InboxFilters(List.of(), List.of(), " ", null, null, null), 0, 10, null))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage(
            "Choose at least one filter: mill, zone, status, tracking number, or a From or To"
                + " month.");
    assertThatThrownBy(
            () -> service.search(new SearchFilters(null, null, null, null, null), 0, 10, null))
        .hasMessage("Choose at least one filter: mill, zone, status, or a From or To month.");

    // A tracking number alone, or one month on its own, is enough.
    when(repository.countInbox(any())).thenReturn(0L);
    service.getInbox(new InboxFilters(null, null, null, 777001L, null, null), 0, 10, null);
    service.getInbox(
        new InboxFilters(null, null, null, null, null, YearMonth.of(2024, 1)), 0, 10, null);
  }

  @Test
  void millsAndZonesCannotBeCombinedAndMonthsMustMakeSense() {
    assertThatThrownBy(
            () ->
                service.search(
                    new SearchFilters(List.of(50L), List.of("01"), null, null, null), 0, 10, null))
        .hasMessage("Filter by mill or by zone, not both.");
    assertThatThrownBy(
            () ->
                service.getInbox(
                    new InboxFilters(null, null, null, null, YearMonth.of(1989, 12), null),
                    0,
                    10,
                    null))
        .hasMessage("Report months cannot be earlier than 1990.");
    assertThatThrownBy(
            () ->
                service.search(
                    new SearchFilters(
                        null, null, null, YearMonth.of(2024, 4), YearMonth.of(2024, 3)),
                    0,
                    10,
                    null))
        .hasMessage("The From month cannot be after the To month.");
    verifyNoInteractions(repository);
  }

  @Test
  void aMalformedSortIsRefused() {
    for (String sort : List.of("reportMonth,up", ",asc", "reportMonth,asc,extra")) {
      assertThatThrownBy(() -> service.getInbox(INBOX, 0, 10, sort))
          .isInstanceOf(ValidationConstraintViolationException.class)
          .hasMessage("Sort must be a field name, optionally followed by ,asc or ,desc.");
    }
    verifyNoInteractions(repository);
  }

  @Test
  void theInboxCsvHasEveryRowTheThreeNumbersAndTheFlags() {
    when(repository.findAllInbox(INBOX, null))
        .thenReturn(
            List.of(
                inboxRow("=HYPERLINK(\"x\")", List.of("Negative volume", "Grade 1")),
                new InboxSubmission(
                    5200,
                    null,
                    5000004L,
                    SubmissionSource.DIRECT_UPLOAD,
                    "REJ",
                    1,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of())));

    String csv = new String(service.exportInboxAsCsv(INBOX, null), StandardCharsets.UTF_8);

    assertThat(csv)
        .isEqualTo(
            "\"Submission Number\",\"Report Number\",\"Tracking Number\",\"Source\",\"Zone\","
                + "\"Mill Number\",\"Mill Name\",\"Status\",\"Report Month\",\"Contact Name\","
                + "\"Contact Phone\",\"Flag Messages\"\n"
                + "\"5000\",\"1000\",\"777001\",\"ESF\",\"01\",\"1001\",\"Alpha, Sawmill\","
                + "\"INB\",\"2024-03\",\"'=HYPERLINK(\"\"x\"\")\",\"2505550100\","
                + "\"Negative volume; Grade 1\"\n"
                + "\"5200\",\"\",\"5000004\",\"Direct upload\",\"\",\"\",\"\",\"REJ\",\"\",\"\",\"\","
                + "\"\"\n");
  }

  @Test
  void theSearchExportsAreCsvAndPdf() {
    SearchSubmission manual =
        new SearchSubmission(
            5050,
            1050,
            null,
            SubmissionSource.STAFF_ENTRY,
            "APP",
            YearMonth.of(2024, 4),
            1001,
            "Alpha Sawmill",
            "01",
            "Sam Example",
            null,
            "IDIR\\APPROVERB");
    when(repository.findAllSearch(PROCESSING, new SortOrder("millNumber", false)))
        .thenReturn(List.of(manual));

    String csv =
        new String(service.exportSearchAsCsv(PROCESSING, "millNumber"), StandardCharsets.UTF_8);
    byte[] pdf = service.exportSearchAsPdf(PROCESSING, "millNumber");

    assertThat(csv)
        .endsWith(
            "\"Modified By\"\n"
                + "\"5050\",\"1050\",\"\",\"Staff entry\",\"01\",\"1001\",\"Alpha Sawmill\",\"APP\","
                + "\"2024-04\",\"Sam Example\",\"\",\"IDIR\\APPROVERB\"\n");
    assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
  }

  @Test
  void thePdfPreservesMillAndContactNames() throws IOException {
    byte[] pdf =
        TableExport.pdf(
            "ISP Search",
            List.of("Mill Name", "Contact Name"),
            List.of(List.of("Sḵwx̱wú7mesh Timber", "Łukasz Nowak")));
    try (PdfReader reader = new PdfReader(pdf)) {
      assertThat(new PdfTextExtractor(reader).getTextFromPage(1))
          .contains("Sḵwx̱wú7mesh Timber", "Łukasz Nowak");
    }
  }

  @Test
  void unsupportedCharactersAreNeverSilentlyRemovedFromAName() {
    when(repository.findAllInbox(INBOX, null)).thenReturn(List.of(inboxRow("李林", List.of())));
    assertThatThrownBy(() -> service.exportInboxAsPdf(INBOX, null))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessageContaining("Export as CSV");
    assertThat(new String(service.exportInboxAsCsv(INBOX, null), StandardCharsets.UTF_8))
        .contains("李林");
  }

  @Test
  void exportsApplyTheSameFilterRules() {
    assertThatThrownBy(
            () ->
                service.exportInboxAsPdf(
                    new InboxFilters(null, null, null, null, null, null), null))
        .isInstanceOf(ValidationConstraintViolationException.class);
    assertThatThrownBy(
            () ->
                service.exportSearchAsCsv(
                    new SearchFilters(List.of(1L), List.of("01"), null, null, null), null))
        .isInstanceOf(ValidationConstraintViolationException.class);
    verifyNoInteractions(repository);
  }
}
