package ca.bc.gov.nrs.isp.reporting;

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.regex.Pattern;
import net.sf.jasperreports.engine.JRRuntimeException;
import net.sf.jasperreports.engine.query.ProcedureCallHandler;
import net.sf.jasperreports.engine.query.ProcedureCallHandlerFactory;

/**
 * Reads a report's rows from the REF CURSOR an Oracle procedure returns. The open-source
 * JasperReports names an Oracle handler as its default but does not include it, and without one a
 * call is prepared as a plain query, which Oracle refuses. Registered in
 * {@code jasperreports.properties}.
 *
 * Every report procedure returns its cursor as its first parameter, and a definition must list it
 * first.
 */
public class RefCursorProcedureCallHandlerFactory implements ProcedureCallHandlerFactory {

  @Override
  public ProcedureCallHandler createProcedureCallHandler() {
    return new RefCursorProcedureCallHandler();
  }

  private static final class RefCursorProcedureCallHandler implements ProcedureCallHandler {

    private static final int CURSOR_PARAMETER_INDEX = 1;

    /** JDBC's call syntax, so a report whose query is a SELECT still runs as one. */
    private static final Pattern PROCEDURE_CALL =
        Pattern.compile("\\s*\\{\\s*call\\s[^}]*}\\s*", Pattern.CASE_INSENSITIVE);

    private CallableStatement statement;

    @Override
    public boolean isHandling(Connection connection, String queryString) {
      return PROCEDURE_CALL.matcher(queryString).matches();
    }

    @Override
    public void init(CallableStatement callableStatement) {
      statement = callableStatement;
      try {
        statement.registerOutParameter(CURSOR_PARAMETER_INDEX, Types.REF_CURSOR);
      } catch (SQLException e) {
        throw new JRRuntimeException("Cannot register the report's REF CURSOR", e);
      }
    }

    /** True for the cursor, which has no value to send; every other parameter is bound as usual. */
    @Override
    public boolean setParameterValue(int index, Class<?> parameterType, Object value) {
      return ResultSet.class.equals(parameterType);
    }

    @Override
    public ResultSet execute() throws SQLException {
      statement.execute();
      return (ResultSet) statement.getObject(CURSOR_PARAMETER_INDEX);
    }
  }
}
