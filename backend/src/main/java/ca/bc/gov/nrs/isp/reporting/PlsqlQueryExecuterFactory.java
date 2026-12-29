package ca.bc.gov.nrs.isp.reporting;

import java.sql.ResultSet;
import net.sf.jasperreports.engine.query.JRJdbcQueryExecuterFactory;

/**
 * Runs the report definitions' {@code plsql} queries, which call an Oracle procedure that returns
 * its rows in a REF CURSOR. It is the standard JDBC executer, except that a query may name a
 * {@link ResultSet} parameter for the cursor, which the standard one refuses when a definition is
 * compiled. Registered in {@code jasperreports.properties}.
 */
public class PlsqlQueryExecuterFactory extends JRJdbcQueryExecuterFactory {

  @Override
  public boolean supportsQueryParameterType(String className) {
    return ResultSet.class.getName().equals(className)
        || super.supportsQueryParameterType(className);
  }
}
