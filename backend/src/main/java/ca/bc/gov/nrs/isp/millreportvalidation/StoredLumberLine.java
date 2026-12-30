package ca.bc.gov.nrs.isp.millreportvalidation;

import java.math.BigDecimal;

/**
 * One {@code MILL_REPORT_LUMBER_DETAIL} row as the approval rules read it. A stored line names its
 * species, product and volume code by key, so what those keys mean on the last day of the report
 * month is read together with the line.
 *
 * @param canadianLumberStandardIndicator {@code Y} for CLS lumber, {@code N} for non-CLS lumber
 * @param speciesCode the code staff know the species by, or null when the line has no species
 * @param speciesAllowedForLumber whether the species is in effect and may be reported for lumber
 * @param volumeCode the {@code ISP_LUMBER_VOL_CONV_FACTOR_ID} the volume was converted with
 * @param volumeCodeFitsLine whether the volume code is in effect and covers the line's thickness
 *     and width; false when either is missing
 * @param volumeUnitOfMeasure the unit the volume code converts from
 * @param finishType the finish the volume code is for, or null when it is for any finish
 * @param averageUnitPrice null when no price could be worked out
 * @param overridden whether staff have reviewed the line's flags and accepted it as it is
 */
public record StoredLumberLine(
    String canadianLumberStandardIndicator,
    Long ispTreeSpeciesId,
    String speciesCode,
    boolean speciesAllowedForLumber,
    String lumberProductCode,
    boolean lumberProductInEffect,
    String lumberGradeCode,
    String gradeDescription,
    String volumeCode,
    boolean volumeCodeFitsLine,
    String volumeUnitOfMeasure,
    String finishType,
    Integer thickness,
    Integer width,
    BigDecimal volume,
    BigDecimal totalSales,
    BigDecimal averageUnitPrice,
    boolean overridden) {}
