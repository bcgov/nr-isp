package ca.bc.gov.nrs.isp.millreportvalidation;

import java.util.List;

/**
 * What the lumber rules found in a report's lumber lines.
 *
 * @param derivedLumberLines one per submitted lumber line, in file order
 * @param findings every error and review flag, in file order; each belongs to one lumber line
 */
public record LumberLineValidationResult(
    List<DerivedLumberLine> derivedLumberLines, List<MillReportFinding> findings) {

  public LumberLineValidationResult {
    derivedLumberLines = List.copyOf(derivedLumberLines);
    findings = List.copyOf(findings);
  }
}
