package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * One chip line after the chip rules ran: the values a {@code MILL_REPORT_CHIP_DETAIL} row holds,
 * at the precision of its columns, and the problems found with the line.
 *
 * <p>A value is null when it could not be derived, which always comes with a blocking error in
 * {@link #findings()}, except where noted. A line is stored only when no line in the report has a
 * blocking error; its review flags are then stored against it.
 *
 * <p>The submitted species is not stored: the row keeps only the rollup species. The unit of
 * measure is stored through the conversion factor, which belongs to one unit.
 *
 * @param submittedDetail which chip line of the file this is
 * @param submittedLine the line as the file states it
 * @param chipRollupCode {@code ISP_CHIP_ROLLUP_CODE}: the submitted rollup species, or the one the
 *     submitted species rolls up to
 * @param chipVolumeConversionFactorId {@code ISP_CHIP_VOL_CONV_FACTOR_ID}: the only factor in
 *     effect for the submitted unit of measure
 * @param wholeLogIndicator {@code WHOLE_LOG_IND}: {@code Y} or {@code N}
 * @param chipDestinationId {@code CHIP_DESTINATION_ID}: the only destination in effect with the
 *     submitted code
 * @param destinationDescription {@code DESTINATION_DESCRIPTION}: as submitted, or null when none
 *     was given or it is blank
 * @param invoiceNumber {@code INVOICE_NUMBER}: as submitted, or null when none was given or it is
 *     blank
 * @param volume {@code VOLUME}: the submitted volume with 3 decimals
 * @param totalSales {@code TOTAL_SALES}: the submitted amount with 2 decimals
 * @param convertedVolume {@code CONVERTED_VOLUME}: volume times conversion factor, rounded half
 *     away from zero to 3 decimals
 * @param averageUnitPrice {@code AVERAGE_UNIT_PRICE}: total sales divided by the unrounded
 *     converted volume, rounded half away from zero to 2 decimals. Also null, with no finding, when
 *     the converted volume is zero.
 * @param findings the line's blocking errors and review flags, in the order the rules check them
 */
public record DerivedChipLine(
    MillReportFinding.SubmittedDetail submittedDetail,
    SubmittedChipLine submittedLine,
    String chipRollupCode,
    String chipVolumeConversionFactorId,
    String wholeLogIndicator,
    Long chipDestinationId,
    String destinationDescription,
    String invoiceNumber,
    BigDecimal volume,
    BigDecimal totalSales,
    BigDecimal convertedVolume,
    BigDecimal averageUnitPrice,
    List<MillReportFinding> findings) {

  public DerivedChipLine {
    Objects.requireNonNull(submittedDetail, "submittedDetail");
    Objects.requireNonNull(submittedLine, "submittedLine");
    findings = List.copyOf(findings);
  }

  public boolean hasBlockingError() {
    return findings.stream().anyMatch(MillReportFinding::isBlockingError);
  }
}
