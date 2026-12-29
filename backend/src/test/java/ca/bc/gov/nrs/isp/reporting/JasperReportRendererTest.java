package ca.bc.gov.nrs.isp.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.exception.ReportTimeLimitException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.Types;
import java.time.Duration;
import java.util.Map;
import net.sf.jasperreports.engine.JasperReport;
import org.h2.tools.SimpleResultSet;
import org.h2.tools.SimpleRowSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The time limit and failures, with the smallest definition that calls a procedure. */
class JasperReportRendererTest {

  private static final Duration TIME_LIMIT = Duration.ofMillis(300);

  private ReportProcedureStub procedure;
  private JasperReportRenderer renderer;
  private JasperReport report;

  @BeforeEach
  void setUp() throws SQLException {
    procedure = new ReportProcedureStub();
    renderer = procedure.renderer(TIME_LIMIT);
    report = renderer.compile("reports/one-column.jrxml");
  }

  private byte[] renderCsv() {
    return renderer.render(report, Map.of(), ReportFormat.CSV);
  }

  /** Rows that keep coming, {@code delay} apart. */
  private static ResultSet endlessRows(Duration delay) {
    SimpleResultSet rows =
        new SimpleResultSet(
            new SimpleRowSource() {
              @Override
              public Object[] readRow() {
                sleep(delay);
                return new Object[] {"another row"};
              }

              @Override
              public void close() {}

              @Override
              public void reset() {}
            });
    rows.addColumn("NAME", Types.VARCHAR, 100, 0);
    return rows;
  }

  private static void sleep(Duration duration) {
    try {
      Thread.sleep(duration);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  @Test
  void aReportWhoseRowsTakeTooLongIsStopped() throws SQLException {
    procedure.returns(endlessRows(Duration.ofMillis(10)));

    assertThatThrownBy(this::renderCsv)
        .isInstanceOf(ReportTimeLimitException.class)
        .hasMessageStartingWith("The report took too long to generate.");
    verify(procedure.connection).close();
  }

  @Test
  void theConnectionStopsWaitingForTheDatabaseAtTheTimeLimit() throws SQLException {
    when(procedure.statement.execute())
        .thenAnswer(
            call -> {
              sleep(TIME_LIMIT);
              throw new SQLRecoverableException("Socket read timed out");
            });

    assertThatThrownBy(this::renderCsv).isInstanceOf(ReportTimeLimitException.class);
    verify(procedure.connection).setNetworkTimeout(any(), eq((int) TIME_LIMIT.toMillis()));
    verify(procedure.connection).close();
  }

  @Test
  void anyOtherDatabaseFailureIsNotBlamedOnTheTimeLimit() throws SQLException {
    when(procedure.statement.execute()).thenThrow(new SQLException("ORA-06550"));

    assertThatThrownBy(this::renderCsv)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Cannot generate report one-column");
  }

  @Test
  void aDefinitionThatIsMissingFailsWhenItIsCompiled() {
    assertThatThrownBy(() -> renderer.compile("reports/missing.jrxml"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("reports/missing.jrxml");
  }

  @Test
  void aSpreadsheetFormulaBecomesText() {
    assertThat(SpreadsheetFormulas.asText("=1+1")).isEqualTo("'=1+1");
    assertThat(SpreadsheetFormulas.asText("\t=1+1")).isEqualTo("'\t=1+1");
    assertThat(SpreadsheetFormulas.asText("Mill = 1")).isEqualTo("Mill = 1");
    assertThat(SpreadsheetFormulas.asText("")).isEmpty();
  }
}
