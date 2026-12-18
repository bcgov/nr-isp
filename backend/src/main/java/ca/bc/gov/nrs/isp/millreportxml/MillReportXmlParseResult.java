package ca.bc.gov.nrs.isp.millreportxml;

import java.util.List;

/**
 * The outcome of reading an uploaded file: either the report as submitted, or the structural
 * errors that stopped it from being read. Business rules run only on a parsed report.
 *
 * @param submittedMillReport the report, or null when there are errors
 * @param errors why the file could not be read, in file order; empty when the report is present
 */
public record MillReportXmlParseResult(
    SubmittedMillReport submittedMillReport, List<MillReportXmlError> errors) {

  public MillReportXmlParseResult {
    errors = List.copyOf(errors);
    if ((submittedMillReport == null) == errors.isEmpty()) {
      throw new IllegalArgumentException("A parse result holds either a report or errors");
    }
  }

  static MillReportXmlParseResult parsed(SubmittedMillReport submittedMillReport) {
    return new MillReportXmlParseResult(submittedMillReport, List.of());
  }

  static MillReportXmlParseResult rejected(List<MillReportXmlError> errors) {
    return new MillReportXmlParseResult(null, errors);
  }

  public boolean isParsed() {
    return submittedMillReport != null;
  }
}
