package ca.bc.gov.nrs.isp.controller;

import static ca.bc.gov.nrs.isp.controller.OracleServices.require;

import ca.bc.gov.nrs.isp.dto.InboxFilters;
import ca.bc.gov.nrs.isp.dto.InboxSubmission;
import ca.bc.gov.nrs.isp.dto.ResultPage;
import ca.bc.gov.nrs.isp.dto.SearchFilters;
import ca.bc.gov.nrs.isp.dto.SearchSubmission;
import ca.bc.gov.nrs.isp.dto.StatusCode;
import ca.bc.gov.nrs.isp.service.SubmissionListService;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The staff Inbox and Search, read only, with the status choices each one filters by. Filters
 * bind from the query string by name, for example
 * {@code /isp-inbox?millIds=1&millIds=2&fromReportMonth=2024-01&sort=reportMonth,desc}.
 */
@RestController
public class SubmissionListController {

  private static final MediaType TEXT_CSV = MediaType.parseMediaType("text/csv");

  private final ObjectProvider<SubmissionListService> submissionListService;

  public SubmissionListController(ObjectProvider<SubmissionListService> submissionListService) {
    this.submissionListService = submissionListService;
  }

  @GetMapping("/isp-inbox")
  public ResultPage<InboxSubmission> getInbox(
      InboxFilters filters,
      @RequestParam(required = false) Integer page,
      @RequestParam(required = false) Integer size,
      @RequestParam(required = false) String sort) {
    return require(submissionListService).getInbox(filters, page, size, sort);
  }

  @GetMapping("/isp-inbox/export/csv")
  public ResponseEntity<byte[]> exportInboxAsCsv(
      InboxFilters filters, @RequestParam(required = false) String sort) {
    return attachment(
        require(submissionListService).exportInboxAsCsv(filters, sort), "isp-inbox.csv", TEXT_CSV);
  }

  @GetMapping("/isp-inbox/export/pdf")
  public ResponseEntity<byte[]> exportInboxAsPdf(
      InboxFilters filters, @RequestParam(required = false) String sort) {
    return attachment(
        require(submissionListService).exportInboxAsPdf(filters, sort),
        "isp-inbox.pdf",
        MediaType.APPLICATION_PDF);
  }

  @GetMapping("/isp-submission-status-codes")
  public List<StatusCode> getSubmissionStatusCodes() {
    return require(submissionListService).getSubmissionStatusCodes();
  }

  @GetMapping("/isp-search")
  public ResultPage<SearchSubmission> search(
      SearchFilters filters,
      @RequestParam(required = false) Integer page,
      @RequestParam(required = false) Integer size,
      @RequestParam(required = false) String sort) {
    return require(submissionListService).search(filters, page, size, sort);
  }

  @GetMapping("/isp-search/export/csv")
  public ResponseEntity<byte[]> exportSearchAsCsv(
      SearchFilters filters, @RequestParam(required = false) String sort) {
    return attachment(
        require(submissionListService).exportSearchAsCsv(filters, sort),
        "isp-search.csv",
        TEXT_CSV);
  }

  @GetMapping("/isp-search/export/pdf")
  public ResponseEntity<byte[]> exportSearchAsPdf(
      SearchFilters filters, @RequestParam(required = false) String sort) {
    return attachment(
        require(submissionListService).exportSearchAsPdf(filters, sort),
        "isp-search.pdf",
        MediaType.APPLICATION_PDF);
  }

  @GetMapping("/mill-report-status-codes")
  public List<StatusCode> getMillReportStatusCodes() {
    return require(submissionListService).getMillReportStatusCodes();
  }

  private static ResponseEntity<byte[]> attachment(
      byte[] body, String filename, MediaType mediaType) {
    return ResponseEntity.ok()
        .contentType(mediaType)
        .header(
            "Content-Disposition",
            ContentDisposition.attachment().filename(filename).build().toString())
        .body(body);
  }
}
