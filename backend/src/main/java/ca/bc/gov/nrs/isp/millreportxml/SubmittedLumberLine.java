package ca.bc.gov.nrs.isp.millreportxml;

import java.math.BigDecimal;

/**
 * One {@code isp:ISPLumberDetail} as submitted. Grouping (CLS or not), product and conversion are
 * derived later from these values. See {@link SubmittedMillReport} for how absent and empty values
 * appear.
 *
 * @param xmlLineNumber line of the {@code isp:ISPLumberDetail} start tag
 * @param species {@code isp:species}
 * @param lumberGrade {@code isp:lumberGrade}
 * @param gradeDescription {@code isp:gradeDescription}
 * @param size {@code isp:size}, such as {@code 2x4}
 * @param finishType {@code isp:finishType}
 * @param thickness {@code isp:thickness}; may be negative or fractional
 * @param width {@code isp:width}; may be negative or fractional
 * @param length {@code isp:length}
 * @param thicknessAndWidthUnitOfMeasure {@code isp:thickWidthUom}
 * @param volumeUnitOfMeasure {@code isp:volumeUnitOfMeasure}
 * @param volume {@code isp:volume}; negative for a credit
 * @param amount {@code isp:amount}; negative for a credit
 * @param invoiceNumber {@code isp:invoiceNumber}
 */
public record SubmittedLumberLine(
    int xmlLineNumber,
    String species,
    String lumberGrade,
    String gradeDescription,
    String size,
    String finishType,
    BigDecimal thickness,
    BigDecimal width,
    Integer length,
    String thicknessAndWidthUnitOfMeasure,
    String volumeUnitOfMeasure,
    BigDecimal volume,
    BigDecimal amount,
    String invoiceNumber) {}
