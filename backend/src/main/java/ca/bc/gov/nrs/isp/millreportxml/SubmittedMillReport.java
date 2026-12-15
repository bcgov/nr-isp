package ca.bc.gov.nrs.isp.millreportxml;

import java.util.List;

/**
 * One mill's monthly sales report exactly as the file states it, after the file passed the schema.
 * Nothing is derived or checked against business rules: codes keep their case and padding, and
 * numbers keep the scale they were written with.
 *
 * <p>Text fields are null when the element is absent and empty when it is present but empty; the
 * schema allows empty text elements. Numeric fields are parsed from the trimmed text, which the
 * schema has already checked.
 *
 * @param millReportXmlLineNumber line of the {@code isp:ISPMillReport} start tag
 * @param reportYear {@code isp:reportYear}, 0 to 9999 by the schema
 * @param reportMonth {@code isp:reportMonth}, 1 to 12 by the schema
 * @param reportComment {@code isp:reportComment}
 * @param lumberLines each {@code isp:ISPLumberDetail}, in file order
 * @param chipLines each {@code isp:ISPChipDetail}, in file order
 * @param submitter {@code isp:ISPSubmitter}
 */
public record SubmittedMillReport(
    int millReportXmlLineNumber,
    int reportYear,
    int reportMonth,
    String reportComment,
    List<SubmittedLumberLine> lumberLines,
    List<SubmittedChipLine> chipLines,
    SubmittedMillReportSubmitter submitter) {

  public SubmittedMillReport {
    lumberLines = List.copyOf(lumberLines);
    chipLines = List.copyOf(chipLines);
  }
}
