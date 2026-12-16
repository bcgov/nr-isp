package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberGrade;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberSpecies;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberUnitPriceRange;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedLumberLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Rules that turn each lumber line of an uploaded report into the line that would be stored, and
 * report what is wrong with it. A line measured in inches ({@code thickWidthUom} IN) is CLS
 * lumber; one measured in millimetres (MM) is non-CLS lumber.
 *
 * <p>For each line the rules find the species, grade and product, the thickness and width, the
 * volume code, the converted volume and the average price, and check each against the reference
 * data in effect on the last day of the report month. Problems the submitter must correct are
 * blocking errors. Unusual values that may be correct are review flags, which staff resolve before
 * approving the report; a flag's code is the name of its stored message.
 *
 * <p>Findings follow the file: line by line, and within a line in the order the values are checked.
 * Messages may quote the submitter's values, so never log them. Reference data comes from {@link
 * LumberReferenceFacts}; whatever it throws propagates unchanged.
 *
 * <p>Values are computed in exact decimal arithmetic and rounded half away from zero only when they
 * are stored. The average price is the total sales divided by the converted volume before that
 * volume is rounded, so it does not inherit the volume's rounding. Price ranges are checked against
 * that price before it is rounded, compared exactly; a flag on a price that rounds to a limit says
 * so.
 */
@Component
public class LumberLineValidator {

  public static final String LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID =
      "LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID";
  public static final String LUMBER_SPECIES_REQUIRED = "LUMBER_SPECIES_REQUIRED";
  public static final String LUMBER_SPECIES_NOT_IN_EFFECT = "LUMBER_SPECIES_NOT_IN_EFFECT";
  public static final String LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER =
      "LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER";
  public static final String LUMBER_LENGTH_REQUIRED = "LUMBER_LENGTH_REQUIRED";
  public static final String LUMBER_GRADE_REQUIRED = "LUMBER_GRADE_REQUIRED";
  public static final String LUMBER_GRADE_NOT_IN_EFFECT = "LUMBER_GRADE_NOT_IN_EFFECT";
  public static final String LUMBER_GRADE_DESCRIPTION_REQUIRED =
      "LUMBER_GRADE_DESCRIPTION_REQUIRED";
  public static final String LUMBER_GRADE_DESCRIPTION_TOO_LONG =
      "LUMBER_GRADE_DESCRIPTION_TOO_LONG";
  public static final String LUMBER_SIZE_REQUIRED = "LUMBER_SIZE_REQUIRED";
  public static final String LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN =
      "LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN";
  public static final String LUMBER_SIZE_INVALID = "LUMBER_SIZE_INVALID";
  public static final String LUMBER_THICKNESS_REQUIRED = "LUMBER_THICKNESS_REQUIRED";
  public static final String LUMBER_THICKNESS_INVALID = "LUMBER_THICKNESS_INVALID";
  public static final String LUMBER_WIDTH_REQUIRED = "LUMBER_WIDTH_REQUIRED";
  public static final String LUMBER_WIDTH_INVALID = "LUMBER_WIDTH_INVALID";
  public static final String LUMBER_CLS_VOLUME_UNIT_INVALID = "LUMBER_CLS_VOLUME_UNIT_INVALID";
  public static final String LUMBER_VOLUME_UNIT_REQUIRED = "LUMBER_VOLUME_UNIT_REQUIRED";
  public static final String LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED =
      "LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED";
  public static final String LUMBER_FINISH_TYPE_REQUIRED = "LUMBER_FINISH_TYPE_REQUIRED";
  public static final String LUMBER_FINISH_TYPE_NOT_IN_EFFECT = "LUMBER_FINISH_TYPE_NOT_IN_EFFECT";
  public static final String LUMBER_VOLUME_OUT_OF_RANGE = "LUMBER_VOLUME_OUT_OF_RANGE";
  public static final String LUMBER_AMOUNT_OUT_OF_RANGE = "LUMBER_AMOUNT_OUT_OF_RANGE";
  public static final String LUMBER_CONVERTED_VOLUME_TOO_LARGE =
      "LUMBER_CONVERTED_VOLUME_TOO_LARGE";
  public static final String LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE =
      "LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE";
  public static final String LUMBER_INVOICE_NUMBER_TOO_LONG = "LUMBER_INVOICE_NUMBER_TOO_LONG";

  /*
   * Review flags. Each code is the MESSAGE_NAME of an ISP_MILL_REPORT_MESSAGE row, so the flag can
   * be stored against its line.
   */
  public static final String FLAG_OTHER_GRADE = "GRD_OT";
  public static final String FLAG_GRADE_DESCRIPTION_GIVEN = "GRD1";
  public static final String FLAG_CLS_THICKNESS_ABOVE_MAXIMUM = "MAX_THK_C";
  public static final String FLAG_CLS_WIDTH_ABOVE_MAXIMUM = "MAX_WID_C";
  public static final String FLAG_STUD_THICKNESS_ABOVE_MAXIMUM = "STUD_THICK";
  public static final String FLAG_STUD_WIDTH_ABOVE_MAXIMUM = "STUD_WID";
  public static final String FLAG_THICKNESS_GREATER_THAN_WIDTH = "WID_THICK";
  public static final String FLAG_NEGATIVE_VOLUME = "NEG_VOL";
  public static final String FLAG_NEGATIVE_AMOUNT = "NEG_AMT";
  public static final String FLAG_CLS_PRICE_ABOVE_RANGE = "CLS_RNG_H";
  public static final String FLAG_CLS_PRICE_BELOW_RANGE = "CLS_RNG_L";
  public static final String FLAG_NON_CLS_THICKNESS_ABOVE_MAXIMUM = "MAX_THK_NC";
  public static final String FLAG_NON_CLS_WIDTH_ABOVE_MAXIMUM = "MAX_WID_NC";
  public static final String FLAG_NO_SINGLE_CONVERSION_FACTOR = "CONVERT";
  public static final String FLAG_NON_CLS_PRICE_ABOVE_RANGE = "NC_RNG_H";
  public static final String FLAG_NON_CLS_PRICE_BELOW_RANGE = "NC_RNG_L";

  static final String CLS_THICKNESS_AND_WIDTH_UNIT = "IN";
  static final String NON_CLS_THICKNESS_AND_WIDTH_UNIT = "MM";

  /** CLS lumber is always reported by the thousand board feet, which needs no conversion. */
  static final String CLS_VOLUME_UNIT_OF_MEASURE = "MBM";

  /** The volume code of thousand board feet, whose conversion factor is 1. */
  static final String CLS_VOLUME_CODE = "0M";

  static final String RANDOM_LENGTHS_PRODUCT_CODE = "R";
  static final String STUDS_PRODUCT_CODE = "S";
  static final String NON_CLS_PRODUCT_CODE = "NC";
  static final String OTHER_GRADE_CODE = "OT";
  static final String STUD_GRADE_CODE = "ST";

  /** Studs are cut to lengths from 6 up to but not including 10, at most 2 by 6 inches. */
  static final int SHORTEST_STUD_LENGTH = 6;

  static final int SHORTEST_LENGTH_TOO_LONG_FOR_A_STUD = 10;
  static final int MAXIMUM_STUD_THICKNESS_INCHES = 2;
  static final int MAXIMUM_STUD_WIDTH_INCHES = 6;
  static final int MAXIMUM_USUAL_CLS_THICKNESS_INCHES = 12;
  static final int MAXIMUM_USUAL_CLS_WIDTH_INCHES = 14;
  static final int MAXIMUM_USUAL_NON_CLS_THICKNESS_MILLIMETRES = 350;
  static final int MAXIMUM_USUAL_NON_CLS_WIDTH_MILLIMETRES = 350;

  /*
   * Sizes of the MILL_REPORT_LUMBER_DETAIL columns. The schema allows longer text and more digits
   * than some columns hold, so values are checked here rather than left to fail or be rounded on
   * insert. Text is counted in UTF-8 bytes, which is at least as many as in the database character
   * sets ISP could use, except that Oracle's older UTF8 stores an emoji in 6 bytes rather than 4.
   */
  static final int GRADE_DESCRIPTION_MAX_BYTES = 120;
  static final int INVOICE_NUMBER_MAX_BYTES = 50;
  static final int VOLUME_PRECISION = 10;
  static final int VOLUME_SCALE = 3;
  static final int TOTAL_SALES_PRECISION = 11;
  static final int TOTAL_SALES_SCALE = 2;
  static final int LARGEST_STORABLE_DIMENSION = 999;

  /**
   * Thickness, an {@code x}, then width, in whole inches, after lower-casing: {@code 2x4}, {@code
   * 12x12}. Both numbers are read in full.
   */
  private static final Pattern CLS_SIZE_PATTERN = Pattern.compile("([1-9]\\d?)x(\\d\\d?)");

  /**
   * Checks the lumber lines of an uploaded report whose header has been accepted: the report
   * month is valid and the mill is in effect for it.
   *
   * @param report the report as parsed from the file
   * @param sellPriceZoneCode the selling price zone of the mill the report is for, which sets the
   *     expected price ranges; it may be missing only for a report with no lumber lines
   * @param facts the reference data; anything it throws propagates unchanged
   * @return one derived line per submitted lumber line, and the findings
   */
  public LumberLineValidationResult validateUploadedLumberLines(
      SubmittedMillReport report, String sellPriceZoneCode, LumberReferenceFacts facts) {
    Objects.requireNonNull(report, "report");
    if (!report.lumberLines().isEmpty() && isBlank(sellPriceZoneCode)) {
      // Looking up ranges for no zone would find none, and skip every price check in silence.
      throw new IllegalArgumentException("sellPriceZoneCode is required");
    }
    Objects.requireNonNull(facts, "facts");
    LocalDate referenceDate = referenceDateFor(report);
    List<DerivedLumberLine> derivedLumberLines = new ArrayList<>();
    List<MillReportFinding> findings = new ArrayList<>();
    List<SubmittedLumberLine> lumberLines = report.lumberLines();
    for (int index = 0; index < lumberLines.size(); index++) {
      LumberLineCheck lumberLineCheck =
          new LumberLineCheck(
              lumberLines.get(index),
              new SubmittedDetail(DetailType.LUMBER, index + 1),
              sellPriceZoneCode,
              referenceDate,
              facts,
              findings);
      derivedLumberLines.add(lumberLineCheck.derive());
    }
    return new LumberLineValidationResult(derivedLumberLines, findings);
  }

  /**
   * Provisional, pending business confirmation: reference data is read as it was on the last day
   * of the report month, so a report means the same thing whenever it is checked, and a code that
   * expires later in the month still counts for that month. The alternative is the day the report
   * is processed.
   */
  static LocalDate referenceDateFor(SubmittedMillReport report) {
    return YearMonth.of(report.reportYear(), report.reportMonth()).atEndOfMonth();
  }

  /**
   * The product of a CLS line. A grade that rolls up to only one product always reports it.
   * Otherwise lumber of stud length that is at most 2 by 6 inches is studs, and anything else is
   * random lengths.
   *
   * @return the product code, or null when it cannot be told because the length, thickness or
   *     width is missing or invalid, which is reported separately
   */
  static String clsProductCode(
      LumberGrade lumberGrade, Integer thickness, Integer width, Integer length) {
    if (lumberGrade != null) {
      String randomLengthsProductCode = lumberGrade.randomLengthsRollupProductCode();
      String studsProductCode = lumberGrade.studsRollupProductCode();
      if (randomLengthsProductCode != null
          && (studsProductCode == null || studsProductCode.equals(randomLengthsProductCode))) {
        return randomLengthsProductCode;
      }
      if (studsProductCode != null && randomLengthsProductCode == null) {
        return studsProductCode;
      }
    }
    if (length == null || thickness == null || width == null) {
      return null;
    }
    boolean studLength =
        length >= SHORTEST_STUD_LENGTH && length < SHORTEST_LENGTH_TOO_LONG_FOR_A_STUD;
    boolean studSize =
        thickness <= MAXIMUM_STUD_THICKNESS_INCHES && width <= MAXIMUM_STUD_WIDTH_INCHES;
    return studLength && studSize ? STUDS_PRODUCT_CODE : RANDOM_LENGTHS_PRODUCT_CODE;
  }

  /**
   * Whether the average price lies above a range. Provisional, pending business confirmation, on
   * two points. A range includes both its limits, so a price equal to the maximum is not flagged;
   * the alternative is to flag it. The price compared is the one before rounding, so a price stored
   * as 900.00 that is really 900.004 is above a maximum of 900.00; the alternative is to compare
   * the stored price.
   *
   * @param unroundedConvertedVolume the converted volume before rounding, not zero
   */
  static boolean isAboveRange(
      BigDecimal totalSales, BigDecimal unroundedConvertedVolume, LumberUnitPriceRange range) {
    return compareAverageUnitPriceWith(
            totalSales, unroundedConvertedVolume, range.maximumAverageUnitPrice())
        > 0;
  }

  /** Whether the average price lies below a range, on the same terms as {@link #isAboveRange}. */
  static boolean isBelowRange(
      BigDecimal totalSales, BigDecimal unroundedConvertedVolume, LumberUnitPriceRange range) {
    return compareAverageUnitPriceWith(
            totalSales, unroundedConvertedVolume, range.minimumAverageUnitPrice())
        < 0;
  }

  /**
   * Compares total sales divided by the converted volume with a price exactly, without dividing:
   * the price is multiplied by the volume instead, and a negative volume reverses the comparison.
   *
   * @return negative, zero or positive as the average price is below, equal to or above the price
   */
  static int compareAverageUnitPriceWith(
      BigDecimal totalSales, BigDecimal unroundedConvertedVolume, BigDecimal price) {
    int comparison = totalSales.compareTo(price.multiply(unroundedConvertedVolume));
    return unroundedConvertedVolume.signum() > 0 ? comparison : -comparison;
  }

  /**
   * Whether a value can be stored in a {@code NUMBER(precision, scale)} column exactly, without
   * rounding. Trailing zeros after the decimal point do not count.
   */
  static boolean fitsNumberColumn(BigDecimal value, int precision, int scale) {
    if (value.stripTrailingZeros().scale() > scale) {
      return false;
    }
    return value.setScale(scale).precision() <= precision;
  }

  private static boolean isBlank(String text) {
    return text == null || text.isBlank();
  }

  /** Formats numbers the same way whatever the server's locale. */
  private static String clientMessage(String template, Object... values) {
    return String.format(Locale.ROOT, template, values);
  }

  /** Thickness and width as stored; each is null when it is missing or invalid. */
  private record Dimensions(Integer thickness, Integer width) {}

  /** What differs between checking a thickness and checking a width. */
  private enum Dimension {
    THICKNESS("Thickness", LUMBER_THICKNESS_REQUIRED, LUMBER_THICKNESS_INVALID),
    WIDTH("Width", LUMBER_WIDTH_REQUIRED, LUMBER_WIDTH_INVALID);

    private final String name;
    private final String requiredCode;
    private final String invalidCode;

    Dimension(String name, String requiredCode, String invalidCode) {
      this.name = name;
      this.requiredCode = requiredCode;
      this.invalidCode = invalidCode;
    }
  }

  /**
   * Converted volume and average price as stored, each null when it is too large to store, with the
   * values they were computed from. The price is null when the converted volume is zero before it is
   * rounded; a tiny volume that only rounds to zero still has its exact price.
   */
  private record ConvertedValues(
      BigDecimal convertedVolume,
      BigDecimal averageUnitPrice,
      BigDecimal unroundedConvertedVolume,
      BigDecimal totalSales) {

    /** A price exists, whether or not it fits its column, whenever the volume is not zero. */
    boolean hasAverageUnitPrice() {
      return unroundedConvertedVolume.signum() != 0;
    }

    /** The price rounded to cents, as it is stored when it fits. */
    BigDecimal averageUnitPriceInCents() {
      return totalSales.divide(unroundedConvertedVolume, TOTAL_SALES_SCALE, RoundingMode.HALF_UP);
    }
  }

  /** Derives and checks one line, adding what it finds to the shared list of findings. */
  private static final class LumberLineCheck {

    private final SubmittedLumberLine line;
    private final SubmittedDetail submittedDetail;
    private final String sellPriceZoneCode;
    private final LocalDate referenceDate;
    private final LumberReferenceFacts facts;
    private final List<MillReportFinding> findings;

    LumberLineCheck(
        SubmittedLumberLine line,
        SubmittedDetail submittedDetail,
        String sellPriceZoneCode,
        LocalDate referenceDate,
        LumberReferenceFacts facts,
        List<MillReportFinding> findings) {
      this.line = line;
      this.submittedDetail = submittedDetail;
      this.sellPriceZoneCode = sellPriceZoneCode;
      this.referenceDate = referenceDate;
      this.facts = facts;
      this.findings = findings;
    }

    /**
     * The thickness and width unit decides how every other value is read, so a line with any other
     * unit gets that one finding and nothing derived.
     */
    DerivedLumberLine derive() {
      String thicknessAndWidthUnit = line.thicknessAndWidthUnitOfMeasure();
      if (CLS_THICKNESS_AND_WIDTH_UNIT.equals(thicknessAndWidthUnit)) {
        return deriveClsLine();
      }
      if (NON_CLS_THICKNESS_AND_WIDTH_UNIT.equals(thicknessAndWidthUnit)) {
        return deriveNonClsLine();
      }
      error(
          LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID,
          clientMessage(
              "thickWidthUom must be IN for CLS lumber or MM for non-CLS lumber, not '%s'.",
              thicknessAndWidthUnit));
      return new DerivedLumberLine(
          submittedDetail,
          line.xmlLineNumber(),
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }

    private DerivedLumberLine deriveClsLine() {
      Long ispTreeSpeciesId = lumberSpeciesIdOrNull();
      checkClsLengthGiven();
      LumberGrade lumberGrade = clsLumberGradeOrNull();
      String gradeDescription =
          storableTextOrNull(
              line.gradeDescription(),
              GRADE_DESCRIPTION_MAX_BYTES,
              LUMBER_GRADE_DESCRIPTION_TOO_LONG,
              "Grade description");
      Dimensions dimensions = clsDimensions();
      String lumberProductCode =
          clsProductCode(lumberGrade, dimensions.thickness(), dimensions.width(), line.length());
      flagUnusualClsDimensions(dimensions, lumberProductCode);
      boolean volumeIsInThousandBoardFeet = isClsVolumeUnitValid();
      BigDecimal volume = storableVolumeOrNull();
      BigDecimal totalSales = storableTotalSalesOrNull();
      ConvertedValues convertedValues = null;
      if (volumeIsInThousandBoardFeet && volume != null && totalSales != null) {
        convertedValues = convertedValues(volume, totalSales);
        flagClsPriceOutsideRange(volume, convertedValues, ispTreeSpeciesId, lumberGrade);
      }
      String invoiceNumber = storableInvoiceNumberOrNull();
      return new DerivedLumberLine(
          submittedDetail,
          line.xmlLineNumber(),
          DerivedLumberLine.LumberGroup.CLS,
          ispTreeSpeciesId,
          lumberGrade == null ? null : line.lumberGrade(),
          gradeDescription,
          lumberProductCode,
          volumeIsInThousandBoardFeet ? CLS_VOLUME_CODE : null,
          dimensions.thickness(),
          dimensions.width(),
          line.volumeUnitOfMeasure(),
          null,
          volume,
          totalSales,
          convertedValues == null ? null : convertedValues.convertedVolume(),
          convertedValues == null ? null : convertedValues.averageUnitPrice(),
          invoiceNumber);
    }

    /**
     * Non-CLS lumber is converted to thousand board feet by the one factor that matches its
     * volume unit, finish, thickness and width. Size is not read: a non-CLS line states its
     * thickness and width in millimetres.
     */
    private DerivedLumberLine deriveNonClsLine() {
      Long ispTreeSpeciesId = lumberSpeciesIdOrNull();
      boolean volumeUnitAllowed = isNonClsVolumeUnitAllowed();
      Integer thickness =
          requiredDimensionOrNull(line.thickness(), Dimension.THICKNESS, "millimetres");
      Integer width = requiredDimensionOrNull(line.width(), Dimension.WIDTH, "millimetres");
      flagUnusualNonClsDimensions(thickness, width);
      String finishType = nonClsFinishTypeOrNull();
      String lumberGradeCode = nonClsLumberGradeCodeOrNull();
      String gradeDescription =
          storableTextOrNull(
              line.gradeDescription(),
              GRADE_DESCRIPTION_MAX_BYTES,
              LUMBER_GRADE_DESCRIPTION_TOO_LONG,
              "Grade description");
      LumberConversionFactor conversionFactor = null;
      if (volumeUnitAllowed && thickness != null && width != null && finishType != null) {
        conversionFactor =
            singleConversionFactorOrNull(
                facts.findNonClsConversionFactors(
                    line.volumeUnitOfMeasure(), finishType, thickness, width, referenceDate),
                finishType,
                thickness,
                width);
      }
      BigDecimal volume = storableVolumeOrNull();
      BigDecimal totalSales = storableTotalSalesOrNull();
      ConvertedValues convertedValues = null;
      if (conversionFactor != null && volume != null && totalSales != null) {
        convertedValues =
            convertedValues(conversionFactor.conversionFactor().multiply(volume), totalSales);
        if (canCheckPriceRanges(convertedValues, ispTreeSpeciesId)) {
          flagPriceOutsideRanges(
              facts.findNonClsUnitPriceRanges(sellPriceZoneCode, ispTreeSpeciesId, referenceDate),
              convertedValues,
              FLAG_NON_CLS_PRICE_ABOVE_RANGE,
              FLAG_NON_CLS_PRICE_BELOW_RANGE,
              "species");
        }
      }
      String invoiceNumber = storableInvoiceNumberOrNull();
      return new DerivedLumberLine(
          submittedDetail,
          line.xmlLineNumber(),
          DerivedLumberLine.LumberGroup.NON_CLS,
          ispTreeSpeciesId,
          lumberGradeCode,
          gradeDescription,
          NON_CLS_PRODUCT_CODE,
          conversionFactor == null ? null : conversionFactor.ispLumberVolConvFactorId(),
          thickness,
          width,
          line.volumeUnitOfMeasure(),
          line.finishType(),
          volume,
          totalSales,
          convertedValues == null ? null : convertedValues.convertedVolume(),
          convertedValues == null ? null : convertedValues.averageUnitPrice(),
          invoiceNumber);
    }

    private Long lumberSpeciesIdOrNull() {
      String speciesCode = line.species();
      if (isBlank(speciesCode)) {
        error(LUMBER_SPECIES_REQUIRED, "Species is required.");
        return null;
      }
      return switch (facts.findLumberSpecies(speciesCode, referenceDate)) {
        case LumberSpecies.AllowedForLumber(long ispTreeSpeciesId) -> ispTreeSpeciesId;
        case LumberSpecies.NotAllowedForLumber() -> {
          error(
              LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER,
              clientMessage("Species %s is not an ISP species for lumber.", speciesCode));
          yield null;
        }
        case LumberSpecies.NotInEffect() -> {
          error(
              LUMBER_SPECIES_NOT_IN_EFFECT,
              clientMessage(
                  "Species %s is not an ISP species code in effect on %s.",
                  speciesCode,
                  referenceDate));
          yield null;
        }
      };
    }

    /**
     * A grade that rolls up to only one product does not need the length to find it, but every CLS
     * line states its length so that each line can be checked the same way.
     */
    private void checkClsLengthGiven() {
      if (line.length() == null) {
        error(LUMBER_LENGTH_REQUIRED, "Length is required for CLS lumber (thickWidthUom IN).");
      }
    }

    /**
     * Grade OT means a grade not on the list, so its description says what it is; staff review
     * it. A description given with a listed grade is unexpected, so staff review that too.
     */
    private LumberGrade clsLumberGradeOrNull() {
      String lumberGradeCode = line.lumberGrade();
      if (isBlank(lumberGradeCode)) {
        error(LUMBER_GRADE_REQUIRED, "Grade is required for CLS lumber.");
        return null;
      }
      Optional<LumberGrade> lumberGrade = facts.findLumberGrade(lumberGradeCode, referenceDate);
      if (lumberGrade.isEmpty()) {
        error(
            LUMBER_GRADE_NOT_IN_EFFECT,
            clientMessage(
                "Grade %s is not a lumber grade in effect on %s.", lumberGradeCode, referenceDate));
        return null;
      }
      boolean gradeDescriptionGiven = !isBlank(line.gradeDescription());
      if (OTHER_GRADE_CODE.equals(lumberGradeCode)) {
        if (gradeDescriptionGiven) {
          flag(
              FLAG_OTHER_GRADE,
              "Grade is OT (other). Staff will review the grade description before approving the"
                  + " report.");
        } else {
          error(
              LUMBER_GRADE_DESCRIPTION_REQUIRED,
              "Grade OT (other) needs a grade description saying what the grade is.");
        }
      } else if (gradeDescriptionGiven) {
        flag(
            FLAG_GRADE_DESCRIPTION_GIVEN,
            clientMessage(
                "A grade description was given for grade %s. Staff will review it before"
                    + " approving the report.",
                lumberGradeCode));
      }
      return lumberGrade.get();
    }

    private boolean isNonClsVolumeUnitAllowed() {
      String volumeUnit = line.volumeUnitOfMeasure();
      if (isBlank(volumeUnit)) {
        error(LUMBER_VOLUME_UNIT_REQUIRED, "volumeUnitOfMeasure is required.");
        return false;
      }
      if (!facts.isVolumeUnitAllowedForNonClsLumber(volumeUnit, referenceDate)) {
        error(
            LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED,
            clientMessage(
                "Volume unit %s is not a unit allowed for non-CLS lumber on %s.",
                volumeUnit,
                referenceDate));
        return false;
      }
      return true;
    }

    private String nonClsFinishTypeOrNull() {
      String finishType = line.finishType();
      if (isBlank(finishType)) {
        error(
            LUMBER_FINISH_TYPE_REQUIRED,
            "Finish type is required for non-CLS lumber (thickWidthUom MM).");
        return null;
      }
      if (!facts.isLumberFinishTypeInEffect(finishType, referenceDate)) {
        error(
            LUMBER_FINISH_TYPE_NOT_IN_EFFECT,
            clientMessage(
                "Finish type %s is not a lumber finish type in effect on %s.",
                finishType,
                referenceDate));
        return null;
      }
      return finishType;
    }

    /**
     * Provisional, pending business confirmation: a non-CLS line needs no grade, but a grade it
     * states must be in effect, so the stored grade is always one that exists. The alternative is
     * to store no grade for non-CLS lines.
     */
    private String nonClsLumberGradeCodeOrNull() {
      String lumberGradeCode = line.lumberGrade();
      if (isBlank(lumberGradeCode)) {
        return null;
      }
      if (facts.findLumberGrade(lumberGradeCode, referenceDate).isEmpty()) {
        error(
            LUMBER_GRADE_NOT_IN_EFFECT,
            clientMessage(
                "Grade %s is not a lumber grade in effect on %s.", lumberGradeCode, referenceDate));
        return null;
      }
      return lumberGradeCode;
    }

    /**
     * Provisional, pending business confirmation: the factor is used only when exactly one
     * matches. With none, or with several that would give different volumes, the line is accepted
     * without a converted volume or price and flagged for staff to complete, because the mill
     * cannot name the factor in its file and guessing would store a wrong volume. The alternative
     * is to refuse such a line.
     */
    private LumberConversionFactor singleConversionFactorOrNull(
        List<LumberConversionFactor> matchingConversionFactors,
        String finishType,
        int thickness,
        int width) {
      if (matchingConversionFactors.size() == 1) {
        return matchingConversionFactors.get(0);
      }
      String lineDescription =
          clientMessage(
              "volume unit %s, finish %s, thickness %d mm and width %d mm",
              line.volumeUnitOfMeasure(),
              finishType,
              thickness,
              width);
      if (matchingConversionFactors.isEmpty()) {
        flag(
            FLAG_NO_SINGLE_CONVERSION_FACTOR,
            "No conversion factor matches "
                + lineDescription
                + ". Staff will complete the converted volume and average price before approving"
                + " the report.");
      } else {
        flag(
            FLAG_NO_SINGLE_CONVERSION_FACTOR,
            clientMessage(
                "%d conversion factors match %s. Staff will choose one and complete the converted"
                    + " volume and average price before approving the report.",
                matchingConversionFactors.size(),
                lineDescription));
      }
      return null;
    }

    private void flagUnusualNonClsDimensions(Integer thickness, Integer width) {
      if (thickness != null && thickness > MAXIMUM_USUAL_NON_CLS_THICKNESS_MILLIMETRES) {
        flag(
            FLAG_NON_CLS_THICKNESS_ABOVE_MAXIMUM,
            clientMessage(
                "Thickness %d millimetres is more than %d millimetres, the usual maximum for"
                    + " non-CLS lumber. Staff will review it before approving the report.",
                thickness,
                MAXIMUM_USUAL_NON_CLS_THICKNESS_MILLIMETRES));
      }
      if (width != null && width > MAXIMUM_USUAL_NON_CLS_WIDTH_MILLIMETRES) {
        flag(
            FLAG_NON_CLS_WIDTH_ABOVE_MAXIMUM,
            clientMessage(
                "Width %d millimetres is more than %d millimetres, the usual maximum for non-CLS"
                    + " lumber. Staff will review it before approving the report.",
                width,
                MAXIMUM_USUAL_NON_CLS_WIDTH_MILLIMETRES));
      }
    }

    /** CLS lumber states its size, such as 2x4, or its thickness and width, but not both. */
    private Dimensions clsDimensions() {
      boolean sizeGiven = !isBlank(line.size());
      boolean thicknessOrWidthGiven = line.thickness() != null || line.width() != null;
      if (sizeGiven && thicknessOrWidthGiven) {
        error(
            LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN,
            "Give either size, such as 2x4, or thickness and width, not both.");
        return new Dimensions(null, null);
      }
      if (sizeGiven) {
        Matcher sizeMatcher = CLS_SIZE_PATTERN.matcher(line.size().toLowerCase(Locale.ROOT));
        if (!sizeMatcher.matches()) {
          error(
              LUMBER_SIZE_INVALID,
              clientMessage(
                  "Size '%s' must be the thickness and width in whole inches separated by x, such"
                      + " as 2x4 or 12x12.",
                  line.size()));
          return new Dimensions(null, null);
        }
        return new Dimensions(
            storableDimensionOrNull(
                new BigDecimal(sizeMatcher.group(1)), Dimension.THICKNESS, "inches"),
            storableDimensionOrNull(
                new BigDecimal(sizeMatcher.group(2)), Dimension.WIDTH, "inches"));
      }
      if (!thicknessOrWidthGiven) {
        error(
            LUMBER_SIZE_REQUIRED,
            "Give either size, such as 2x4, or thickness and width for CLS lumber.");
        return new Dimensions(null, null);
      }
      return new Dimensions(
          requiredDimensionOrNull(line.thickness(), Dimension.THICKNESS, "inches"),
          requiredDimensionOrNull(line.width(), Dimension.WIDTH, "inches"));
    }

    private Integer requiredDimensionOrNull(
        BigDecimal submittedDimension, Dimension dimension, String unitName) {
      if (submittedDimension == null) {
        error(dimension.requiredCode, clientMessage("%s is required.", dimension.name));
        return null;
      }
      return storableDimensionOrNull(submittedDimension, dimension, unitName);
    }

    /**
     * Provisional, pending business confirmation: thickness and width must be whole numbers,
     * because their columns hold whole numbers and would otherwise round them. The alternative is
     * to store the rounded value and flag the line.
     */
    private Integer storableDimensionOrNull(
        BigDecimal submittedDimension, Dimension dimension, String unitName) {
      boolean storable =
          submittedDimension.signum() > 0
              && submittedDimension.stripTrailingZeros().scale() <= 0
              && submittedDimension.compareTo(BigDecimal.valueOf(LARGEST_STORABLE_DIMENSION)) <= 0;
      if (!storable) {
        error(
            dimension.invalidCode,
            clientMessage(
                "%s %s must be a whole number of %s from 1 to %d.",
                dimension.name,
                submittedDimension.toPlainString(),
                unitName,
                LARGEST_STORABLE_DIMENSION));
        return null;
      }
      return submittedDimension.intValueExact();
    }

    private void flagUnusualClsDimensions(Dimensions dimensions, String lumberProductCode) {
      Integer thickness = dimensions.thickness();
      Integer width = dimensions.width();
      boolean studGradeStud =
          STUDS_PRODUCT_CODE.equals(lumberProductCode)
              && STUD_GRADE_CODE.equals(line.lumberGrade());
      if (thickness != null) {
        if (thickness > MAXIMUM_USUAL_CLS_THICKNESS_INCHES) {
          flag(
              FLAG_CLS_THICKNESS_ABOVE_MAXIMUM,
              clientMessage(
                  "Thickness %d inches is more than %d inches, the usual maximum for CLS lumber."
                      + " Staff will review it before approving the report.",
                  thickness,
                  MAXIMUM_USUAL_CLS_THICKNESS_INCHES));
        } else if (studGradeStud && thickness > MAXIMUM_STUD_THICKNESS_INCHES) {
          flag(
              FLAG_STUD_THICKNESS_ABOVE_MAXIMUM,
              clientMessage(
                  "Thickness %d inches is more than %d inches, the maximum for a stud. Staff will"
                      + " review it before approving the report.",
                  thickness,
                  MAXIMUM_STUD_THICKNESS_INCHES));
        }
      }
      if (width != null) {
        if (width > MAXIMUM_USUAL_CLS_WIDTH_INCHES) {
          flag(
              FLAG_CLS_WIDTH_ABOVE_MAXIMUM,
              clientMessage(
                  "Width %d inches is more than %d inches, the usual maximum for CLS lumber. Staff"
                      + " will review it before approving the report.",
                  width,
                  MAXIMUM_USUAL_CLS_WIDTH_INCHES));
        } else if (studGradeStud && width > MAXIMUM_STUD_WIDTH_INCHES) {
          flag(
              FLAG_STUD_WIDTH_ABOVE_MAXIMUM,
              clientMessage(
                  "Width %d inches is more than %d inches, the maximum for a stud. Staff will"
                      + " review it before approving the report.",
                  width,
                  MAXIMUM_STUD_WIDTH_INCHES));
        }
        if (thickness != null && thickness > width) {
          flag(
              FLAG_THICKNESS_GREATER_THAN_WIDTH,
              clientMessage(
                  "Thickness %d is greater than width %d. Staff will review it before approving"
                      + " the report.",
                  thickness,
                  width));
        }
      }
    }

    /**
     * Provisional, pending business confirmation: CLS volume is taken as thousand board feet
     * without conversion, so any other unit is refused rather than read as board feet. The
     * alternative is to accept the line and ignore the unit.
     */
    private boolean isClsVolumeUnitValid() {
      if (CLS_VOLUME_UNIT_OF_MEASURE.equals(line.volumeUnitOfMeasure())) {
        return true;
      }
      error(
          LUMBER_CLS_VOLUME_UNIT_INVALID,
          clientMessage(
              "volumeUnitOfMeasure must be %s for CLS lumber, not '%s'.",
              CLS_VOLUME_UNIT_OF_MEASURE,
              line.volumeUnitOfMeasure()));
      return false;
    }

    /** A negative volume is a credit or correction, which is allowed but reviewed. */
    private BigDecimal storableVolumeOrNull() {
      BigDecimal volume = line.volume();
      if (volume.signum() < 0) {
        flag(
            FLAG_NEGATIVE_VOLUME,
            clientMessage(
                "Volume %s is negative. Staff will review it before approving the report.",
                volume.toPlainString()));
      }
      if (!fitsNumberColumn(volume, VOLUME_PRECISION, VOLUME_SCALE)) {
        error(
            LUMBER_VOLUME_OUT_OF_RANGE,
            clientMessage(
                "Volume %s must have at most %d digits before the decimal point and %d after.",
                volume.toPlainString(),
                VOLUME_PRECISION - VOLUME_SCALE,
                VOLUME_SCALE));
        return null;
      }
      return volume.setScale(VOLUME_SCALE);
    }

    /** A negative amount is a credit or correction, which is allowed but reviewed. */
    private BigDecimal storableTotalSalesOrNull() {
      BigDecimal amount = line.amount();
      if (amount.signum() < 0) {
        flag(
            FLAG_NEGATIVE_AMOUNT,
            clientMessage(
                "Amount %s is negative. Staff will review it before approving the report.",
                amount.toPlainString()));
      }
      if (!fitsNumberColumn(amount, TOTAL_SALES_PRECISION, TOTAL_SALES_SCALE)) {
        error(
            LUMBER_AMOUNT_OUT_OF_RANGE,
            clientMessage(
                "Amount %s must have at most %d digits before the decimal point and %d after.",
                amount.toPlainString(),
                TOTAL_SALES_PRECISION - TOTAL_SALES_SCALE,
                TOTAL_SALES_SCALE));
        return null;
      }
      return amount.setScale(TOTAL_SALES_SCALE);
    }

    /**
     * Rounds the converted volume for storage and divides the total sales by it before rounding,
     * so the average price does not inherit the volume's rounding error. A zero converted volume
     * has no average price.
     */
    private ConvertedValues convertedValues(
        BigDecimal unroundedConvertedVolume, BigDecimal totalSales) {
      BigDecimal convertedVolume =
          unroundedConvertedVolume.setScale(VOLUME_SCALE, RoundingMode.HALF_UP);
      if (!fitsNumberColumn(convertedVolume, VOLUME_PRECISION, VOLUME_SCALE)) {
        error(
            LUMBER_CONVERTED_VOLUME_TOO_LARGE,
            clientMessage(
                "Converted volume %s is too large to store: it may have at most %d digits before"
                    + " the decimal point. Check the volume.",
                convertedVolume.toPlainString(),
                VOLUME_PRECISION - VOLUME_SCALE));
        convertedVolume = null;
      }
      if (unroundedConvertedVolume.signum() == 0) {
        return new ConvertedValues(convertedVolume, null, unroundedConvertedVolume, totalSales);
      }
      BigDecimal averageUnitPrice =
          totalSales.divide(unroundedConvertedVolume, TOTAL_SALES_SCALE, RoundingMode.HALF_UP);
      if (!fitsNumberColumn(averageUnitPrice, TOTAL_SALES_PRECISION, TOTAL_SALES_SCALE)) {
        error(
            LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE,
            clientMessage(
                "Average price %s (amount divided by converted volume) is too large to store: it"
                    + " may have at most %d digits before the decimal point. Check the volume and"
                    + " amount.",
                averageUnitPrice.toPlainString(),
                TOTAL_SALES_PRECISION - TOTAL_SALES_SCALE));
        averageUnitPrice = null;
      }
      return new ConvertedValues(
          convertedVolume, averageUnitPrice, unroundedConvertedVolume, totalSales);
    }

    /**
     * A CLS line whose price cannot be calculated, because its volume is zero, is reviewed as if
     * its price were low. Otherwise the price is compared with the ranges for its species and
     * grade.
     */
    private void flagClsPriceOutsideRange(
        BigDecimal volume,
        ConvertedValues convertedValues,
        Long ispTreeSpeciesId,
        LumberGrade lumberGrade) {
      if (volume.signum() == 0) {
        flag(
            FLAG_CLS_PRICE_BELOW_RANGE,
            "Average price cannot be calculated because the volume is zero. Staff will review the"
                + " line before approving the report.");
        return;
      }
      if (!canCheckPriceRanges(convertedValues, ispTreeSpeciesId) || lumberGrade == null) {
        return;
      }
      flagPriceOutsideRanges(
          facts.findClsUnitPriceRanges(
              sellPriceZoneCode, ispTreeSpeciesId, line.lumberGrade(), referenceDate),
          convertedValues,
          FLAG_CLS_PRICE_ABOVE_RANGE,
          FLAG_CLS_PRICE_BELOW_RANGE,
          "species and grade");
    }

    /**
     * Provisional, pending business confirmation: a price is compared with a range only when there
     * is a price and the species is known, and for CLS lumber the grade, because without them there
     * is no range to compare with. A missing species or grade is already a blocking error. The
     * alternative is to flag such a line as both above and below its range.
     */
    private static boolean canCheckPriceRanges(
        ConvertedValues convertedValues, Long ispTreeSpeciesId) {
      return convertedValues.hasAverageUnitPrice() && ispTreeSpeciesId != null;
    }

    private void flagPriceOutsideRanges(
        List<LumberUnitPriceRange> unitPriceRanges,
        ConvertedValues convertedValues,
        String aboveRangeFlag,
        String belowRangeFlag,
        String rangeKeyDescription) {
      BigDecimal totalSales = convertedValues.totalSales();
      BigDecimal unroundedConvertedVolume = convertedValues.unroundedConvertedVolume();
      unitPriceRanges.stream()
          .filter(range -> isAboveRange(totalSales, unroundedConvertedVolume, range))
          .findFirst()
          .ifPresent(
              range ->
                  flag(
                      aboveRangeFlag,
                      priceRangeMessage(
                          convertedValues.averageUnitPriceInCents(),
                          range.maximumAverageUnitPrice(),
                          "above",
                          "more",
                          range,
                          rangeKeyDescription)));
      unitPriceRanges.stream()
          .filter(range -> isBelowRange(totalSales, unroundedConvertedVolume, range))
          .findFirst()
          .ifPresent(
              range ->
                  flag(
                      belowRangeFlag,
                      priceRangeMessage(
                          convertedValues.averageUnitPriceInCents(),
                          range.minimumAverageUnitPrice(),
                          "below",
                          "less",
                          range,
                          rangeKeyDescription)));
    }

    /**
     * A price that rounds to the limit it lies beyond would otherwise read as equal to that limit,
     * so the message says it differs before rounding.
     */
    private static String priceRangeMessage(
        BigDecimal averageUnitPriceInCents,
        BigDecimal exceededLimit,
        String aboveOrBelow,
        String moreOrLess,
        LumberUnitPriceRange range,
        String rangeKeyDescription) {
      String beforeRounding =
          averageUnitPriceInCents.compareTo(exceededLimit) == 0
              ? clientMessage(
                  ": before rounding to cents it is slightly %s than %s",
                  moreOrLess,
                  exceededLimit.toPlainString())
              : "";
      return clientMessage(
          "Average price %s is %s the expected range of %s to %s for this %s%s. Staff will review"
              + " it before approving the report.",
          averageUnitPriceInCents.toPlainString(),
          aboveOrBelow,
          range.minimumAverageUnitPrice().toPlainString(),
          range.maximumAverageUnitPrice().toPlainString(),
          rangeKeyDescription,
          beforeRounding);
    }

    private String storableInvoiceNumberOrNull() {
      return storableTextOrNull(
          line.invoiceNumber(),
          INVOICE_NUMBER_MAX_BYTES,
          LUMBER_INVOICE_NUMBER_TOO_LONG,
          "Invoice number");
    }

    private String storableTextOrNull(
        String submittedText, int columnMaxBytes, String code, String fieldDescription) {
      if (submittedText == null) {
        return null;
      }
      int utf8ByteCount = submittedText.getBytes(StandardCharsets.UTF_8).length;
      if (utf8ByteCount > columnMaxBytes) {
        error(
            code,
            clientMessage(
                "%s is too long to store: it takes %,d bytes and the limit is %,d. Letters with"
                    + " accents and other characters outside plain English take 2 to 4 bytes each.",
                fieldDescription,
                utf8ByteCount,
                columnMaxBytes));
        return null;
      }
      return submittedText;
    }

    private void error(String code, String message) {
      findings.add(
          MillReportFinding.detailError(submittedDetail, line.xmlLineNumber(), code, message));
    }

    private void flag(String code, String message) {
      findings.add(
          MillReportFinding.detailFlag(submittedDetail, line.xmlLineNumber(), code, message));
    }
  }
}
