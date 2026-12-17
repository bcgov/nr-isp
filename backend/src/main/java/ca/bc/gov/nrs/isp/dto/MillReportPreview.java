package ca.bc.gov.nrs.isp.dto;

import ca.bc.gov.nrs.isp.millreportvalidation.DerivedLumberLine.LumberGroup;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlError;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedLumberLine;
import ca.bc.gov.nrs.isp.service.PreviewedSubmissionMill;
import java.math.BigDecimal;
import java.util.List;

/**
 * What a submitter sees of an uploaded mill report file before anything is saved: whether it could
 * be read, the mill and period it is for, each line as submitted with the values derived from it,
 * totals, and every problem found. Nothing is stored when a preview is made.
 *
 * Every part comes from the submitter's own file, or from the mill version their account may
 * report for. It never holds a mill's comments or audit users, another client's data, or manually
 * entered report data.
 *
 * @param fileRead whether the file could be read as a mill report. When it could not, {@code
 *     fileErrors} says why and every other part is empty or null.
 * @param acceptable whether the file was read and nothing in it blocks acceptance. Review flags
 *     never block. A save still decides whether it may add to or replace the reports already filed
 *     for the month.
 * @param fileErrors why the file could not be read, in file order
 * @param reportYear the year the file reports, or null when it was not read
 * @param reportMonth the month the file reports, 1 to 12 when valid, or null when it was not read
 * @param mill the mill the report is for, only when the account may report for that mill number
 *     and month
 * @param previewedMill the mill version a later save expects still to find, only with {@code
 *     mill}. A save compares it and refuses when the mill changed since; it never grants access.
 * @param reportsAlreadyFiledForMonth the reports this mill version already has for the month, each
 *     at the revision the preview saw. Empty means no report yet. A later save checks that this has
 *     not changed. Empty as well when {@code mill} is null.
 * @param reportToBeReplaced the filed report a save would replace, or null when a save would add
 *     the month's first report, or would be refused (an approved month, a month reported under
 *     another version, or several reports none of which a save can pick). A page should warn the
 *     submitter before they submit over it.
 * @param lumberLines every lumber line, in file order
 * @param chipLines every chip line, in file order
 * @param totals sums of the derived values, or null when the line rules did not run
 * @param blockingErrors problems that stop the report from being accepted, header first, then
 *     lines in file order
 * @param reviewFlags lines that can be accepted but that ministry staff review before approval
 */
public record MillReportPreview(
    boolean fileRead,
    boolean acceptable,
    List<MillReportXmlError> fileErrors,
    Integer reportYear,
    Integer reportMonth,
    ReportingMill mill,
    PreviewedSubmissionMill previewedMill,
    List<FiledMillReport> reportsAlreadyFiledForMonth,
    FiledMillReport reportToBeReplaced,
    List<LumberLine> lumberLines,
    List<ChipLine> chipLines,
    Totals totals,
    List<MillReportFinding> blockingErrors,
    List<MillReportFinding> reviewFlags) {

  public MillReportPreview {
    fileErrors = List.copyOf(fileErrors);
    reportsAlreadyFiledForMonth = List.copyOf(reportsAlreadyFiledForMonth);
    lumberLines = List.copyOf(lumberLines);
    chipLines = List.copyOf(chipLines);
    blockingErrors = List.copyOf(blockingErrors);
    reviewFlags = List.copyOf(reviewFlags);
  }

  /** A file that could not be read as a mill report. */
  public static MillReportPreview fileNotRead(List<MillReportXmlError> fileErrors) {
    if (fileErrors.isEmpty()) {
      throw new IllegalArgumentException("A file that was not read has at least one error");
    }
    return new MillReportPreview(
        false,
        false,
        fileErrors,
        null,
        null,
        null,
        null,
        List.of(),
        null,
        List.of(),
        List.of(),
        null,
        List.of(),
        List.of());
  }

  /**
   * The mill version the report is for, as the submitter may see it.
   *
   * @param clientNumber eight digits, leading zeros kept
   */
  public record ReportingMill(
      long millNumber, String millName, String clientNumber, String clientLocnCode) {}

  /**
   * A report the mill version already has for the month.
   *
   * @param millReportId its {@code MILL_REPORT_ID}
   * @param revisionCount its {@code REVISION_COUNT} when the preview read it
   * @param receivedElectronically whether it came in as a file, through ESF or a direct upload,
   *     rather than being keyed in by staff
   */
  public record FiledMillReport(
      long millReportId, int revisionCount, boolean receivedElectronically) {}

  /**
   * One lumber line.
   *
   * @param positionInFile 1 for the first lumber line; findings name the line by this position
   * @param submitted the values as the file gives them, with the line of the detail in the file
   * @param derived the values worked out from them, or null when the lumber rules did not run
   */
  public record LumberLine(
      int positionInFile, SubmittedLumberLine submitted, DerivedLumberValues derived) {}

  /**
   * What the lumber rules work out for a line, at the precision it would be stored with. A value
   * is null when it cannot be worked out, which a blocking error or a review flag on the line
   * explains.
   *
   * @param lumberGroup CLS when measured in inches, non-CLS when measured in millimetres
   * @param lumberProductCode R (random lengths), S (studs), a grade's own rollup, or NC
   * @param volumeCode the conversion used: 0M for CLS, the matching factor's code for non-CLS
   * @param thickness whole inches for CLS, whole millimetres for non-CLS
   * @param width in the same unit as the thickness
   * @param convertedVolume the volume in thousand board feet
   * @param averageUnitPrice total sales divided by the converted volume
   */
  public record DerivedLumberValues(
      LumberGroup lumberGroup,
      String lumberProductCode,
      String volumeCode,
      Integer thickness,
      Integer width,
      BigDecimal convertedVolume,
      BigDecimal averageUnitPrice) {}

  /**
   * One chip line.
   *
   * @param positionInFile 1 for the first chip line; findings name the line by this position
   * @param submitted the values as the file gives them, with the line of the detail in the file
   * @param derived the values worked out from them, or null when the chip rules did not run
   */
  public record ChipLine(
      int positionInFile, SubmittedChipLine submitted, DerivedChipValues derived) {}

  /**
   * What the chip rules work out for a line, at the precision it would be stored with. A value is
   * null when it cannot be worked out, which a blocking error on the line explains, except that a
   * line with no converted volume has no average price.
   *
   * @param chipRollupCode the rollup species the line is reported under
   * @param volumeCode the conversion factor's code
   * @param convertedVolume the volume converted by that factor
   * @param averageUnitPrice total sales divided by the converted volume
   */
  public record DerivedChipValues(
      String chipRollupCode,
      String volumeCode,
      BigDecimal convertedVolume,
      BigDecimal averageUnitPrice) {}

  /**
   * Totals for each group of lines, or null for a group whose rules did not run. Only converted
   * volumes add up across lines, because submitted volumes may be in different units.
   */
  public record Totals(GroupTotals clsLumber, GroupTotals nonClsLumber, GroupTotals chips) {}

  /**
   * Sums over one group of lines.
   *
   * @param lineCount lines in the group
   * @param totalSales sum of the line amounts that could be stored
   * @param totalConvertedVolume sum of the converted volumes, leaving out lines that have none
   */
  public record GroupTotals(
      int lineCount, BigDecimal totalSales, BigDecimal totalConvertedVolume) {}
}
