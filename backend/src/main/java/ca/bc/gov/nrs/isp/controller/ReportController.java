package ca.bc.gov.nrs.isp.controller;

import static ca.bc.gov.nrs.isp.controller.OracleServices.require;

import ca.bc.gov.nrs.isp.dto.MillTableAuditFilters;
import ca.bc.gov.nrs.isp.reporting.GeneratedReport;
import ca.bc.gov.nrs.isp.reporting.ReportFormat;
import ca.bc.gov.nrs.isp.security.IspUser;
import ca.bc.gov.nrs.isp.service.MillTableAuditReportService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The staff reports, each a download in the {@link ReportFormat} the request names. Filters bind
 * from the query string by name, for example {@code
 * /reports/r10-mill-table-audit?format=PDF&millIds=1&fromAuditMonth=2024-01&toAuditMonth=2024-03}.
 */
@RestController
@RequestMapping("/reports")
public class ReportController {

  private final ObjectProvider<MillTableAuditReportService> millTableAuditReportService;

  public ReportController(ObjectProvider<MillTableAuditReportService> millTableAuditReportService) {
    this.millTableAuditReportService = millTableAuditReportService;
  }

  @GetMapping("/r10-mill-table-audit")
  public ResponseEntity<byte[]> generateMillTableAuditReport(
      MillTableAuditFilters filters,
      @RequestParam ReportFormat format,
      JwtAuthenticationToken authentication) {
    return attachment(
        require(millTableAuditReportService)
            .generate(filters, format, IspUser.from(authentication).username()));
  }

  private static ResponseEntity<byte[]> attachment(GeneratedReport report) {
    return ResponseEntity.ok()
        .contentType(report.mediaType())
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(report.fileName()).build().toString())
        .body(report.content());
  }
}
