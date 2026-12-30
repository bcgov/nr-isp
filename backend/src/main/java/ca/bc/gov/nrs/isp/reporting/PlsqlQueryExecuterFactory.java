package ca.bc.gov.nrs.isp.reporting;

import java.sql.ResultSet;
import java.util.Map;
import net.sf.jasperreports.engine.JRDataset;
import net.sf.jasperreports.engine.JRValueParameter;
import net.sf.jasperreports.engine.JasperReportsContext;
import net.sf.jasperreports.engine.query.JRJdbcQueryExecuterFactory;
import net.sf.jasperreports.engine.query.JRQueryExecuter;

/**
 * Runs the report definitions' {@code plsql} queries, which call an Oracle procedure that returns
 * its rows in a REF CURSOR. It differs from the standard JDBC executer in two ways: a query may
 * name a {@link ResultSet} parameter for the cursor, which the standard one refuses when a
 * definition is compiled, and the report is held to its time limit. Registered in
 * {@code jasperreports.properties}.
 */
public class PlsqlQueryExecuterFactory extends JRJdbcQueryExecuterFactory {

  @Override
  public JRQueryExecuter createQueryExecuter(
      JasperReportsContext jasperReportsContext,
      JRDataset dataset,
      Map<String, ? extends JRValueParameter> parameters) {
    return new TimeLimitedQueryExecuter(jasperReportsContext, dataset, parameters);
  }

  @Override
  public boolean supportsQueryParameterType(String className) {
    return ResultSet.class.getName().equals(className)
        || super.supportsQueryParameterType(className);
  }
}
