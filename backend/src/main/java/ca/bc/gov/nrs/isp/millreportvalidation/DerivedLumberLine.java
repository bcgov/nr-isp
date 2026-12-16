package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * One submitted lumber line as it would be stored in {@code MILL_REPORT_LUMBER_DETAIL}, with the
 * values derived from it. Every value has the precision of its column. A value is null when it
 * cannot be derived from what was submitted. That only happens to a line with a blocking finding,
 * with two exceptions: converted volume and average price on a line flagged for staff to complete,
 * and average price on a line whose volume is zero.
 *
 * <p>A line accepted from an upload is stored as valid, not manually entered and not overridden.
 *
 * @param submittedDetail which submitted line this is
 * @param xmlLineNumber line of the detail's start tag in the uploaded file
 * @param lumberGroup CLS or non-CLS, from the thickness and width unit; null when that unit is
 *     neither, in which case nothing else is derived
 * @param ispTreeSpeciesId {@code ISP_TREE_SPECIES_ID}
 * @param lumberGradeCode {@code LUMBER_GRADE_CODE}, as submitted once it is a grade in effect
 * @param gradeDescription {@code GRADE_DESCRIPTION}, as submitted once it fits the column
 * @param lumberProductCode {@code LUMBER_PRODUCT_CODE}
 * @param ispLumberVolConvFactorId {@code ISP_LUMBER_VOL_CONV_FACTOR_ID}, the volume code
 * @param thickness {@code THICKNESS}, whole inches for CLS and whole millimetres for non-CLS
 * @param width {@code WIDTH}, in the same unit as the thickness
 * @param volumeUnitOfMeasure the volume unit as submitted. No column holds it; it is kept so staff
 *     can review a line whose conversion they must complete.
 * @param finishType the finish as submitted, for non-CLS lines only. No column holds it either.
 * @param volume {@code VOLUME}, {@code NUMBER(10,3)}, as submitted
 * @param totalSales {@code TOTAL_SALES}, {@code NUMBER(11,2)}, the submitted amount
 * @param convertedVolume {@code CONVERTED_VOLUME}, {@code NUMBER(10,3)}: the volume in the unit
 *     prices are compared in, rounded half away from zero
 * @param averageUnitPrice {@code AVERAGE_UNIT_PRICE}, {@code NUMBER(11,2)}: total sales divided by
 *     the converted volume before it was rounded, then rounded half away from zero
 * @param invoiceNumber {@code INVOICE_NUMBER}, as submitted once it fits the column
 */
public record DerivedLumberLine(
    SubmittedDetail submittedDetail,
    int xmlLineNumber,
    LumberGroup lumberGroup,
    Long ispTreeSpeciesId,
    String lumberGradeCode,
    String gradeDescription,
    String lumberProductCode,
    String ispLumberVolConvFactorId,
    Integer thickness,
    Integer width,
    String volumeUnitOfMeasure,
    String finishType,
    BigDecimal volume,
    BigDecimal totalSales,
    BigDecimal convertedVolume,
    BigDecimal averageUnitPrice,
    String invoiceNumber) {

  public DerivedLumberLine {
    Objects.requireNonNull(submittedDetail, "submittedDetail");
  }

  /**
   * The two ways lumber is reported, stored as {@code CANADIAN_LUMBER_STANDARD_IND}. CLS lumber is
   * measured in inches and sold by the thousand board feet; non-CLS lumber is measured in
   * millimetres and converted to that unit by a factor.
   */
  public enum LumberGroup {
    /** Canadian Lumber Standard sizes, {@code CANADIAN_LUMBER_STANDARD_IND = 'Y'}. */
    CLS,
    /** Any other size, {@code CANADIAN_LUMBER_STANDARD_IND = 'N'}. */
    NON_CLS
  }
}
