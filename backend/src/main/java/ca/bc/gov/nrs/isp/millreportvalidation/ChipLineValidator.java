package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipPriceRange;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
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
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

/**
 * Turns each chip line of an uploaded mill report into the values stored for it, and finds what is
 * wrong with it: blocking errors the submitter must correct, and review flags ministry staff check
 * before approving the report.
 *
 * For each line, in this order:
 *
 * 1. The unit of measure must be allowed for chips and have exactly one conversion factor.
 * 2. The rollup species is the submitted {@code rollupSpecies}, or the one the submitted {@code
 *    species} rolls up to. When both are given, the species must roll up to it.
 * 3. {@code wholeLogInd} is {@code Y} or {@code N}.
 * 4. The destination code must be in effect. {@code OTH} (other) needs a description and is
 *    flagged {@code CHIP_DEST} for review; a description with any other destination is flagged
 *    {@code CHP_DEST_2}. The description must fit its column.
 * 5. Volume and amount must fit their columns. Negative values, which report credits, are
 *    flagged {@code NEG_VOL} and {@code NEG_AMT}.
 * 6. The invoice number must fit its column.
 * 7. The converted volume is volume times factor; the average unit price is amount divided by
 *    the converted volume. Both must fit their columns.
 * 8. An average unit price outside the price range for the mill's zone, the rollup species and
 *    the whole-log indicator is flagged {@code CH_RNG_H} or {@code CH_RNG_L}.
 *
 * Call it only once the header rules found the report period valid and exactly one mill in
 * effect, and the month not yet approved: the mill's zone selects the price ranges, and nothing in
 * the file can be accepted for an approved month. Every reference lookup is for one day, set by
 * {@link #referenceDateForReportMonth}.
 *
 * Codes are used exactly as submitted, with no trimming and no change of case. A code that is
 * empty or only spaces counts as not given. Messages may quote the submitter's values, so never log
 * them. Price limits are not quoted, because they are the ministry's to disclose.
 */
@Component
public class ChipLineValidator {

  public static final String CHIP_UNIT_REQUIRED = "CHIP_UNIT_REQUIRED";
  public static final String CHIP_UNIT_NOT_ALLOWED = "CHIP_UNIT_NOT_ALLOWED";
  public static final String CHIP_UNIT_WITHOUT_CONVERSION_FACTOR =
      "CHIP_UNIT_WITHOUT_CONVERSION_FACTOR";
  public static final String CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS =
      "CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS";
  public static final String CHIP_SPECIES_REQUIRED = "CHIP_SPECIES_REQUIRED";
  public static final String CHIP_SPECIES_INVALID = "CHIP_SPECIES_INVALID";
  public static final String CHIP_ROLLUP_SPECIES_INVALID = "CHIP_ROLLUP_SPECIES_INVALID";
  public static final String CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES =
      "CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES";
  public static final String CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES =
      "CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES";
  public static final String CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES =
      "CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES";
  public static final String CHIP_WHOLE_LOG_INDICATOR_INVALID = "CHIP_WHOLE_LOG_INDICATOR_INVALID";
  public static final String CHIP_DESTINATION_REQUIRED = "CHIP_DESTINATION_REQUIRED";
  public static final String CHIP_DESTINATION_INVALID = "CHIP_DESTINATION_INVALID";
  public static final String CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE =
      "CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE";
  public static final String CHIP_DESTINATION_DESCRIPTION_REQUIRED =
      "CHIP_DESTINATION_DESCRIPTION_REQUIRED";
  public static final String CHIP_DESTINATION_DESCRIPTION_TOO_LONG =
      "CHIP_DESTINATION_DESCRIPTION_TOO_LONG";
  public static final String CHIP_VOLUME_REQUIRED = "CHIP_VOLUME_REQUIRED";
  public static final String CHIP_VOLUME_OUT_OF_RANGE = "CHIP_VOLUME_OUT_OF_RANGE";
  public static final String CHIP_AMOUNT_REQUIRED = "CHIP_AMOUNT_REQUIRED";
  public static final String CHIP_AMOUNT_OUT_OF_RANGE = "CHIP_AMOUNT_OUT_OF_RANGE";
  public static final String CHIP_INVOICE_NUMBER_TOO_LONG = "CHIP_INVOICE_NUMBER_TOO_LONG";
  public static final String CHIP_CONVERTED_VOLUME_OUT_OF_RANGE =
      "CHIP_CONVERTED_VOLUME_OUT_OF_RANGE";
  public static final String CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE =
      "CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE";

  /*
   * Review flags. Each code is the MESSAGE_NAME of an ISP_MILL_REPORT_MESSAGE row, so the flag can
   * be stored against its line.
   */
  public static final String DESTINATION_OTHER_FLAG = "CHIP_DEST";
  public static final String DESCRIPTION_WITHOUT_OTHER_DESTINATION_FLAG = "CHP_DEST_2";
  public static final String NEGATIVE_VOLUME_FLAG = "NEG_VOL";
  public static final String NEGATIVE_AMOUNT_FLAG = "NEG_AMT";
  public static final String AVERAGE_UNIT_PRICE_ABOVE_RANGE_FLAG = "CH_RNG_H";
  public static final String AVERAGE_UNIT_PRICE_BELOW_RANGE_FLAG = "CH_RNG_L";

  static final String OTHER_DESTINATION_CODE = "OTH";

  /*
   * Sizes of the MILL_REPORT_CHIP_DETAIL columns. Numbers are NUMBER(10,3) for volumes and
   * NUMBER(11,2) for money; a value with more decimals would be rounded silently on insert, and a
   * larger one would fail it.
   */
  static final int VOLUME_DECIMALS = 3;
  static final BigDecimal LARGEST_VOLUME = new BigDecimal("9999999.999");
  static final int MONEY_DECIMALS = 2;
  static final BigDecimal LARGEST_MONEY_AMOUNT = new BigDecimal("999999999.99");

  /*
   * Provisional (D-09f): text is checked against the column size in bytes, counted in UTF-8, which
   * takes at least as many bytes as the database character sets ISP could use, except that Oracle's
   * older UTF8 stores an emoji in 6 bytes rather than 4. The schema allows 200 characters of
   * description and 50 of invoice number.
   */
  static final int DESTINATION_DESCRIPTION_MAX_BYTES = 120;
  static final int INVOICE_NUMBER_MAX_BYTES = 50;

  /** Provisional (D-09q): the schema's rule, which is case-sensitive. */
  static final Set<String> WHOLE_LOG_INDICATORS = Set.of("Y", "N");

  /**
   * Derives and checks every chip line of an uploaded report.
   *
   * @param report the report as parsed from the file, with a valid period
   * @param sellPriceZoneCode the {@code ISP_SELL_PRICE_ZONE_CODE} of the mill version in effect at
   *     the end of the report month, or null when that mill has no zone; then no price range
   *     applies
   * @param facts answers about stored reference data; anything it throws propagates unchanged
   * @return one derived line for each chip line, in file order
   */
  public List<DerivedChipLine> deriveAndValidateUploadedChipLines(
      SubmittedMillReport report, String sellPriceZoneCode, ChipLineFacts facts) {
    Objects.requireNonNull(report, "report");
    Objects.requireNonNull(facts, "facts");
    LocalDate referenceDate =
        referenceDateForReportMonth(YearMonth.of(report.reportYear(), report.reportMonth()));
    List<DerivedChipLine> derivedChipLines = new ArrayList<>();
    for (int index = 0; index < report.chipLines().size(); index++) {
      SubmittedDetail submittedDetail = new SubmittedDetail(DetailType.CHIP, index + 1);
      derivedChipLines.add(
          deriveAndValidate(
              report.chipLines().get(index),
              submittedDetail,
              sellPriceZoneCode,
              referenceDate,
              facts));
    }
    return List.copyOf(derivedChipLines);
  }

  /**
   * Provisional (D-09k): every reference lookup uses the last day of the report month, the day
   * the mill is checked on, so a report gets the same factors, codes and ranges whenever it is
   * processed.
   */
  static LocalDate referenceDateForReportMonth(YearMonth reportMonth) {
    return reportMonth.atEndOfMonth();
  }

  private static DerivedChipLine deriveAndValidate(
      SubmittedChipLine line,
      SubmittedDetail submittedDetail,
      String sellPriceZoneCode,
      LocalDate referenceDate,
      ChipLineFacts facts) {
    LineFindings findings = new LineFindings(submittedDetail, line.xmlLineNumber());

    ChipConversionFactor conversionFactor =
        onlyConversionFactorOrNull(line.unitOfMeasure(), referenceDate, facts, findings);
    String chipRollupCode =
        chipRollupCodeOrNull(line.species(), line.rollupSpecies(), referenceDate, facts, findings);
    String wholeLogIndicator = wholeLogIndicatorOrNull(line.wholeLogIndicator(), findings);
    String destinationDescription = blankToNull(line.destinationDescription());
    Long chipDestinationId =
        chipDestinationIdOrNull(
            line.destinationCode(), destinationDescription, referenceDate, facts, findings);
    BigDecimal volume = storedVolumeOrNull(line.volume(), findings);
    BigDecimal totalSales = storedTotalSalesOrNull(line.amount(), findings);
    String invoiceNumber = blankToNull(line.invoiceNumber());
    checkStoredLength(
        invoiceNumber,
        INVOICE_NUMBER_MAX_BYTES,
        CHIP_INVOICE_NUMBER_TOO_LONG,
        "Invoice number",
        findings);

    BigDecimal unroundedConvertedVolume = null;
    BigDecimal convertedVolume = null;
    BigDecimal averageUnitPrice = null;
    if (conversionFactor != null && volume != null) {
      unroundedConvertedVolume = conversionFactor.conversionFactor().multiply(volume);
      convertedVolume = unroundedConvertedVolume.setScale(VOLUME_DECIMALS, RoundingMode.HALF_UP);
      if (convertedVolume.abs().compareTo(LARGEST_VOLUME) > 0) {
        findings.error(
            CHIP_CONVERTED_VOLUME_OUT_OF_RANGE,
            clientMessage(
                "Volume %s %s converts to %s, which is outside the range ISP can store"
                    + " (-9,999,999.999 to 9,999,999.999). Check the volume and the unit of"
                    + " measure.",
                volume.toPlainString(),
                line.unitOfMeasure(),
                convertedVolume.toPlainString()));
      }
    }
    if (unroundedConvertedVolume != null
        && unroundedConvertedVolume.signum() != 0
        && totalSales != null) {
      averageUnitPrice =
          totalSales.divide(unroundedConvertedVolume, MONEY_DECIMALS, RoundingMode.HALF_UP);
      if (averageUnitPrice.abs().compareTo(LARGEST_MONEY_AMOUNT) > 0) {
        findings.error(
            CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE,
            clientMessage(
                "Amount %s for a converted volume of %s gives an average unit price of %s, which"
                    + " is outside the range ISP can store (-999,999,999.99 to 999,999,999.99)."
                    + " Check the volume and the amount.",
                totalSales.toPlainString(),
                // Before rounding, as the price was calculated: rounded, it could read as zero.
                unroundedConvertedVolume.stripTrailingZeros().toPlainString(),
                averageUnitPrice.toPlainString()));
      }
      // As in the ESF intake, a mill with no zone matches no chip price range.
      if (!isBlank(sellPriceZoneCode) && chipRollupCode != null && wholeLogIndicator != null) {
        checkPriceRanges(
            facts.findChipPriceRanges(
                sellPriceZoneCode, chipRollupCode, wholeLogIndicator, referenceDate),
            totalSales,
            unroundedConvertedVolume,
            findings);
      }
    }

    return new DerivedChipLine(
        submittedDetail,
        line,
        chipRollupCode,
        conversionFactor == null ? null : conversionFactor.chipVolumeConversionFactorId(),
        wholeLogIndicator,
        chipDestinationId,
        destinationDescription,
        invoiceNumber,
        volume,
        totalSales,
        convertedVolume,
        averageUnitPrice,
        findings.all());
  }

  /**
   * Provisional (D-09j): a unit with more than one factor in effect is a blocking error rather
   * than a review flag on the first factor found, because any one of them could store a wrong
   * converted volume and average unit price without anyone noticing.
   */
  private static ChipConversionFactor onlyConversionFactorOrNull(
      String unitOfMeasure, LocalDate referenceDate, ChipLineFacts facts, LineFindings findings) {
    if (isBlank(unitOfMeasure)) {
      findings.error(CHIP_UNIT_REQUIRED, "Unit of measure is required.");
      return null;
    }
    if (!facts.isUnitOfMeasureAllowedForChips(unitOfMeasure, referenceDate)) {
      findings.error(
          CHIP_UNIT_NOT_ALLOWED,
          clientMessage(
              "Unit of measure %s is not a chip unit of measure on %s.",
              unitOfMeasure,
              referenceDate));
      return null;
    }
    List<ChipConversionFactor> conversionFactors =
        List.copyOf(facts.findChipConversionFactors(unitOfMeasure, referenceDate));
    if (conversionFactors.isEmpty()) {
      findings.error(
          CHIP_UNIT_WITHOUT_CONVERSION_FACTOR,
          clientMessage(
              "Unit of measure %s has no chip conversion factor on %s, so the volume cannot be"
                  + " converted. Please contact the ministry.",
              unitOfMeasure,
              referenceDate));
      return null;
    }
    if (conversionFactors.size() > 1) {
      findings.error(
          CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS,
          clientMessage(
              "Unit of measure %s has more than one chip conversion factor on %s, so the volume"
                  + " cannot be converted reliably. Please contact the ministry to correct the"
                  + " conversion factors.",
              unitOfMeasure,
              referenceDate));
      return null;
    }
    return conversionFactors.get(0);
  }

  /**
   * A species alone must roll up to exactly one rollup species, so a missing or ambiguous rollup
   * is never stored as a guess. Giving both says which rollup is meant, provided the species rolls
   * up to it.
   */
  private static String chipRollupCodeOrNull(
      String species,
      String rollupSpecies,
      LocalDate referenceDate,
      ChipLineFacts facts,
      LineFindings findings) {
    boolean speciesGiven = !isBlank(species);
    boolean rollupSpeciesGiven = !isBlank(rollupSpecies);
    if (!speciesGiven && !rollupSpeciesGiven) {
      findings.error(
          CHIP_SPECIES_REQUIRED, "Species or rollup species is required. Give one or both.");
      return null;
    }
    boolean speciesValid = !speciesGiven || facts.isTreeSpeciesInEffect(species, referenceDate);
    if (!speciesValid) {
      findings.error(
          CHIP_SPECIES_INVALID,
          clientMessage(
              "Species %s is not a valid ISP species code on %s.", species, referenceDate));
    }
    boolean rollupSpeciesValid =
        !rollupSpeciesGiven || facts.isChipRollupInEffect(rollupSpecies, referenceDate);
    if (!rollupSpeciesValid) {
      findings.error(
          CHIP_ROLLUP_SPECIES_INVALID,
          clientMessage(
              "Rollup species %s is not a valid chip rollup species code on %s.",
              rollupSpecies,
              referenceDate));
      return null;
    }
    if (!speciesGiven || !speciesValid) {
      return rollupSpeciesGiven ? rollupSpecies : null;
    }

    Set<String> rollupCodesOfSpecies =
        new TreeSet<>(facts.findChipRollupCodesOfSpecies(species, referenceDate));
    if (rollupSpeciesGiven) {
      if (!rollupCodesOfSpecies.contains(rollupSpecies)) {
        findings.error(
            CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES,
            clientMessage(
                "Species %s does not roll up to rollup species %s on %s.",
                species,
                rollupSpecies,
                referenceDate));
      }
      return rollupSpecies;
    }
    if (rollupCodesOfSpecies.isEmpty()) {
      findings.error(
          CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES,
          clientMessage(
              "Species %s does not roll up to any chip rollup species on %s. Give the rollup"
                  + " species instead, or contact the ministry.",
              species,
              referenceDate));
      return null;
    }
    if (rollupCodesOfSpecies.size() > 1) {
      findings.error(
          CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES,
          clientMessage(
              "Species %s rolls up to more than one chip rollup species on %s (%s). Give the"
                  + " rollup species as well to say which.",
              species,
              referenceDate,
              String.join(", ", rollupCodesOfSpecies)));
      return null;
    }
    return rollupCodesOfSpecies.iterator().next();
  }

  private static String wholeLogIndicatorOrNull(String wholeLogIndicator, LineFindings findings) {
    if (wholeLogIndicator != null && WHOLE_LOG_INDICATORS.contains(wholeLogIndicator)) {
      return wholeLogIndicator;
    }
    findings.error(
        CHIP_WHOLE_LOG_INDICATOR_INVALID,
        "Whole log indicator must be Y (the chips are from whole logs) or N.");
    return null;
  }

  private static Long chipDestinationIdOrNull(
      String destinationCode,
      String destinationDescription,
      LocalDate referenceDate,
      ChipLineFacts facts,
      LineFindings findings) {
    Long chipDestinationId = null;
    if (isBlank(destinationCode)) {
      findings.error(CHIP_DESTINATION_REQUIRED, "Destination code is required.");
    } else {
      List<Long> chipDestinationIds =
          List.copyOf(facts.findChipDestinationIds(destinationCode, referenceDate));
      if (chipDestinationIds.isEmpty()) {
        findings.error(
            CHIP_DESTINATION_INVALID,
            clientMessage(
                "Destination code %s is not a valid chip destination on %s.",
                destinationCode,
                referenceDate));
      } else if (chipDestinationIds.size() > 1) {
        findings.error(
            CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE,
            clientMessage(
                "Destination code %s has more than one chip destination record on %s. Please"
                    + " contact the ministry to correct the destination records.",
                destinationCode,
                referenceDate));
      } else {
        chipDestinationId = chipDestinationIds.get(0);
        checkDestinationDescription(destinationCode, destinationDescription, findings);
      }
    }
    checkStoredLength(
        destinationDescription,
        DESTINATION_DESCRIPTION_MAX_BYTES,
        CHIP_DESTINATION_DESCRIPTION_TOO_LONG,
        "Destination description",
        findings);
    return chipDestinationId;
  }

  /**
   * A description says where chips went when no destination code fits, so {@code OTH} needs one
   * and staff review it. A description with any other destination may contradict the code.
   */
  private static void checkDestinationDescription(
      String destinationCode, String destinationDescription, LineFindings findings) {
    if (OTHER_DESTINATION_CODE.equals(destinationCode)) {
      if (destinationDescription == null) {
        findings.error(
            CHIP_DESTINATION_DESCRIPTION_REQUIRED,
            "Destination code is OTH (other), so a destination description is required.");
      } else {
        findings.flag(
            DESTINATION_OTHER_FLAG,
            "Destination is OTH (other). Please verify the destination description.");
      }
    } else if (destinationDescription != null) {
      findings.flag(
          DESCRIPTION_WITHOUT_OTHER_DESTINATION_FLAG,
          "A destination description was given, but the destination is not OTH (other). Please"
              + " verify.");
    }
  }

  private static BigDecimal storedVolumeOrNull(BigDecimal volume, LineFindings findings) {
    if (volume == null) {
      findings.error(CHIP_VOLUME_REQUIRED, "Volume is required.");
      return null;
    }
    if (volume.signum() < 0) {
      findings.flag(NEGATIVE_VOLUME_FLAG, "Volume is less than 0. Please verify.");
    }
    if (!fitsNumberColumn(volume, VOLUME_DECIMALS, LARGEST_VOLUME)) {
      findings.error(
          CHIP_VOLUME_OUT_OF_RANGE,
          "Volume must be between -9,999,999.999 and 9,999,999.999, with at most 3 decimals.");
      return null;
    }
    return volume.setScale(VOLUME_DECIMALS);
  }

  private static BigDecimal storedTotalSalesOrNull(BigDecimal amount, LineFindings findings) {
    if (amount == null) {
      findings.error(CHIP_AMOUNT_REQUIRED, "Amount is required.");
      return null;
    }
    if (amount.signum() < 0) {
      findings.flag(NEGATIVE_AMOUNT_FLAG, "Amount is less than 0. Please verify.");
    }
    if (!fitsNumberColumn(amount, MONEY_DECIMALS, LARGEST_MONEY_AMOUNT)) {
      findings.error(
          CHIP_AMOUNT_OUT_OF_RANGE,
          "Amount must be between -999,999,999.99 and 999,999,999.99, with at most 2 decimals.");
      return null;
    }
    return amount.setScale(MONEY_DECIMALS);
  }

  /**
   * Provisional (D-09h): a price equal to a limit is inside the range, and no range applies when
   * the zone, rollup species, whole-log indicator or average unit price is missing.
   *
   * The unrounded average unit price is compared, so a price stored as 200.00 is flagged when
   * it is really 200.002 and the maximum is 200.00. When more than one range is in effect, each
   * one can raise its flag, so overlapping ranges never hide a price from review.
   */
  private static void checkPriceRanges(
      List<ChipPriceRange> chipPriceRanges,
      BigDecimal totalSales,
      BigDecimal unroundedConvertedVolume,
      LineFindings findings) {
    boolean aboveRange = false;
    boolean belowRange = false;
    for (ChipPriceRange chipPriceRange : chipPriceRanges) {
      aboveRange |=
          compareAverageUnitPriceWith(
                  totalSales,
                  unroundedConvertedVolume,
                  chipPriceRange.maximumRatePerConvertedVolume())
              > 0;
      belowRange |=
          compareAverageUnitPriceWith(
                  totalSales,
                  unroundedConvertedVolume,
                  chipPriceRange.minimumRatePerConvertedVolume())
              < 0;
    }
    if (aboveRange) {
      findings.flag(
          AVERAGE_UNIT_PRICE_ABOVE_RANGE_FLAG,
          "The average unit price is above the expected range for this rollup species. Please"
              + " verify.");
    }
    if (belowRange) {
      findings.flag(
          AVERAGE_UNIT_PRICE_BELOW_RANGE_FLAG,
          "The average unit price is below the expected range for this rollup species. Please"
              + " verify.");
    }
  }

  /**
   * Compares total sales divided by the converted volume with a price, without rounding the
   * quotient: dividing both sides by a negative volume reverses the comparison.
   */
  private static int compareAverageUnitPriceWith(
      BigDecimal totalSales, BigDecimal unroundedConvertedVolume, BigDecimal pricePerVolume) {
    int comparison = totalSales.compareTo(pricePerVolume.multiply(unroundedConvertedVolume));
    return unroundedConvertedVolume.signum() > 0 ? comparison : -comparison;
  }

  private static boolean fitsNumberColumn(
      BigDecimal value, int columnDecimals, BigDecimal largestMagnitude) {
    return value.stripTrailingZeros().scale() <= columnDecimals
        && value.abs().compareTo(largestMagnitude) <= 0;
  }

  private static void checkStoredLength(
      String submittedText,
      int columnMaxBytes,
      String code,
      String fieldDescription,
      LineFindings findings) {
    if (submittedText == null) {
      return;
    }
    int utf8ByteCount = submittedText.getBytes(StandardCharsets.UTF_8).length;
    if (utf8ByteCount > columnMaxBytes) {
      findings.error(
          code,
          clientMessage(
              "%s is too long to store: it takes %,d bytes and the limit is %,d. Letters with"
                  + " accents and other characters outside plain English take 2 to 4 bytes each.",
              fieldDescription,
              utf8ByteCount,
              columnMaxBytes));
    }
  }

  private static boolean isBlank(String text) {
    return text == null || text.isBlank();
  }

  private static String blankToNull(String text) {
    return isBlank(text) ? null : text;
  }

  /** Formats numbers the same way whatever the server's locale. */
  private static String clientMessage(String template, Object... values) {
    return String.format(Locale.ROOT, template, values);
  }

  /** The findings for one line, in the order they are found. */
  private static final class LineFindings {

    private final SubmittedDetail submittedDetail;
    private final int xmlLineNumber;
    private final List<MillReportFinding> findings = new ArrayList<>();

    LineFindings(SubmittedDetail submittedDetail, int xmlLineNumber) {
      this.submittedDetail = submittedDetail;
      this.xmlLineNumber = xmlLineNumber;
    }

    void error(String code, String message) {
      findings.add(MillReportFinding.detailError(submittedDetail, xmlLineNumber, code, message));
    }

    void flag(String code, String message) {
      findings.add(MillReportFinding.detailFlag(submittedDetail, xmlLineNumber, code, message));
    }

    List<MillReportFinding> all() {
      return findings;
    }
  }
}
