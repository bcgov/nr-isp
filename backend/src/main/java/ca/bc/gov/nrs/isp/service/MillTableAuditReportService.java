package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.MillTableAuditFilters;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.reporting.GeneratedReport;
import ca.bc.gov.nrs.isp.reporting.JasperReportRenderer;
import ca.bc.gov.nrs.isp.reporting.ReportFormat;
import ca.bc.gov.nrs.isp.service.ReportMillOrZoneSelection.MillsOrZones;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.sf.jasperreports.engine.JasperReport;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * The Mill Table Audit report (R10): each new mill and each change of a mill's name in a range of
 * months, with who made it. Its rows come from the procedure {@code THE.ISP_SP_RPT_10}.
 */
@Service
@Profile("oracle")
public class MillTableAuditReportService {

  private static final DateTimeFormatter PROCEDURE_MONTH = DateTimeFormatter.ofPattern("MM");
  private static final DateTimeFormatter PROCEDURE_YEAR = DateTimeFormatter.ofPattern("yyyy");
  private static final DateTimeFormatter HEADING_MONTH =
      DateTimeFormatter.ofPattern("MMMM, yyyy", Locale.ENGLISH);
  private static final DateTimeFormatter RUN_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
  private static final DateTimeFormatter RUN_TIME =
      DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);
  private static final DateTimeFormatter FILE_TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

  private final ReportMillOrZoneSelection millOrZoneSelection;
  private final JasperReportRenderer jasperReportRenderer;
  private final JasperReport definition;

  public MillTableAuditReportService(
      ReportMillOrZoneSelection millOrZoneSelection, JasperReportRenderer jasperReportRenderer) {
    this.millOrZoneSelection = millOrZoneSelection;
    this.jasperReportRenderer = jasperReportRenderer;
    this.definition = jasperReportRenderer.compile("reports/R10.jrxml");
  }

  /** @param username the signed-in user, printed in the report heading */
  public GeneratedReport generate(
      MillTableAuditFilters filters, ReportFormat format, String username) {
    LocalDateTime runAt = LocalDateTime.now();
    requireValidMonths(filters.fromAuditMonth(), filters.toAuditMonth(), runAt.getYear());
    MillsOrZones millsOrZones =
        millOrZoneSelection.of(filters.millIds(), filters.sellPriceZoneCodes());
    boolean byMill = millsOrZones.millIds() != null;

    Map<String, Object> parameters = new HashMap<>();
    parameters.put("AUDIT_MONTH_FROM", filters.fromAuditMonth().format(PROCEDURE_MONTH));
    parameters.put("AUDIT_MONTH_TO", filters.toAuditMonth().format(PROCEDURE_MONTH));
    parameters.put("AUDIT_YEAR_FROM", filters.fromAuditMonth().format(PROCEDURE_YEAR));
    parameters.put("AUDIT_YEAR_TO", filters.toAuditMonth().format(PROCEDURE_YEAR));
    parameters.put("MILL_IDS", millsOrZones.millIds());
    parameters.put("SELL_PRICE_ZONE_CODES", millsOrZones.sellPriceZoneCodes());
    parameters.put(
        "REPORT_TITLE",
        byMill ? "R10 - Mill Table Audit Report" : "R10 - Zone Table Audit Report");
    parameters.put("SELECTION_LABEL", byMill ? "Mill:" : "Zone:");
    parameters.put("SELECTION_NAMES", millsOrZones.names());
    parameters.put("AUDIT_DATE_FROM", filters.fromAuditMonth().format(HEADING_MONTH));
    parameters.put("AUDIT_DATE_TO", filters.toAuditMonth().format(HEADING_MONTH));
    parameters.put("RUN_DATE", runAt.format(RUN_DATE));
    parameters.put("RUN_TIME", runAt.format(RUN_TIME));
    parameters.put("USERNAME", username);

    return new GeneratedReport(
        "R10_" + runAt.format(FILE_TIMESTAMP) + "." + format.fileExtension(),
        format.mediaType(),
        jasperReportRenderer.render(definition, parameters, format));
  }

  private static void requireValidMonths(
      YearMonth fromAuditMonth, YearMonth toAuditMonth, int currentYear) {
    if (fromAuditMonth == null || toAuditMonth == null) {
      throw new ValidationConstraintViolationException("Choose a From month and a To month.");
    }
    if (fromAuditMonth.isAfter(toAuditMonth)) {
      throw new ValidationConstraintViolationException(
          "The From month cannot be after the To month.");
    }
    if (fromAuditMonth.getYear() < SubmissionListService.EARLIEST_REPORT_YEAR) {
      throw new ValidationConstraintViolationException(
          "Audit months cannot be earlier than "
              + SubmissionListService.EARLIEST_REPORT_YEAR
              + ".");
    }
    if (toAuditMonth.getYear() > currentYear) {
      throw new ValidationConstraintViolationException(
          "Audit months cannot be later than " + currentYear + ".");
    }
  }
}
