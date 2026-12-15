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
 * <p>Codes are passed exactly as submitted, without trimming or changing case, and are compared
 * exactly. Blank codes are never passed.
 *
 * <p>Each method returns a definite answer or throws. A query that fails, for example because the
 * database is unavailable, must throw: answering "no such species" or "no price range" for a failed
 * query would reject a good line, or accept a line without the review it needs, because of a fault
 * in the system. Stored data that contradicts itself, such as two product rollups in effect for one
 * grade, must also throw. The lumber rules never catch what these methods throw, so the failure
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
   * @param lumberGradeCode the grade as submitted
   * @return the grade, or empty when no grade with this code is in effect
   */
  Optional<LumberGrade> findLumberGrade(String lumberGradeCode, LocalDate referenceDate);

  /**
   * Finds the ranges in effect for the average price of CLS lumber of one species and grade sold
   * from a selling price zone. There is normally one; when there are several, a price outside any
   * of them is flagged.
   *
   * @return the ranges, empty when none is set for this combination
   */
  List<LumberUnitPriceRange> findClsUnitPriceRanges(
      String sellPriceZoneCode,
      long ispTreeSpeciesId,
      String lumberGradeCode,
      LocalDate referenceDate);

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
   * A lumber grade in effect and its product rollup in effect. A grade that rolls up to only one
   * product always reports that product; otherwise the product follows from the size and length.
   *
   * @param randomLengthsRollupProductCode the product the grade rolls up to as random lengths, or
   *     null when it does not, or when the grade has no rollup in effect
   * @param studsRollupProductCode the product the grade rolls up to as studs, or null when it does
   *     not, or when the grade has no rollup in effect
   */
  record LumberGrade(String randomLengthsRollupProductCode, String studsRollupProductCode) {}

  /**
   * Expected average price per unit of converted volume, inclusive at both ends.
   *
   * @param minimumAverageUnitPrice lowest expected price
   * @param maximumAverageUnitPrice highest expected price
   */
  record LumberUnitPriceRange(
      BigDecimal minimumAverageUnitPrice, BigDecimal maximumAverageUnitPrice) {}
}
