package ca.bc.gov.nrs.isp.reporting;

import ca.bc.gov.nrs.isp.exception.NoReportRowsException;
import ca.bc.gov.nrs.isp.exception.ReportTimeLimitException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import com.lowagie.text.pdf.BaseFont;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JRPrintElement;
import net.sf.jasperreports.engine.JRPrintFrame;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JRRuntimeException;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.SimpleJasperReportsContext;
import net.sf.jasperreports.engine.export.JRCsvExporter;
import net.sf.jasperreports.engine.export.ooxml.JRXlsxExporter;
import net.sf.jasperreports.export.SimpleExporterInput;
import net.sf.jasperreports.export.SimpleOutputStreamExporterOutput;
import net.sf.jasperreports.export.SimpleWriterExporterOutput;
import net.sf.jasperreports.export.SimpleXlsxReportConfiguration;
import net.sf.jasperreports.governors.TimeoutGovernor;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * Turns a JasperReports definition into a PDF, CSV or Excel file. The definition holds the layout
 * and the call to the report's Oracle procedure; its parameters are bound to that call.
 */
@Component
@Profile("oracle")
public class JasperReportRenderer {

  private final DataSource dataSource;
  private final Duration timeLimit;
  private final SimpleJasperReportsContext jasperReportsContext = new SimpleJasperReportsContext();

  public JasperReportRenderer(DataSource dataSource, ReportProperties reportProperties) {
    this.dataSource = dataSource;
    this.timeLimit = reportProperties.timeLimit();
    jasperReportsContext.setProperty(
        TimeoutGovernor.PROPERTY_TIMEOUT, String.valueOf(timeLimit.toMillis()));
  }

  /**
   * Compiles a definition from the classpath. Compile each one once, when the application starts,
   * so a definition that does not compile stops the deployment and not a user's request.
   */
  public JasperReport compile(String definitionPath) {
    try (InputStream definition = new ClassPathResource(definitionPath).getInputStream()) {
      return JasperCompileManager.getInstance(jasperReportsContext).compile(definition);
    } catch (IOException | JRException e) {
      throw new IllegalStateException("Cannot compile report definition " + definitionPath, e);
    }
  }

  /**
   * Generates the report on a connection of its own. Do not call it inside a transaction: the
   * request would hold two pooled connections, and enough such requests at once would wait on each
   * other for the second.
   *
   * @throws NoReportRowsException if no rows match the parameters
   * @throws ReportTimeLimitException if the rows are not read within the time limit
   * @throws ValidationConstraintViolationException if a PDF cannot show all of the text
   */
  public byte[] render(JasperReport report, Map<String, Object> parameters, ReportFormat format) {
    JasperPrint filledReport = fill(report, parameters, format);
    if (filledReport.getPages().isEmpty()) {
      throw new NoReportRowsException("Nothing matches these filters, so there is no report.");
    }
    try {
      return switch (format) {
        case PDF -> exportToPdf(filledReport);
        case CSV -> exportToCsv(filledReport);
        case XLSX -> exportToXlsx(filledReport);
      };
    } catch (JRException e) {
      throw new IllegalStateException(
          "Cannot export report " + report.getName() + " as " + format, e);
    }
  }

  private JasperPrint fill(
      JasperReport report, Map<String, Object> parameters, ReportFormat format) {
    Map<String, Object> fillParameters = new HashMap<>(parameters);
    fillParameters.put(JRParameter.IS_IGNORE_PAGINATION, !format.paged());
    try (Connection connection = dataSource.getConnection()) {
      return fillWithinTimeLimit(report, fillParameters, connection);
    } catch (SQLException e) {
      throw new IllegalStateException("No database connection for report " + report.getName(), e);
    }
  }

  /**
   * Two limits together bound a report. The connection stops waiting for an answer that does not
   * come, which covers both the procedure and the reads from its cursor, where Oracle does most of
   * the work. JasperReports stops a report whose rows do arrive but take too long altogether.
   */
  private JasperPrint fillWithinTimeLimit(
      JasperReport report, Map<String, Object> fillParameters, Connection connection)
      throws SQLException {
    connection.setNetworkTimeout(Runnable::run, Math.toIntExact(timeLimit.toMillis()));
    long startedAt = System.nanoTime();
    try {
      return JasperFillManager.getInstance(jasperReportsContext)
          .fill(report, fillParameters, connection);
    } catch (JRException | JRRuntimeException e) {
      if (System.nanoTime() - startedAt >= timeLimit.toNanos()) {
        throw new ReportTimeLimitException(
            "The report took too long to generate. Choose a shorter period, or fewer mills or zones.",
            e);
      }
      throw new IllegalStateException("Cannot generate report " + report.getName(), e);
    }
  }

  private byte[] exportToPdf(JasperPrint filledReport) throws JRException {
    BaseFont font = PdfFont.load();
    filledReport.getPages().forEach(page -> requirePrintable(font, page.getElements()));
    return JasperExportManager.getInstance(jasperReportsContext).exportToPdf(filledReport);
  }

  private static void requirePrintable(BaseFont font, List<JRPrintElement> elements) {
    for (JRPrintElement element : elements) {
      if (element instanceof JRPrintText text) {
        PdfFont.requirePrintable(font, text.getFullText());
      } else if (element instanceof JRPrintFrame frame) {
        requirePrintable(font, frame.getElements());
      }
    }
  }

  private byte[] exportToCsv(JasperPrint filledReport) throws JRException {
    ByteArrayOutputStream csv = new ByteArrayOutputStream();
    JRCsvExporter exporter = new FormulaSafeCsvExporter(jasperReportsContext);
    exporter.setExporterInput(new SimpleExporterInput(filledReport));
    exporter.setExporterOutput(new SimpleWriterExporterOutput(csv));
    exporter.exportReport();
    return csv.toByteArray();
  }

  private byte[] exportToXlsx(JasperPrint filledReport) throws JRException {
    SimpleXlsxReportConfiguration configuration = new SimpleXlsxReportConfiguration();
    // Numbers and dates stay numbers and dates, and text stays text even if it starts with "=".
    configuration.setDetectCellType(true);
    configuration.setRemoveEmptySpaceBetweenRows(true);
    configuration.setWhitePageBackground(false);
    ByteArrayOutputStream workbook = new ByteArrayOutputStream();
    JRXlsxExporter exporter = new JRXlsxExporter(jasperReportsContext);
    exporter.setConfiguration(configuration);
    exporter.setExporterInput(new SimpleExporterInput(filledReport));
    exporter.setExporterOutput(new SimpleOutputStreamExporterOutput(workbook));
    exporter.exportReport();
    return workbook.toByteArray();
  }

  /**
   * Applies the same formula rule as the table exports. JasperReports' own option covers fewer
   * leading characters.
   */
  private static final class FormulaSafeCsvExporter extends JRCsvExporter {

    private FormulaSafeCsvExporter(SimpleJasperReportsContext jasperReportsContext) {
      super(jasperReportsContext);
    }

    @Override
    protected String prepareText(String source) {
      return super.prepareText(source == null ? null : SpreadsheetFormulas.asText(source));
    }
  }
}
