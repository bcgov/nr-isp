package ca.bc.gov.nrs.isp.millreportvalidation;

import java.math.BigDecimal;

/**
 * One {@code MILL_REPORT_CHIP_DETAIL} row as the approval rules read it.
 *
 * @param volumeCode the {@code ISP_CHIP_VOL_CONV_FACTOR_ID} the volume was converted with
 * @param volumeCodeInEffect whether it is in effect on the last day of the report month
 * @param chipDestinationCode the code of the stored destination, or null when there is none
 * @param wholeLogIndicator {@code Y} when the chips are from whole logs, otherwise {@code N}
 * @param averageUnitPrice null when no price could be worked out
 * @param overridden whether staff have reviewed the line's flags and accepted it as it is
 */
public record StoredChipLine(
    String volumeCode,
    boolean volumeCodeInEffect,
    String chipRollupCode,
    String chipDestinationCode,
    String destinationDescription,
    String wholeLogIndicator,
    BigDecimal volume,
    BigDecimal totalSales,
    BigDecimal averageUnitPrice,
    boolean overridden) {}
