package ca.bc.gov.nrs.isp.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.exception.ReportTimeLimitException;
import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.Types;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import net.sf.jasperreports.engine.JasperReport;
import org.h2.tools.SimpleResultSet;
import org.h2.tools.SimpleRowSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

  /** A cursor that makes each row with {@code readRow}. */
  private static SimpleResultSet cursor(Callable<Object[]> readRow) {
    SimpleResultSet rows = new SimpleResultSet(rowSource(readRow));
    rows.addColumn("NAME", Types.VARCHAR, 100, 0);
    return rows;
  }

  private static SimpleRowSource rowSource(Callable<Object[]> readRow) {
    return new SimpleRowSource() {
      @Override
      public Object[] readRow() throws SQLException {
        try {
          return readRow.call();
        } catch (SQLException e) {
          throw e;
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      }

      @Override
      public void close() {}

      @Override
      public void reset() {}
    };
  }

  /** What the driver does when the database does not answer: gives up at the network timeout. */
  private Object[] waitForAnAnswerThatDoesNotCome() throws SQLException {
    sleep(Duration.ofMillis(procedure.connection.getNetworkTimeout()));
    throw new SQLRecoverableException("Socket read timed out");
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
    procedure.returns(
        cursor(
            () -> {
              sleep(Duration.ofMillis(10));
              return new Object[] {"another row"};
            }));

    assertThatThrownBy(this::renderCsv)
        .isInstanceOf(ReportTimeLimitException.class)
        .hasMessageStartingWith("The report took too long to generate.");
    verify(procedure.connection).close();
  }

  @Test
  void aProcedureThatDoesNotAnswerIsStopped() throws SQLException {
    when(procedure.statement.execute()).thenAnswer(call -> waitForAnAnswerThatDoesNotCome());

    assertThatThrownBy(this::renderCsv).isInstanceOf(ReportTimeLimitException.class);
    verify(procedure.connection).close();
  }

  /** The limit covers the procedure and its rows together, so a wait gets only what is left. */
  @ParameterizedTest
  @ValueSource(ints = {0, 1, 5})
  void aRowThatDoesNotArriveIsWaitedForOnlyUntilTheTimeLimit(int rowsThatArrive)
      throws SQLException {
    Duration timeLimit = Duration.ofSeconds(1);
    renderer = procedure.renderer(timeLimit);
    when(procedure.statement.execute())
        .thenAnswer(
            call -> {
              sleep(Duration.ofMillis(600));
              return true;
            });
    AtomicInteger rowsRead = new AtomicInteger();
    AtomicInteger lastWait = new AtomicInteger();
    procedure.returns(
        cursor(
            () -> {
              if (rowsRead.getAndIncrement() < rowsThatArrive) {
                return new Object[] {"a row"};
              }
              lastWait.set(procedure.connection.getNetworkTimeout());
              return waitForAnAnswerThatDoesNotCome();
            }));

    assertThatThrownBy(this::renderCsv).isInstanceOf(ReportTimeLimitException.class);
    assertThat(lastWait.get()).isBetween(1, 401);
  }

  @Test
  void anyOtherDatabaseFailureIsNotBlamedOnTheTimeLimit() throws SQLException {
    when(procedure.statement.execute()).thenThrow(new SQLException("ORA-06550"));

    assertThatThrownBy(this::renderCsv)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Cannot generate report one-column");
  }

  @Test
  void aLateFailureThatIsNotAWaitForTheDatabaseIsNotBlamedOnTheTimeLimit() throws SQLException {
    SimpleResultSet rowThatCannotBeRead =
        new SimpleResultSet(rowSource(() -> new Object[] {"a row"})) {
          @Override
          public String getString(int columnIndex) throws SQLException {
            sleep(TIME_LIMIT);
            throw new SQLException("Cannot convert the value");
          }
        };
    rowThatCannotBeRead.addColumn("NAME", Types.VARCHAR, 100, 0);
    procedure.returns(rowThatCannotBeRead);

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
