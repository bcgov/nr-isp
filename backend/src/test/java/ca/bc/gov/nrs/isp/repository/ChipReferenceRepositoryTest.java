package ca.bc.gov.nrs.isp.repository;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipPriceRange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The chip reference queries against H2 in Oracle mode. */
class ChipReferenceRepositoryTest {

  private static final LocalDate DAY = LocalDate.of(2026, 10, 31);

  private OracleModeDatabase database;
  private ChipReferenceRepository repository;

  @BeforeEach
  void setUp() {
    database = new OracleModeDatabase();
    repository = new ChipReferenceRepository(database.jdbc);
  }

  @AfterEach
  void tearDown() {
    database.close();
  }

  private void insert(String sql) {
    database.jdbc.update(sql, Map.of());
  }

  @Test
  void anyTreeSpeciesInEffectCountsForChipsWhetherOrNotLumberMayBeReported() {
    insert(
        "INSERT INTO THE.ISP_TREE_SPECIES VALUES "
            + "(1, 'N', 'AL', 'AX', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_TREE_SPECIES VALUES "
            + "(2, 'Y', 'OL', NULL, DATE '2000-01-01', DATE '2026-10-30')");

    assertThat(repository.isTreeSpeciesInEffect("AL", DAY)).isTrue();
    assertThat(repository.isTreeSpeciesInEffect("AX", DAY)).isTrue();
    assertThat(repository.isTreeSpeciesInEffect("OL", DAY)).isFalse();
    assertThat(repository.isTreeSpeciesInEffect("al", DAY)).isFalse();
  }

  /** The species, its link to the rollup and the rollup code must each be in effect. */
  @Test
  void findsTheRollupsASpeciesRollsUpToOnTheDay() {
    insert(
        "INSERT INTO THE.ISP_TREE_SPECIES VALUES "
            + "(1, 'Y', 'SP', NULL, DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_ROLLUP_CODE VALUES ('SPF', DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_ROLLUP_CODE VALUES ('CON', DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_ROLLUP_CODE VALUES ('OLD', DATE '2000-01-01', DATE"
            + " '2020-12-31')");
    insert(
        "INSERT INTO THE.ISP_SPECIES_ROLLUP VALUES ('SPF', 1, DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_SPECIES_ROLLUP VALUES ('SPF', 1, DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_SPECIES_ROLLUP VALUES ('CON', 1, DATE '2000-01-01', DATE"
            + " '2026-10-30')");
    insert(
        "INSERT INTO THE.ISP_SPECIES_ROLLUP VALUES ('OLD', 1, DATE '2000-01-01', DATE"
            + " '9999-12-31')");

    assertThat(repository.findChipRollupCodesOfSpecies("SP", DAY)).containsExactly("SPF");
    assertThat(repository.isChipRollupInEffect("SPF", DAY)).isTrue();
    assertThat(repository.isChipRollupInEffect("OLD", DAY)).isFalse();
  }

  @Test
  void findsChipUnitsFactorsAndDestinationsInEffect() {
    insert(
        "INSERT INTO THE.ISP_ALLOWABLE_VOLUME_UNIT VALUES "
            + "('BDT', 'N', 'Y', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_ALLOWABLE_VOLUME_UNIT VALUES "
            + "('MBM', 'Y', 'N', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_VOL_CONV_FACTOR VALUES "
            + "('CB', 'BDT', 1.0000000, DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_VOL_CONV_FACTOR VALUES "
            + "('CA', 'BDT', 0.9190000, DATE '2026-10-31', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_CHIP_VOL_CONV_FACTOR VALUES "
            + "('CX', 'BDT', 2.0000000, DATE '2000-01-01', DATE '2026-10-30')");
    insert(
        "INSERT INTO THE.CHIP_DESTINATION VALUES (10, 'PGPP', DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.CHIP_DESTINATION VALUES (11, 'PGPP', DATE '2020-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.CHIP_DESTINATION VALUES (12, 'OTH', DATE '2000-01-01', DATE"
            + " '2026-10-30')");

    assertThat(repository.isUnitOfMeasureAllowedForChips("BDT", DAY)).isTrue();
    assertThat(repository.isUnitOfMeasureAllowedForChips("MBM", DAY)).isFalse();
    assertThat(repository.findChipConversionFactors("BDT", DAY))
        .containsExactly(
            new ChipConversionFactor("CA", new BigDecimal("0.9190000")),
            new ChipConversionFactor("CB", new BigDecimal("1.0000000")));
    assertThat(repository.findChipDestinationIds("PGPP", DAY)).containsExactly(10L, 11L);
    assertThat(repository.findChipDestinationIds("OTH", DAY)).isEmpty();
  }

  @Test
  void findsPriceRangesForTheZoneRollupAndWholeLogIndicator() {
    insert(
        "INSERT INTO THE.ISP_UNIT_RATE_RANGE (ISP_UNIT_RATE_RANGE_ID, UNIT_RATE_RANGE_RECORD_TYPE,"
            + " ISP_SELL_PRICE_ZONE_CODE, MIN_RATE_PER_CONVERTED_VOLUME,"
            + " MAX_RATE_PER_CONVERTED_VOLUME, WHOLE_LOG_IND, ISP_CHIP_ROLLUP_CODE,"
            + " EFFECTIVE_DATE, EXPIRY_DATE) VALUES"
            + " (1, 'CHIP', 'Z1', 50.00, 150.00, 'N', 'SPF', DATE '2000-01-01', DATE '9999-12-31'),"
            + " (2, 'CHIP', 'Z1', 60.00, 160.00, 'Y', 'SPF', DATE '2000-01-01', DATE '9999-12-31'),"
            + " (3, 'CHIP', 'Z2', 1.00, 2.00, 'N', 'SPF', DATE '2000-01-01', DATE '9999-12-31'),"
            + " (4, 'CHIP', 'Z1', 1.00, 2.00, 'N', 'SPF', DATE '2000-01-01', DATE '2026-10-30')");

    assertThat(repository.findChipPriceRanges("Z1", "SPF", "N", DAY))
        .containsExactly(new ChipPriceRange(new BigDecimal("50.00"), new BigDecimal("150.00")));
    assertThat(repository.findChipPriceRanges("Z1", "SPF", "Y", DAY))
        .containsExactly(new ChipPriceRange(new BigDecimal("60.00"), new BigDecimal("160.00")));
    assertThat(repository.findChipPriceRanges("Z1", "CON", "N", DAY)).isEmpty();
  }
}
