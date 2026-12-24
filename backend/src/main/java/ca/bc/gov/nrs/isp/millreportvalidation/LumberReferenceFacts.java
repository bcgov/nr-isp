package ca.bc.gov.nrs.isp.millreportvalidation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The stored reference data the lumber rules need. The rules never query the database themselves;
 * an implementation answers these questions for one reference date, a calendar day with no time or
 * zone. A row is in effect on that day when its effective date is on or before it and its expiry
 * date is on or after it, comparing days only.
 *
 * Codes are passed exactly as submitted, without trimming or changing case, and are compared
 * exactly. Blank codes are never passed.
 *
 * Each method returns a definite answer or throws. A query that fails, for example because the
 * database is unavailable, must throw: answering "no such species" or "no price range" for a failed
 * query would reject a good line, or accept a line without the review it needs, because of a fault
 * in the system. Stored data that contradicts itself, such as two product rollups for one grade,
 * must also throw. The lumber rules never catch what these methods throw, so the failure
 * reaches the caller as a system failure and not as a finding.
 */
public interface LumberReferenceFacts {

  /**
   * Finds the tree species whose ISP species code or scale species code is the given code.
   *
   * @param speciesCode the species as submitted
   * @return whether the code names a species in effect, and whether lumber may be reported for it
   */
  LumberSpecies findLumberSpecies(String speciesCode, LocalDate referenceDate);

  /**
   * Finds a lumber grade in effect and the products it rolls up to.
   *
   * Provisional, pending business confirmation: the grade's own dates decide whether it is in
   * effect, and its product rollup applies whatever dates the rollup row carries. A rollup row
   * dated in the future still decides the product, because ignoring it would change the product
   * silently. A grade with more than one rollup row contradicts itself, so the method throws and
   * never picks one. The alternative is to use only a rollup row in effect on the reference date.
   *
   * @param lumberGradeCode the grade as submitted
   * @return the grade, or empty when no grade with this code is in effect
   */
  Optional<LumberGrade> findLumberGrade(String lumberGradeCode, LocalDate referenceDate);

  /** Whether the derived non-CLS product NC is in effect in LUMBER_PRODUCT_CODE. */
  boolean isNonClsLumberProductInEffect(LocalDate referenceDate);

  /**
   * Whether non-CLS lumber may be reported in this volume unit.
   *
   * @param volumeUnitOfMeasure the unit as submitted
   */
  boolean isVolumeUnitAllowedForNonClsLumber(String volumeUnitOfMeasure, LocalDate referenceDate);

  /**
   * Whether a lumber finish type is in effect.
   *
   * @param lumberFinishTypeCode the finish as submitted
   */
  boolean isLumberFinishTypeInEffect(String lumberFinishTypeCode, LocalDate referenceDate);

  /**
   * Finds every conversion factor in effect for non-CLS lumber of this volume unit and finish
   * whose thickness and width ranges include the given size. A range limit that is not set leaves
   * that side open; set limits are inclusive.
   *
   * @param thickness thickness in whole millimetres
   * @param width width in whole millimetres
   * @return the matching factors, in any order; empty when none matches
   */
  List<LumberConversionFactor> findNonClsConversionFactors(
      String volumeUnitOfMeasure,
      String lumberFinishTypeCode,
      int thickness,
      int width,
      LocalDate referenceDate);

  /**
   * Finds the ranges in effect for the average price of CLS lumber of one species and grade sold
   * from a selling price zone. A price below any minimum or at or above any maximum is flagged.
   *
   * @return the ranges, empty when none is set for this combination
   */
  List<LumberUnitPriceRange> findClsUnitPriceRanges(
      String sellPriceZoneCode,
      long ispTreeSpeciesId,
      String lumberGradeCode,
      LocalDate referenceDate);

  /**
   * Finds the ranges in effect for the average price of non-CLS lumber of one species sold from a
   * selling price zone. A price below any minimum or above any maximum is flagged.
   *
   * @return the ranges, empty when none is set for this combination
   */
  List<LumberUnitPriceRange> findNonClsUnitPriceRanges(
      String sellPriceZoneCode, long ispTreeSpeciesId, LocalDate referenceDate);

  /** What a species code names on the reference date. */
  sealed interface LumberSpecies {

    /**
     * Exactly one species in effect has this code, and lumber may be reported for it.
     *
     * @param ispTreeSpeciesId the {@code ISP_TREE_SPECIES_ID} stored on the line
     */
    record AllowedForLumber(long ispTreeSpeciesId) implements LumberSpecies {}

    /** A species in effect has this code, but lumber may not be reported for it. */
    record NotAllowedForLumber() implements LumberSpecies {}

    /** No species in effect has this code. */
    record NotInEffect() implements LumberSpecies {}
  }

  /**
   * A lumber grade in effect and its product rollup. A grade that rolls up to only one product
   * always reports that product; otherwise the product follows from the size and length.
   *
   * @param randomLengthsRollupProductCode the product the grade rolls up to as random lengths, or
   *     null when it does not, or when the grade has no rollup
   * @param studsRollupProductCode the product the grade rolls up to as studs, or null when it does
   *     not, or when the grade has no rollup
   */
  record LumberGrade(String randomLengthsRollupProductCode, String studsRollupProductCode) {}

  /**
   * How a non-CLS volume converts to thousand board feet.
   *
   * @param ispLumberVolConvFactorId the volume code stored on the line
   * @param conversionFactor what the submitted volume is multiplied by
   */
  record LumberConversionFactor(String ispLumberVolConvFactorId, BigDecimal conversionFactor) {

    public LumberConversionFactor {
      if (conversionFactor.signum() <= 0) {
        // Zero would hide the volume and price of every line; a negative factor would reverse them.
        throw new IllegalArgumentException(
            "Lumber conversion factor " + ispLumberVolConvFactorId + " must be more than zero");
      }
    }
  }

  /** Ministry limits for the average price per unit of converted volume. */
  record LumberUnitPriceRange(
      BigDecimal minimumAverageUnitPrice, BigDecimal maximumAverageUnitPrice) {

    public LumberUnitPriceRange {
      if (minimumAverageUnitPrice.compareTo(maximumAverageUnitPrice) > 0) {
        throw new IllegalArgumentException("The minimum lumber unit price exceeds the maximum");
      }
    }
  }
}
