package ca.bc.gov.nrs.isp.reporting;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;

/**
 * Stands in for an Oracle procedure that returns a REF CURSOR, which H2 cannot do. The rows are the
 * test's own, so a test proves what is sent to the procedure and what is made of its rows, and
 * nothing about the procedure's SQL.
 */
public final class ReportProcedureStub {

  public final DataSource dataSource = mock(DataSource.class);
  public final Connection connection = mock(Connection.class);
  public final CallableStatement statement = mock(CallableStatement.class);

  public ReportProcedureStub() throws SQLException {
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.prepareCall(anyString())).thenReturn(statement);
    AtomicInteger networkTimeout = new AtomicInteger();
    doAnswer(
            call -> {
              networkTimeout.set(call.getArgument(1));
              return null;
            })
        .when(connection)
        .setNetworkTimeout(any(), anyInt());
    when(connection.getNetworkTimeout()).thenAnswer(call -> networkTimeout.get());
  }

  public void returns(ResultSet rows) throws SQLException {
    when(statement.getObject(1)).thenReturn(rows);
  }

  public JasperReportRenderer renderer(Duration timeLimit) {
    return new JasperReportRenderer(dataSource, new ReportProperties(timeLimit));
  }
}
