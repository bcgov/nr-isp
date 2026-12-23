package ca.bc.gov.nrs.isp.millreportvalidation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The stored reference data the chip line rules need. The rules never query the database
 * themselves; an implementation answers these questions for the day the rules pass in.
 *
 * Each method returns a definite answer or throws. A query that fails, for example because the
 * database is unavailable, must throw: answering "not valid", "no factor" or "no range" for a
 * failed query would reject the submitter's file, store a line without its conversion, or skip a
 * review flag, all because of a fault in the system. The chip rules never catch what these
 * methods throw, and a null answer fails as a {@link NullPointerException}.
 *
 * Codes are compared exactly as submitted, with no trimming and no change of case. Every method
 * takes the day the reference data must be in effect on, a date with no time or zone. A row is in
 * effect on that day when its effective date is on or before the day and its expiry date is on or
 * after it, both compared as dates, so a row expiring on that day still counts.
 */
public interface ChipLineFacts {

  /**
   * Whether a tree species has this code as its ISP species code or its scale species code on the
   * day. Any tree species counts, whether or not it is allowed for lumber.
   */
  boolean isTreeSpeciesInEffect(String speciesCode, LocalDate referenceDate);

  /** Whether this chip rollup species code is in effect on the day. */
  boolean isChipRollupInEffect(String chipRollupCode, LocalDate referenceDate);

  /**
   * The chip rollup species codes that a tree species with this code rolls up to on the day,
   * counting only rollup codes that are themselves in effect.
   *
   * @return each code once; empty when the species rolls up to none
   */
  Set<String> findChipRollupCodesOfSpecies(String speciesCode, LocalDate referenceDate);

  /** Whether chip volumes may be reported in this unit of measure on the day. */
  boolean isUnitOfMeasureAllowedForChips(String unitOfMeasure, LocalDate referenceDate);

  /**
   * Every chip conversion factor for this unit of measure in effect on the day. The rules decide
   * what to do when there is none or more than one, so return them all.
   */
  List<ChipConversionFactor> findChipConversionFactors(
      String unitOfMeasure, LocalDate referenceDate);

  /**
   * The {@code CHIP_DESTINATION_ID} of every chip destination with this code in effect on the day.
   * The rules decide what to do when there is none or more than one, so return them all.
   */
  List<Long> findChipDestinationIds(String chipDestinationCode, LocalDate referenceDate);

  /**
   * Every chip price range in effect on the day for the zone, the rollup species and whether the
   * chips are from whole logs.
   *
   * @param wholeLogIndicator {@code Y} or {@code N}
   */
  List<ChipPriceRange> findChipPriceRanges(
      String sellPriceZoneCode,
      String chipRollupCode,
      String wholeLogIndicator,
      LocalDate referenceDate);

  /**
   * One {@code ISP_CHIP_VOL_CONV_FACTOR} row.
   *
   * @param chipVolumeConversionFactorId {@code ISP_CHIP_VOL_CONV_FACTOR_ID}, stored on the line
   * @param conversionFactor {@code CONVERSION_FACTOR}, exactly as stored
   */
  record ChipConversionFactor(String chipVolumeConversionFactorId, BigDecimal conversionFactor) {

    public ChipConversionFactor {
      Objects.requireNonNull(chipVolumeConversionFactorId, "chipVolumeConversionFactorId");
      Objects.requireNonNull(conversionFactor, "conversionFactor");
      if (conversionFactor.signum() <= 0) {
        // Zero would hide the volume and price of every line; a negative factor would reverse them.
        throw new IllegalArgumentException(
            "Chip conversion factor " + chipVolumeConversionFactorId + " must be more than zero");
      }
    }
  }

  /**
   * One {@code ISP_UNIT_RATE_RANGE} row for chips: the average unit prices ministry staff expect.
   *
   * @param minimumRatePerConvertedVolume {@code MIN_RATE_PER_CONVERTED_VOLUME}
   * @param maximumRatePerConvertedVolume {@code MAX_RATE_PER_CONVERTED_VOLUME}
   */
  record ChipPriceRange(
      BigDecimal minimumRatePerConvertedVolume, BigDecimal maximumRatePerConvertedVolume) {

    public ChipPriceRange {
      Objects.requireNonNull(minimumRatePerConvertedVolume, "minimumRatePerConvertedVolume");
      Objects.requireNonNull(maximumRatePerConvertedVolume, "maximumRatePerConvertedVolume");
      if (minimumRatePerConvertedVolume.compareTo(maximumRatePerConvertedVolume) > 0) {
        throw new IllegalArgumentException("The minimum chip unit price exceeds the maximum");
      }
    }
  }
}
