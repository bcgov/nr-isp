package ca.bc.gov.nrs.isp.repository;

import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The lumber reference tables, read as they stand on one day. A row is in effect on the day when
 * its effective date is on or before it and its expiry date is on or after it. {@code TRUNC} drops
 * any time of day a row holds, so a row expiring at 00:00 on the day still counts, as for mills.
 *
 * Codes are bound exactly as submitted. A failed query throws, and so does stored data that names
 * more than one answer where the rules need one; neither is ever read as "not found".
 */
@Repository
@Profile("oracle")
public class LumberReferenceRepository implements LumberReferenceFacts {

  private final NamedParameterJdbcTemplate jdbcTemplate;

  public LumberReferenceRepository(NamedParameterJdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  /**
   * A code may match a species by its ISP code or its scale code. Several species allowed for
   * lumber under one code would store an arbitrary species ID, so that throws.
   */
  @Override
  public LumberSpecies findLumberSpecies(String speciesCode, LocalDate referenceDate) {
    List<SpeciesRow> species =
        jdbcTemplate.query(
            "SELECT s.ISP_TREE_SPECIES_ID, s.ALLOWABLE_LUMBER_SPECIES_IND FROM THE.ISP_TREE_SPECIES"
                + " s WHERE (s.ISP_SPECIES_CODE = :speciesCode OR s.SCALE_SPECIES_CODE ="
                + " :speciesCode) AND "
                + inEffect("s"),
            Map.of("speciesCode", speciesCode, "referenceDate", referenceDate),
            (rs, rowNum) ->
                new SpeciesRow(
                    rs.getLong("ISP_TREE_SPECIES_ID"),
                    "Y".equals(rs.getString("ALLOWABLE_LUMBER_SPECIES_IND"))));
    if (species.isEmpty()) {
      return new LumberSpecies.NotInEffect();
    }
    List<Long> allowedForLumber =
        species.stream().filter(SpeciesRow::allowedForLumber).map(SpeciesRow::id).toList();
    if (allowedForLumber.size() > 1) {
      throw new IncorrectResultSizeDataAccessException(
          "A species code names more than one species allowed for lumber",
          1,
          allowedForLumber.size());
    }
    return allowedForLumber.isEmpty()
        ? new LumberSpecies.NotAllowedForLumber()
        : new LumberSpecies.AllowedForLumber(allowedForLumber.getFirst());
  }

  /**
   * Provisional, pending business confirmation: only the grade's own dates are read. The rollup
   * row's dates are not, because a rollup dated in the future would otherwise change products
   * without anyone noticing. Two rollup rows for one grade throw.
   */
  @Override
  public Optional<LumberGrade> findLumberGrade(String lumberGradeCode, LocalDate referenceDate) {
    List<LumberGrade> grades =
        jdbcTemplate.query(
            "SELECT r.ISP_LUMBER_ROLLUP_BY_R_CODE, r.ISP_LUMBER_ROLLUP_BY_S_CODE "
                + "FROM THE.LUMBER_GRADE_CODE g "
                + "LEFT JOIN THE.ISP_LUMBER_GRADE_PRD_ROLLUP r "
                + "ON r.LUMBER_GRADE_CODE = g.LUMBER_GRADE_CODE "
                + "WHERE g.LUMBER_GRADE_CODE = :lumberGradeCode AND "
                + inEffect("g"),
            Map.of("lumberGradeCode", lumberGradeCode, "referenceDate", referenceDate),
            (rs, rowNum) ->
                new LumberGrade(
                    rs.getString("ISP_LUMBER_ROLLUP_BY_R_CODE"),
                    rs.getString("ISP_LUMBER_ROLLUP_BY_S_CODE")));
    if (grades.size() > 1) {
      throw new IncorrectResultSizeDataAccessException(
          "A lumber grade has more than one product rollup", 1, grades.size());
    }
    return grades.stream().findFirst();
  }

  @Override
  public boolean isNonClsLumberProductInEffect(LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.LUMBER_PRODUCT_CODE p "
                + "WHERE p.LUMBER_PRODUCT_CODE = 'NC' AND "
                + inEffect("p"),
            Map.of("referenceDate", referenceDate))
        > 0;
  }

  @Override
  public boolean isVolumeUnitAllowedForNonClsLumber(
      String volumeUnitOfMeasure, LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.ISP_ALLOWABLE_VOLUME_UNIT u "
                + "WHERE u.ISP_ALLOWABLE_VOLUME_UNIT = :volumeUnitOfMeasure "
                + "AND u.ALLOW_NON_CLS_IND = 'Y' AND "
                + inEffect("u"),
            Map.of("volumeUnitOfMeasure", volumeUnitOfMeasure, "referenceDate", referenceDate))
        > 0;
  }

  @Override
  public boolean isLumberFinishTypeInEffect(String lumberFinishTypeCode, LocalDate referenceDate) {
    return count(
            "SELECT COUNT(*) FROM THE.LUMBER_FINISH_TYPE_CODE f "
                + "WHERE f.LUMBER_FINISH_TYPE_CODE = :lumberFinishTypeCode AND "
                + inEffect("f"),
            Map.of("lumberFinishTypeCode", lumberFinishTypeCode, "referenceDate", referenceDate))
        > 0;
  }

  /** Every match: the rules decide what none or several mean. */
  @Override
  public List<LumberConversionFactor> findNonClsConversionFactors(
      String volumeUnitOfMeasure,
      String lumberFinishTypeCode,
      int thickness,
      int width,
      LocalDate referenceDate) {
    return jdbcTemplate.query(
        "SELECT f.ISP_LUMBER_VOL_CONV_FACTOR_ID, f.CONVERSION_FACTOR "
            + "FROM THE.ISP_LUMBER_VOL_CONV_FACTOR f "
            + "WHERE f.ISP_ALLOWABLE_VOLUME_UNIT = :volumeUnitOfMeasure "
            + "AND f.LUMBER_FINISH_TYPE_CODE = :lumberFinishTypeCode "
            + "AND (f.MIN_THICKNESS IS NULL OR f.MIN_THICKNESS <= :thickness) "
            + "AND (f.MAX_THICKNESS IS NULL OR f.MAX_THICKNESS >= :thickness) "
            + "AND (f.MIN_WIDTH IS NULL OR f.MIN_WIDTH <= :width) "
            + "AND (f.MAX_WIDTH IS NULL OR f.MAX_WIDTH >= :width) "
            + "AND "
            + inEffect("f")
            + " ORDER BY f.ISP_LUMBER_VOL_CONV_FACTOR_ID",
        Map.of(
            "volumeUnitOfMeasure",
            volumeUnitOfMeasure,
            "lumberFinishTypeCode",
            lumberFinishTypeCode,
            "thickness",
            thickness,
            "width",
            width,
            "referenceDate",
            referenceDate),
        (rs, rowNum) ->
            new LumberConversionFactor(
                rs.getString("ISP_LUMBER_VOL_CONV_FACTOR_ID"),
                rs.getBigDecimal("CONVERSION_FACTOR")));
  }

  @Override
  public List<LumberUnitPriceRange> findClsUnitPriceRanges(
      String sellPriceZoneCode,
      long ispTreeSpeciesId,
      String lumberGradeCode,
      LocalDate referenceDate) {
    return jdbcTemplate.query(
        "SELECT r.MIN_RATE_PER_CONVERTED_VOLUME, r.MAX_RATE_PER_CONVERTED_VOLUME "
            + "FROM THE.ISP_UNIT_RATE_RANGE r "
            + "WHERE r.UNIT_RATE_RANGE_RECORD_TYPE = 'CLS' "
            + "AND r.ISP_SELL_PRICE_ZONE_CODE = :sellPriceZoneCode "
            + "AND r.ISP_TREE_SPECIES_ID = :ispTreeSpeciesId "
            + "AND r.LUMBER_GRADE_CODE = :lumberGradeCode AND "
            + inEffect("r"),
        Map.of(
            "sellPriceZoneCode",
            sellPriceZoneCode,
            "ispTreeSpeciesId",
            ispTreeSpeciesId,
            "lumberGradeCode",
            lumberGradeCode,
            "referenceDate",
            referenceDate),
        (rs, rowNum) -> unitPriceRange(rs));
  }

  /** Non-CLS ranges are set per zone and species only; no grade narrows them. */
  @Override
  public List<LumberUnitPriceRange> findNonClsUnitPriceRanges(
      String sellPriceZoneCode, long ispTreeSpeciesId, LocalDate referenceDate) {
    return jdbcTemplate.query(
        "SELECT r.MIN_RATE_PER_CONVERTED_VOLUME, r.MAX_RATE_PER_CONVERTED_VOLUME "
            + "FROM THE.ISP_UNIT_RATE_RANGE r "
            + "WHERE r.UNIT_RATE_RANGE_RECORD_TYPE = 'NCLS' "
            + "AND r.ISP_SELL_PRICE_ZONE_CODE = :sellPriceZoneCode "
            + "AND r.ISP_TREE_SPECIES_ID = :ispTreeSpeciesId AND "
            + inEffect("r"),
        Map.of(
            "sellPriceZoneCode",
            sellPriceZoneCode,
            "ispTreeSpeciesId",
            ispTreeSpeciesId,
            "referenceDate",
            referenceDate),
        (rs, rowNum) -> unitPriceRange(rs));
  }

  /** The condition that a row of the given alias is in effect on {@code :referenceDate}. */
  static String inEffect(String alias) {
    return "TRUNC("
        + alias
        + ".EFFECTIVE_DATE) <= :referenceDate AND TRUNC("
        + alias
        + ".EXPIRY_DATE) >= :referenceDate";
  }

  private int count(String sql, Map<String, ?> parameters) {
    return jdbcTemplate.queryForObject(sql, parameters, Integer.class);
  }

  private static LumberUnitPriceRange unitPriceRange(ResultSet rs) throws SQLException {
    return new LumberUnitPriceRange(
        rs.getBigDecimal("MIN_RATE_PER_CONVERTED_VOLUME"),
        rs.getBigDecimal("MAX_RATE_PER_CONVERTED_VOLUME"));
  }

  private record SpeciesRow(long id, boolean allowedForLumber) {}
}
