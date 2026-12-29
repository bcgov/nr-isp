package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberGrade;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberUnitPriceRange;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Checks the stored lines of a mill report before staff approve it. Lines are checked again at
 * that point because staff can enter or change them after the upload rules ran, and because the
 * reference data may have been corrected since.
 *
 * A blocking error is a line that cannot be right as it is stored. A review flag is an unusual
 * value that may be correct: it blocks until staff change the line or override it, so an overridden
 * line reports errors only.
 *
 * These rules read stored lines, where {@link LumberLineValidator} and {@link ChipLineValidator}
 * read a file, but share their limits, flag codes and reference date, the last day of the report
 * month. Otherwise a line accepted for its month could never be approved once a code expired.
 * Column types already limit volumes, amounts and text, so those limits are not checked again.
 *
 * Messages are for staff. They name codes, never volumes, amounts, prices or price limits.
 */
@Component
public class StoredLineValidator {

  public static final String LUMBER_GROUP_INVALID = "LUMBER_GROUP_INVALID";
  public static final String LUMBER_PRODUCT_REQUIRED = "LUMBER_PRODUCT_REQUIRED";
  public static final String LUMBER_PRODUCT_INVALID = "LUMBER_PRODUCT_INVALID";
  public static final String LUMBER_PRODUCT_NOT_ALLOWED_FOR_GRADE =
      "LUMBER_PRODUCT_NOT_ALLOWED_FOR_GRADE";
  public static final String LUMBER_VOLUME_CODE_REQUIRED = "LUMBER_VOLUME_CODE_REQUIRED";
  public static final String LUMBER_VOLUME_CODE_INVALID = "LUMBER_VOLUME_CODE_INVALID";
  public static final String CHIP_VOLUME_CODE_REQUIRED = "CHIP_VOLUME_CODE_REQUIRED";
  public static final String CHIP_VOLUME_CODE_INVALID = "CHIP_VOLUME_CODE_INVALID";

  /**
   * Checks one stored lumber line.
   *
   * @param position 1 for the report's first lumber line
   * @param sellPriceZoneCode the selling price zone of the report's mill, or null when it has none
   * @param referenceDate the last day of the report month
   * @param facts the reference data; anything it throws propagates unchanged
   */
  public List<MillReportFinding> validateLumberLine(
      StoredLumberLine line,
      int position,
      String sellPriceZoneCode,
      LocalDate referenceDate,
      LumberReferenceFacts facts) {
    LineFindings findings =
        new LineFindings(new SubmittedDetail(DetailType.LUMBER, position), line.overridden());
    boolean cls = "Y".equals(line.canadianLumberStandardIndicator());
    if (!cls && !"N".equals(line.canadianLumberStandardIndicator())) {
      // Every other rule depends on which of the two it is.
      findings.error(LUMBER_GROUP_INVALID, "The line is marked as neither CLS nor non-CLS.");
      return findings.all();
    }
    Optional<LumberGrade> lumberGrade =
        isBlank(line.lumberGradeCode())
            ? Optional.empty()
            : facts.findLumberGrade(line.lumberGradeCode(), referenceDate);
    checkSpecies(line, referenceDate, findings);
    checkProduct(line, cls, lumberGrade, referenceDate, findings);
    if (cls) {
      checkClsGrade(line, lumberGrade, referenceDate, findings);
      checkDimensions(line, 1, findings);
      flagUnusualClsDimensions(line, findings);
    } else {
      checkNonClsVolumeCode(line, referenceDate, facts, findings);
      checkDimensions(line, 0, findings);
      flagUnusualNonClsDimensions(line, findings);
    }
    flagNegativeValues(line.volume(), line.totalSales(), findings);
    flagLumberPrice(line, cls, sellPriceZoneCode, referenceDate, facts, findings);
    return findings.all();
  }

  /**
   * Checks one stored chip line. The parameters are as for a lumber line, except that a mill with
   * no zone only skips the price range check, as it does when a file is uploaded.
   */
  public List<MillReportFinding> validateChipLine(
      StoredChipLine line,
      int position,
      String sellPriceZoneCode,
      LocalDate referenceDate,
      ChipLineFacts facts) {
    LineFindings findings =
        new LineFindings(new SubmittedDetail(DetailType.CHIP, position), line.overridden());
    if (isBlank(line.volumeCode())) {
      findings.error(CHIP_VOLUME_CODE_REQUIRED, "Volume code is missing.");
    } else if (!line.volumeCodeInEffect()) {
      findings.error(
          CHIP_VOLUME_CODE_INVALID, notInEffect("Volume code", line.volumeCode(), referenceDate));
    }
    if (isBlank(line.chipRollupCode())) {
      findings.error(ChipLineValidator.CHIP_SPECIES_REQUIRED, "Species is missing.");
    } else if (!facts.isChipRollupInEffect(line.chipRollupCode(), referenceDate)) {
      findings.error(
          ChipLineValidator.CHIP_ROLLUP_SPECIES_INVALID,
          notInEffect("Species", line.chipRollupCode(), referenceDate));
    }
    checkChipDestination(line, referenceDate, facts, findings);
    flagNegativeValues(line.volume(), line.totalSales(), findings);
    if (line.averageUnitPrice() != null
        && !isBlank(sellPriceZoneCode)
        && !isBlank(line.chipRollupCode())) {
      BigDecimal price = line.averageUnitPrice();
      var priceRanges =
          facts.findChipPriceRanges(
              sellPriceZoneCode, line.chipRollupCode(), line.wholeLogIndicator(), referenceDate);
      if (priceRanges.stream()
          .anyMatch(range -> price.compareTo(range.maximumRatePerConvertedVolume()) > 0)) {
        findings.flag(
            ChipLineValidator.AVERAGE_UNIT_PRICE_ABOVE_RANGE_FLAG,
            "Average price is above the usual range.");
      }
      if (priceRanges.stream()
          .anyMatch(range -> price.compareTo(range.minimumRatePerConvertedVolume()) < 0)) {
        findings.flag(
            ChipLineValidator.AVERAGE_UNIT_PRICE_BELOW_RANGE_FLAG,
            "Average price is below the usual range.");
      }
    }
    return findings.all();
  }

  private static void checkSpecies(
      StoredLumberLine line, LocalDate referenceDate, LineFindings findings) {
    if (line.ispTreeSpeciesId() == null) {
      findings.error(LumberLineValidator.LUMBER_SPECIES_REQUIRED, "Species is missing.");
    } else if (!line.speciesAllowedForLumber()) {
      findings.error(
          LumberLineValidator.LUMBER_SPECIES_NOT_IN_EFFECT,
          "Species "
              + line.speciesCode()
              + " is not a lumber species in effect on "
              + referenceDate
              + ".");
    }
  }

  /**
   * Product NC is for non-CLS lumber and the others are for CLS, because the lumber report tells the
   * two apart by product alone. A grade that rolls up to only one of random lengths and studs cannot
   * be the other.
   */
  private static void checkProduct(
      StoredLumberLine line,
      boolean cls,
      Optional<LumberGrade> lumberGrade,
      LocalDate referenceDate,
      LineFindings findings) {
    String product = line.lumberProductCode();
    if (isBlank(product)) {
      findings.error(LUMBER_PRODUCT_REQUIRED, "Product is missing.");
      return;
    }
    if (!line.lumberProductInEffect()) {
      findings.error(LUMBER_PRODUCT_INVALID, notInEffect("Product", product, referenceDate));
      return;
    }
    if (cls == LumberLineValidator.NON_CLS_PRODUCT_CODE.equals(product)) {
      findings.error(
          LUMBER_PRODUCT_INVALID,
          "Product " + product + " is only for " + (cls ? "non-CLS" : "CLS") + " lumber.");
      return;
    }
    String randomLengthsRollup =
        lumberGrade.map(LumberGrade::randomLengthsRollupProductCode).orElse(null);
    String studsRollup = lumberGrade.map(LumberGrade::studsRollupProductCode).orElse(null);
    boolean onlyStuds = randomLengthsRollup == null && studsRollup != null;
    boolean onlyRandomLengths = studsRollup == null && randomLengthsRollup != null;
    if ((onlyStuds && LumberLineValidator.RANDOM_LENGTHS_PRODUCT_CODE.equals(product))
        || (onlyRandomLengths && LumberLineValidator.STUDS_PRODUCT_CODE.equals(product))) {
      findings.error(
          LUMBER_PRODUCT_NOT_ALLOWED_FOR_GRADE,
          "Product " + product + " cannot be used with grade " + line.lumberGradeCode() + ".");
    }
  }

  private static void checkClsGrade(
      StoredLumberLine line,
      Optional<LumberGrade> lumberGrade,
      LocalDate referenceDate,
      LineFindings findings) {
    if (isBlank(line.lumberGradeCode())) {
      findings.error(LumberLineValidator.LUMBER_GRADE_REQUIRED, "Grade is missing.");
      return;
    }
    if (lumberGrade.isEmpty()) {
      findings.error(
          LumberLineValidator.LUMBER_GRADE_NOT_IN_EFFECT,
          notInEffect("Grade", line.lumberGradeCode(), referenceDate));
      return;
    }
    boolean descriptionGiven = !isBlank(line.gradeDescription());
    if (LumberLineValidator.OTHER_GRADE_CODE.equals(line.lumberGradeCode())) {
      if (descriptionGiven) {
        findings.flag(
            LumberLineValidator.FLAG_OTHER_GRADE, "Grade is OT (other). Review its description.");
      } else {
        findings.error(
            LumberLineValidator.LUMBER_GRADE_DESCRIPTION_REQUIRED,
            "Grade OT (other) needs a grade description.");
      }
    } else if (descriptionGiven) {
      findings.flag(
          LumberLineValidator.FLAG_GRADE_DESCRIPTION_GIVEN,
          "Grade " + line.lumberGradeCode() + " has a grade description, which only OT needs.");
    }
  }

  /**
   * The volume code is how a non-CLS line's unit and finish are stored. An upload that matched no
   * single conversion factor has none, and staff must choose one before the report can be approved.
   */
  private static void checkNonClsVolumeCode(
      StoredLumberLine line,
      LocalDate referenceDate,
      LumberReferenceFacts facts,
      LineFindings findings) {
    if (isBlank(line.volumeCode())) {
      findings.error(
          LUMBER_VOLUME_CODE_REQUIRED,
          "Volume code is missing, so the volume has not been converted.");
      return;
    }
    if (line.thickness() != null && line.width() != null && !line.volumeCodeFitsLine()) {
      findings.error(
          LUMBER_VOLUME_CODE_INVALID,
          "Volume code "
              + line.volumeCode()
              + " is not in effect for this thickness and width on "
              + referenceDate
              + ".");
    }
    if (!facts.isVolumeUnitAllowedForNonClsLumber(line.volumeUnitOfMeasure(), referenceDate)) {
      findings.error(
          LumberLineValidator.LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED,
          "Volume unit "
              + line.volumeUnitOfMeasure()
              + " is not allowed for non-CLS lumber on "
              + referenceDate
              + ".");
    }
    if (!isBlank(line.finishType())
        && !facts.isLumberFinishTypeInEffect(line.finishType(), referenceDate)) {
      findings.error(
          LumberLineValidator.LUMBER_FINISH_TYPE_NOT_IN_EFFECT,
          notInEffect("Finish type", line.finishType(), referenceDate));
    }
  }

  private static void checkDimensions(
      StoredLumberLine line, int smallestWidth, LineFindings findings) {
    if (line.thickness() == null) {
      findings.error(LumberLineValidator.LUMBER_THICKNESS_REQUIRED, "Thickness is missing.");
    } else if (line.thickness() < 0) {
      findings.error(LumberLineValidator.LUMBER_THICKNESS_INVALID, "Thickness is negative.");
    }
    if (line.width() == null) {
      findings.error(LumberLineValidator.LUMBER_WIDTH_REQUIRED, "Width is missing.");
    } else if (line.width() < smallestWidth) {
      findings.error(
          LumberLineValidator.LUMBER_WIDTH_INVALID,
          "Width must be at least " + smallestWidth + ".");
    }
  }

  private static void flagUnusualClsDimensions(StoredLumberLine line, LineFindings findings) {
    boolean studGradeStud =
        LumberLineValidator.STUDS_PRODUCT_CODE.equals(line.lumberProductCode())
            && LumberLineValidator.STUD_GRADE_CODE.equals(line.lumberGradeCode());
    if (isOver(line.thickness(), LumberLineValidator.MAXIMUM_USUAL_CLS_THICKNESS_INCHES)) {
      findings.flag(
          LumberLineValidator.FLAG_CLS_THICKNESS_ABOVE_MAXIMUM,
          "Thickness is above the usual maximum for CLS lumber.");
    } else if (studGradeStud
        && isOver(line.thickness(), LumberLineValidator.MAXIMUM_STUD_THICKNESS_INCHES)) {
      findings.flag(
          LumberLineValidator.FLAG_STUD_THICKNESS_ABOVE_MAXIMUM,
          "Thickness is above the usual maximum for studs.");
    }
    if (isOver(line.width(), LumberLineValidator.MAXIMUM_USUAL_CLS_WIDTH_INCHES)) {
      findings.flag(
          LumberLineValidator.FLAG_CLS_WIDTH_ABOVE_MAXIMUM,
          "Width is above the usual maximum for CLS lumber.");
    } else if (studGradeStud
        && isOver(line.width(), LumberLineValidator.MAXIMUM_STUD_WIDTH_INCHES)) {
      findings.flag(
          LumberLineValidator.FLAG_STUD_WIDTH_ABOVE_MAXIMUM,
          "Width is above the usual maximum for studs.");
    }
    if (line.width() != null && isOver(line.thickness(), line.width())) {
      findings.flag(
          LumberLineValidator.FLAG_THICKNESS_GREATER_THAN_WIDTH,
          "Thickness is greater than width.");
    }
  }

  private static void flagUnusualNonClsDimensions(StoredLumberLine line, LineFindings findings) {
    if (isOver(
        line.thickness(), LumberLineValidator.MAXIMUM_USUAL_NON_CLS_THICKNESS_MILLIMETRES)) {
      findings.flag(
          LumberLineValidator.FLAG_NON_CLS_THICKNESS_ABOVE_MAXIMUM,
          "Thickness is above the usual maximum for non-CLS lumber.");
    }
    if (isOver(line.width(), LumberLineValidator.MAXIMUM_USUAL_NON_CLS_WIDTH_MILLIMETRES)) {
      findings.flag(
          LumberLineValidator.FLAG_NON_CLS_WIDTH_ABOVE_MAXIMUM,
          "Width is above the usual maximum for non-CLS lumber.");
    }
  }

  private static void flagNegativeValues(
      BigDecimal volume, BigDecimal totalSales, LineFindings findings) {
    if (volume.signum() < 0) {
      findings.flag(LumberLineValidator.FLAG_NEGATIVE_VOLUME, "Volume is negative.");
    }
    if (totalSales.signum() < 0) {
      findings.flag(LumberLineValidator.FLAG_NEGATIVE_AMOUNT, "Amount is negative.");
    }
  }

  /**
   * A price equal to the maximum is flagged for CLS lumber only. Ranges are set per zone, so
   * without one there is nothing to compare with, and the line is flagged rather than passed
   * unchecked. A CLS line always has a price unless its volume is zero, so a missing one is
   * flagged.
   */
  private static void flagLumberPrice(
      StoredLumberLine line,
      boolean cls,
      String sellPriceZoneCode,
      LocalDate referenceDate,
      LumberReferenceFacts facts,
      LineFindings findings) {
    String aboveRange =
        cls
            ? LumberLineValidator.FLAG_CLS_PRICE_AT_OR_ABOVE_MAXIMUM
            : LumberLineValidator.FLAG_NON_CLS_PRICE_ABOVE_RANGE;
    String belowRange =
        cls
            ? LumberLineValidator.FLAG_CLS_PRICE_BELOW_RANGE
            : LumberLineValidator.FLAG_NON_CLS_PRICE_BELOW_RANGE;
    BigDecimal price = line.averageUnitPrice();
    if (price == null) {
      if (cls) {
        findings.flag(belowRange, "Average price is missing.");
      }
      return;
    }
    if (isBlank(sellPriceZoneCode)) {
      findings.flag(
          belowRange, "The mill has no selling price zone, so the average price is not checked.");
      return;
    }
    if (line.ispTreeSpeciesId() == null || (cls && isBlank(line.lumberGradeCode()))) {
      return;
    }
    List<LumberUnitPriceRange> priceRanges =
        cls
            ? facts.findClsUnitPriceRanges(
                sellPriceZoneCode, line.ispTreeSpeciesId(), line.lumberGradeCode(), referenceDate)
            : facts.findNonClsUnitPriceRanges(
                sellPriceZoneCode, line.ispTreeSpeciesId(), referenceDate);
    if (priceRanges.stream()
        .map(range -> price.compareTo(range.maximumAverageUnitPrice()))
        .anyMatch(comparison -> cls ? comparison >= 0 : comparison > 0)) {
      findings.flag(aboveRange, "Average price is above the usual range.");
    }
    if (priceRanges.stream()
        .anyMatch(range -> price.compareTo(range.minimumAverageUnitPrice()) < 0)) {
      findings.flag(belowRange, "Average price is below the usual range.");
    }
  }

  private static void checkChipDestination(
      StoredChipLine line, LocalDate referenceDate, ChipLineFacts facts, LineFindings findings) {
    String destination = line.chipDestinationCode();
    if (isBlank(destination)) {
      findings.error(ChipLineValidator.CHIP_DESTINATION_REQUIRED, "Destination is missing.");
      return;
    }
    if (facts.findChipDestinationIds(destination, referenceDate).isEmpty()) {
      findings.error(
          ChipLineValidator.CHIP_DESTINATION_INVALID,
          notInEffect("Destination", destination, referenceDate));
      return;
    }
    boolean descriptionGiven = !isBlank(line.destinationDescription());
    if (ChipLineValidator.OTHER_DESTINATION_CODE.equals(destination)) {
      if (descriptionGiven) {
        findings.flag(
            ChipLineValidator.DESTINATION_OTHER_FLAG,
            "Destination is OTH (other). Review its description.");
      } else {
        findings.error(
            ChipLineValidator.CHIP_DESTINATION_DESCRIPTION_REQUIRED,
            "Destination OTH (other) needs a description.");
      }
    } else if (descriptionGiven) {
      findings.flag(
          ChipLineValidator.DESCRIPTION_WITHOUT_OTHER_DESTINATION_FLAG,
          "Destination " + destination + " has a description, which only OTH needs.");
    }
  }

  private static String notInEffect(String what, String code, LocalDate referenceDate) {
    return what + " " + code + " is not in effect on " + referenceDate + ".";
  }

  private static boolean isOver(Integer dimension, int maximum) {
    return dimension != null && dimension > maximum;
  }

  private static boolean isBlank(String text) {
    return text == null || text.isBlank();
  }

  /** The findings of one line. */
  private static final class LineFindings {

    private final SubmittedDetail line;
    private final boolean overridden;
    private final List<MillReportFinding> found = new ArrayList<>();

    LineFindings(SubmittedDetail line, boolean overridden) {
      this.line = Objects.requireNonNull(line, "line");
      this.overridden = overridden;
    }

    void error(String code, String message) {
      found.add(MillReportFinding.detailError(line, null, code, message));
    }

    void flag(String code, String message) {
      if (!overridden) {
        found.add(MillReportFinding.detailFlag(line, null, code, message));
      }
    }

    List<MillReportFinding> all() {
      return List.copyOf(found);
    }
  }
}
