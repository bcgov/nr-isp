package ca.bc.gov.nrs.isp.reporting;

import ca.bc.gov.nrs.isp.exception.ReportTimeLimitException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import net.sf.jasperreports.engine.JRDataSource;
import net.sf.jasperreports.engine.JRDataset;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JRField;
import net.sf.jasperreports.engine.JRParameter;
import net.sf.jasperreports.engine.JRRuntimeException;
import net.sf.jasperreports.engine.JRValueParameter;
import net.sf.jasperreports.engine.JasperReportsContext;
import net.sf.jasperreports.engine.query.JRJdbcQueryExecuter;

/**
 * Stops a report that is not finished with the database within its time limit, which is the network
 * timeout its connection arrives with. The driver applies that timeout to each wait and not to
 * their sum, so before every wait it is cut to the time left since the query started. JasperReports'
 * own time limit is not enough: its clock starts only once the first row has arrived.
 */
class TimeLimitedQueryExecuter extends JRJdbcQueryExecuter {

  private final Connection connection;
  private long startedAtNanos;
  private Duration timeLimit;

  TimeLimitedQueryExecuter(
      JasperReportsContext jasperReportsContext,
      JRDataset dataset,
      Map<String, ? extends JRValueParameter> parameters) {
    super(jasperReportsContext, dataset, parameters);
    connection = (Connection) getParameterValue(JRParameter.REPORT_CONNECTION);
  }

  @Override
  public JRDataSource createDatasource() throws JRException {
    startedAtNanos = System.nanoTime();
    try {
      timeLimit = Duration.ofMillis(connection.getNetworkTimeout());
    } catch (SQLException e) {
      throw new JRException(e);
    }
    JRDataSource rows = withinTimeLimit(super::createDatasource);
    return new JRDataSource() {
      @Override
      public boolean next() throws JRException {
        return withinTimeLimit(rows::next);
      }

      @Override
      public Object getFieldValue(JRField field) throws JRException {
        return rows.getFieldValue(field);
      }
    };
  }

  /** A failure counts as the time limit only if it ends a wait that had used up the time left. */
  private <T> T withinTimeLimit(DatabaseWait<T> databaseWait) throws JRException {
    Duration timeLeft = timeLeft();
    if (!timeLeft.isPositive()) {
      throw timeLimitReached(null);
    }
    setNetworkTimeout(timeLeft);
    try {
      return databaseWait.await();
    } catch (JRException | JRRuntimeException e) {
      if (!timeLeft().isPositive()) {
        throw timeLimitReached(e);
      }
      throw e;
    }
  }

  private void setNetworkTimeout(Duration timeLeft) throws JRException {
    try {
      // Rounded up, so a wait that times out never ends just before the limit.
      connection.setNetworkTimeout(Runnable::run, Math.toIntExact(timeLeft.toMillis() + 1));
    } catch (SQLException e) {
      throw new JRException(e);
    }
  }

  private Duration timeLeft() {
    return timeLimit.minusNanos(System.nanoTime() - startedAtNanos);
  }

  private static ReportTimeLimitException timeLimitReached(Exception cause) {
    return new ReportTimeLimitException(
        "The report took too long to generate. Choose a shorter period, or fewer mills or zones.",
        cause);
  }

  @FunctionalInterface
  private interface DatabaseWait<T> {
    T await() throws JRException;
  }
}
