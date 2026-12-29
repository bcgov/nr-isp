package ca.bc.gov.nrs.isp.reporting;

/** Keeps a spreadsheet from running text in a CSV file as a formula. */
public final class SpreadsheetFormulas {

  private static final String FORMULA_STARTS = "=+-@\t\r";

  private SpreadsheetFormulas() {}

  /** The value with a leading apostrophe if a spreadsheet would run it, so it opens as text. */
  public static String asText(String value) {
    boolean startsLikeAFormula =
        !value.isEmpty() && FORMULA_STARTS.indexOf(value.charAt(0)) >= 0;
    return startsLikeAFormula ? "'" + value : value;
  }
}
