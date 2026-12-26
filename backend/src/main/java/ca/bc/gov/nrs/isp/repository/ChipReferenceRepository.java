package ca.bc.gov.nrs.isp.repository;

import static ca.bc.gov.nrs.isp.repository.LumberReferenceRepository.inEffect;

import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The chip reference tables, read as they stand on one day, with the same in-effect rule as
 * {@link LumberReferenceRepository}. Codes are bound exactly as submitted. Lists hold every row in
 * effect: the chip rules decide what none or several mean. A failed query throws.
 */
@Repository
@Profile("oracle")
public class ChipReferenceRepository implements ChipLineFacts {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  public ChipReferenceRepository(NamedParameterJdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  /** Any tree species counts here, whether or not lumber may be reported for it. */
  @Override
  public boolean isTreeSpeciesInEffect(String speciesCode, LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.ISP_TREE_SPECIES s WHERE (s.ISP_SPECIES_CODE = :speciesCode"
                + " OR s.SCALE_SPECIES_CODE = :speciesCode) AND "
                + inEffect("s"),
            Map.of("speciesCode", speciesCode, "referenceDate", referenceDate))
        > 0;
  }

  @Override
  public boolean isChipRollupInEffect(String chipRollupCode, LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.ISP_CHIP_ROLLUP_CODE c "
                + "WHERE c.ISP_CHIP_ROLLUP_CODE = :chipRollupCode AND "
                + inEffect("c"),
            Map.of("chipRollupCode", chipRollupCode, "referenceDate", referenceDate))
        > 0;
  }

  /** The species, the link to the rollup and the rollup code must each be in effect. */
  @Override
  public Set<String> findChipRollupCodesOfSpecies(String speciesCode, LocalDate referenceDate) {
    return new LinkedHashSet<>(
        jdbcTemplate.queryForList(
            "SELECT DISTINCT r.ISP_CHIP_ROLLUP_CODE FROM THE.ISP_TREE_SPECIES s JOIN"
                + " THE.ISP_SPECIES_ROLLUP r ON r.ISP_TREE_SPECIES_ID = s.ISP_TREE_SPECIES_ID JOIN"
                + " THE.ISP_CHIP_ROLLUP_CODE c ON c.ISP_CHIP_ROLLUP_CODE = r.ISP_CHIP_ROLLUP_CODE"
                + " WHERE (s.ISP_SPECIES_CODE = :speciesCode OR s.SCALE_SPECIES_CODE ="
                + " :speciesCode) AND "
                + inEffect("s")
                + " AND "
                + inEffect("r")
                + " AND "
                + inEffect("c")
                + " ORDER BY r.ISP_CHIP_ROLLUP_CODE",
            Map.of("speciesCode", speciesCode, "referenceDate", referenceDate),
            String.class));
  }

  @Override
  public boolean isUnitOfMeasureAllowedForChips(String unitOfMeasure, LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.ISP_ALLOWABLE_VOLUME_UNIT u "
                + "WHERE u.ISP_ALLOWABLE_VOLUME_UNIT = :unitOfMeasure "
                + "AND u.ALLOW_CHIP_IND = 'Y' AND "
                + inEffect("u"),
            Map.of("unitOfMeasure", unitOfMeasure, "referenceDate", referenceDate))
        > 0;
  }

  @Override
  public List<ChipConversionFactor> findChipConversionFactors(
      String unitOfMeasure, LocalDate referenceDate) {
    return jdbcTemplate.query(
        "SELECT f.ISP_CHIP_VOL_CONV_FACTOR_ID, f.CONVERSION_FACTOR "
            + "FROM THE.ISP_CHIP_VOL_CONV_FACTOR f "
            + "WHERE f.ISP_ALLOWABLE_VOLUME_UNIT = :unitOfMeasure AND "
            + inEffect("f")
            + " ORDER BY f.ISP_CHIP_VOL_CONV_FACTOR_ID",
        Map.of("unitOfMeasure", unitOfMeasure, "referenceDate", referenceDate),
        (rs, rowNum) ->
            new ChipConversionFactor(
                rs.getString("ISP_CHIP_VOL_CONV_FACTOR_ID"),
                rs.getBigDecimal("CONVERSION_FACTOR")));
  }

  @Override
  public List<Long> findChipDestinationIds(String chipDestinationCode, LocalDate referenceDate) {
    return jdbcTemplate.queryForList(
        "SELECT d.CHIP_DESTINATION_ID FROM THE.CHIP_DESTINATION d "
            + "WHERE d.CHIP_DESTINATION_CODE = :chipDestinationCode AND "
            + inEffect("d")
            + " ORDER BY d.CHIP_DESTINATION_ID",
        Map.of("chipDestinationCode", chipDestinationCode, "referenceDate", referenceDate),
        Long.class);
  }

  @Override
  public List<ChipPriceRange> findChipPriceRanges(
      String sellPriceZoneCode,
      String chipRollupCode,
      String wholeLogIndicator,
      LocalDate referenceDate) {
    return jdbcTemplate.query(
        "SELECT r.MIN_RATE_PER_CONVERTED_VOLUME, r.MAX_RATE_PER_CONVERTED_VOLUME "
            + "FROM THE.ISP_UNIT_RATE_RANGE r "
            + "WHERE r.UNIT_RATE_RANGE_RECORD_TYPE = 'CHIP' "
            + "AND r.ISP_SELL_PRICE_ZONE_CODE = :sellPriceZoneCode "
            + "AND r.ISP_CHIP_ROLLUP_CODE = :chipRollupCode "
            + "AND r.WHOLE_LOG_IND = :wholeLogIndicator AND "
            + inEffect("r"),
        Map.of(
            "sellPriceZoneCode",
            sellPriceZoneCode,
            "chipRollupCode",
            chipRollupCode,
            "wholeLogIndicator",
            wholeLogIndicator,
            "referenceDate",
            referenceDate),
        (rs, rowNum) ->
            new ChipPriceRange(
                rs.getBigDecimal("MIN_RATE_PER_CONVERTED_VOLUME"),
                rs.getBigDecimal("MAX_RATE_PER_CONVERTED_VOLUME")));
  }

  private int count(String sql, Map<String, ?> parameters) {
    return jdbcTemplate.queryForObject(sql, parameters, Integer.class);
  }
}
