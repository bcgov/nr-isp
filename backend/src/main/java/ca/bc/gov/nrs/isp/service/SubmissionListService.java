package ca.bc.gov.nrs.isp.service;

import static ca.bc.gov.nrs.isp.repository.SubmissionListRepository.INBOX_SORT_FIELDS;
import static ca.bc.gov.nrs.isp.repository.SubmissionListRepository.SEARCH_SORT_FIELDS;

import ca.bc.gov.nrs.isp.dto.InboxFilters;
import ca.bc.gov.nrs.isp.dto.InboxSubmission;
import ca.bc.gov.nrs.isp.dto.ResultPage;
import ca.bc.gov.nrs.isp.dto.SearchFilters;
import ca.bc.gov.nrs.isp.dto.SearchSubmission;
import ca.bc.gov.nrs.isp.dto.StatusCode;
import ca.bc.gov.nrs.isp.dto.SubmissionSource;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository;
import ca.bc.gov.nrs.isp.repository.SubmissionListRepository.SortOrder;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * The staff Inbox and Search: read-only lists of mill report submissions, their filters, paging,
 * sorting and exports. The Inbox lists submissions by submission status, with their flags; Search
 * lists reports by report status.
 */
@Service
@Profile("oracle")
@Transactional(readOnly = true)
public class SubmissionListService {

  /** The largest page, so the Inbox's waiting submissions usually fit on one. */
  static final int DEFAULT_PAGE_SIZE = 100;

  static final int MAX_PAGE_SIZE = 100;

  /** An earlier report year is a typing mistake. */
  static final int EARLIEST_REPORT_YEAR = 1990;

  private static final List<String> INBOX_EXPORT_HEADERS =
      List.of(
          "Submission Number",
          "Report Number",
          "Tracking Number",
          "Source",
          "Zone",
          "Mill Number",
          "Mill Name",
          "Status",
          "Report Month",
          "Contact Name",
          "Contact Phone",
          "Flag Messages");

  private static final List<String> SEARCH_EXPORT_HEADERS =
      List.of(
          "Submission Number",
          "Report Number",
          "Tracking Number",
          "Source",
          "Zone",
          "Mill Number",
          "Mill Name",
          "Status",
          "Report Month",
          "Contact Name",
          "Contact Phone",
          "Modified By");

  private final SubmissionListRepository submissionListRepository;

  public SubmissionListService(SubmissionListRepository submissionListRepository) {
    this.submissionListRepository = submissionListRepository;
  }

  /**
   * @param page zero-based; a negative page reads as the first
   * @param size rows a page; missing or below 1 reads as {@value #DEFAULT_PAGE_SIZE}, and more
   *     than {@value #MAX_PAGE_SIZE} is capped
   * @param sort {@code field} or {@code field,asc|desc}; null for newest report month first
   */
  public ResultPage<InboxSubmission> getInbox(
      InboxFilters filters, Integer page, Integer size, String sort) {
    requireValidInboxFilters(filters);
    SortOrder sortOrder = parseSort(sort, INBOX_SORT_FIELDS);
    int pageIndex = normalizePage(page);
    int pageSize = normalizeSize(size);
    long total = submissionListRepository.countInbox(filters);
    List<InboxSubmission> rows =
        total == 0
            ? List.of()
            : submissionListRepository.findInboxPage(filters, sortOrder, pageIndex, pageSize);
    return ResultPage.of(rows, pageIndex, pageSize, total);
  }

  public byte[] exportInboxAsCsv(InboxFilters filters, String sort) {
    return TableExport.csv(INBOX_EXPORT_HEADERS, inboxExportRows(filters, sort));
  }

  public byte[] exportInboxAsPdf(InboxFilters filters, String sort) {
    return TableExport.pdf("ISP Inbox", INBOX_EXPORT_HEADERS, inboxExportRows(filters, sort));
  }

  /** Paging and sorting as for {@link #getInbox}. */
  public ResultPage<SearchSubmission> search(
      SearchFilters filters, Integer page, Integer size, String sort) {
    requireValidSearchFilters(filters);
    SortOrder sortOrder = parseSort(sort, SEARCH_SORT_FIELDS);
    int pageIndex = normalizePage(page);
    int pageSize = normalizeSize(size);
    long total = submissionListRepository.countSearch(filters);
    List<SearchSubmission> rows =
        total == 0
            ? List.of()
            : submissionListRepository.findSearchPage(filters, sortOrder, pageIndex, pageSize);
    return ResultPage.of(rows, pageIndex, pageSize, total);
  }

  public byte[] exportSearchAsCsv(SearchFilters filters, String sort) {
    return TableExport.csv(SEARCH_EXPORT_HEADERS, searchExportRows(filters, sort));
  }

  public byte[] exportSearchAsPdf(SearchFilters filters, String sort) {
    return TableExport.pdf("ISP Search", SEARCH_EXPORT_HEADERS, searchExportRows(filters, sort));
  }

  public List<StatusCode> getSubmissionStatusCodes() {
    return submissionListRepository.findSubmissionStatusCodes();
  }

  public List<StatusCode> getMillReportStatusCodes() {
    return submissionListRepository.findMillReportStatusCodes();
  }

  private List<List<String>> inboxExportRows(InboxFilters filters, String sort) {
    requireValidInboxFilters(filters);
    return submissionListRepository.findAllInbox(filters, parseSort(sort, INBOX_SORT_FIELDS)).stream()
        .map(
            row ->
                Stream.of(
                        row.millReportSubmissionId(),
                        row.millReportId(),
                        row.submissionId(),
                        sourceLabel(row.submissionSource()),
                        row.ispSellPriceZoneCode(),
                        row.millNumber(),
                        row.millName(),
                        row.submissionStatusCode(),
                        row.reportMonth(),
                        row.contactName(),
                        row.contactPhoneNumber(),
                        String.join("; ", row.flagMessages()))
                    .map(SubmissionListService::text)
                    .toList())
        .toList();
  }

  private List<List<String>> searchExportRows(SearchFilters filters, String sort) {
    requireValidSearchFilters(filters);
    return submissionListRepository.findAllSearch(filters, parseSort(sort, SEARCH_SORT_FIELDS)).stream()
        .map(
            row ->
                Stream.of(
                        row.millReportSubmissionId(),
                        row.millReportId(),
                        row.submissionId(),
                        sourceLabel(row.submissionSource()),
                        row.ispSellPriceZoneCode(),
                        row.millNumber(),
                        row.millName(),
                        row.millReportStatusCode(),
                        row.reportMonth(),
                        row.contactName(),
                        row.contactPhoneNumber(),
                        row.millReportUpdateUserid())
                    .map(SubmissionListService::text)
                    .toList())
        .toList();
  }

  private static String sourceLabel(SubmissionSource source) {
    return switch (source) {
      case ESF -> "ESF";
      case DIRECT_UPLOAD -> "Direct upload";
      case STAFF_ENTRY -> "Staff entry";
    };
  }

  /** Report months export as {@code YYYY-MM}, which spreadsheets sort correctly. */
  private static String text(Object value) {
    return Objects.toString(value, null);
  }

  private static void requireValidInboxFilters(InboxFilters filters) {
    requireValidMillZoneAndMonths(
        filters.millIds(),
        filters.sellPriceZoneCodes(),
        filters.fromReportMonth(),
        filters.toReportMonth());
    if (CollectionUtils.isEmpty(filters.millIds())
        && CollectionUtils.isEmpty(filters.sellPriceZoneCodes())
        && !StringUtils.hasText(filters.submissionStatusCode())
        && filters.submissionId() == null
        && filters.fromReportMonth() == null
        && filters.toReportMonth() == null) {
      throw new ValidationConstraintViolationException(
          "Choose at least one filter: mill, zone, status, tracking number, or a From or To"
              + " month.");
    }
  }

  private static void requireValidSearchFilters(SearchFilters filters) {
    requireValidMillZoneAndMonths(
        filters.millIds(),
        filters.sellPriceZoneCodes(),
        filters.fromReportMonth(),
        filters.toReportMonth());
    if (CollectionUtils.isEmpty(filters.millIds())
        && CollectionUtils.isEmpty(filters.sellPriceZoneCodes())
        && !StringUtils.hasText(filters.millReportStatusCode())
        && filters.fromReportMonth() == null
        && filters.toReportMonth() == null) {
      throw new ValidationConstraintViolationException(
          "Choose at least one filter: mill, zone, status, or a From or To month.");
    }
  }

  private static void requireValidMillZoneAndMonths(
      List<Long> millIds,
      List<String> sellPriceZoneCodes,
      YearMonth fromReportMonth,
      YearMonth toReportMonth) {
    if (!CollectionUtils.isEmpty(millIds) && !CollectionUtils.isEmpty(sellPriceZoneCodes)) {
      throw new ValidationConstraintViolationException("Filter by mill or by zone, not both.");
    }
    if ((fromReportMonth != null && fromReportMonth.getYear() < EARLIEST_REPORT_YEAR)
        || (toReportMonth != null && toReportMonth.getYear() < EARLIEST_REPORT_YEAR)) {
      throw new ValidationConstraintViolationException(
          "Report months cannot be earlier than " + EARLIEST_REPORT_YEAR + ".");
    }
    if (fromReportMonth != null
        && toReportMonth != null
        && fromReportMonth.isAfter(toReportMonth)) {
      throw new ValidationConstraintViolationException(
          "The From month cannot be after the To month.");
    }
  }

  private static SortOrder parseSort(String sort, Set<String> allowedFields) {
    if (!StringUtils.hasText(sort)) {
      return null;
    }
    String[] parts = sort.split(",", -1);
    String field = parts[0].trim();
    String direction = parts.length > 1 ? parts[1].trim().toLowerCase() : "asc";
    if (parts.length > 2 || field.isEmpty() || !List.of("asc", "desc").contains(direction)) {
      throw new ValidationConstraintViolationException(
          "Sort must be a field name, optionally followed by ,asc or ,desc.");
    }
    SortOrder order = new SortOrder(field, direction.equals("desc"));
    order.requireAllowed(allowedFields);
    return order;
  }

  private static int normalizePage(Integer page) {
    return page == null || page < 0 ? 0 : page;
  }

  private static int normalizeSize(Integer size) {
    return size == null || size < 1 ? DEFAULT_PAGE_SIZE : Math.min(size, MAX_PAGE_SIZE);
  }
}
