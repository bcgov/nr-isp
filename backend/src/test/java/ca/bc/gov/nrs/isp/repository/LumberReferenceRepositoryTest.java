package ca.bc.gov.nrs.isp.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberGrade;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberSpecies;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberUnitPriceRange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.IncorrectResultSizeDataAccessException;

/**
 * The lumber reference queries against H2 in Oracle mode: which rows are in effect on the day, and
 * which stored data is refused rather than guessed at.
 */
class LumberReferenceRepositoryTest {

  private static final LocalDate DAY = LocalDate.of(2026, 10, 31);

  private OracleModeDatabase database;
  private LumberReferenceRepository repository;

  @BeforeEach
  void setUp() {
    database = new OracleModeDatabase();
    repository = new LumberReferenceRepository(database.jdbc);
  }

  @AfterEach
  void tearDown() {
    database.close();
  }

  private void insert(String sql) {
    database.jdbc.update(sql, Map.of());
  }

  private void insertSpecies(
      long id,
      String allowedForLumber,
      String ispCode,
      String scaleCode,
      String effective,
      String expiry) {
    insert(
        "INSERT INTO THE.ISP_TREE_SPECIES VALUES (%d, '%s', %s, %s, %s, %s)"
            .formatted(
                id, allowedForLumber, quoted(ispCode), quoted(scaleCode), effective, expiry));
  }

  private static String quoted(String code) {
    return code == null ? "NULL" : "'" + code + "'";
  }

  @Test
  void findsALumberSpeciesByItsIspCodeOrItsScaleCode() {
    insertSpecies(1, "Y", "SP", "SX", "DATE '2000-01-01'", "DATE '9999-12-31'");
    insertSpecies(2, "N", "AL", null, "DATE '2000-01-01'", "DATE '9999-12-31'");

    assertThat(repository.findLumberSpecies("SP", DAY))
        .isEqualTo(new LumberSpecies.AllowedForLumber(1));
    assertThat(repository.findLumberSpecies("SX", DAY))
        .isEqualTo(new LumberSpecies.AllowedForLumber(1));
    assertThat(repository.findLumberSpecies("AL", DAY))
        .isEqualTo(new LumberSpecies.NotAllowedForLumber());
    assertThat(repository.findLumberSpecies("QQ", DAY)).isEqualTo(new LumberSpecies.NotInEffect());
    assertThat(repository.findLumberSpecies("sp", DAY)).isEqualTo(new LumberSpecies.NotInEffect());
  }

  /** Both ends of a row's period count, whatever time of day the row holds. */
  @Test
  void aRowIsInEffectFromItsEffectiveDayToItsExpiryDayInclusive() {
    insertSpecies(1, "Y", "S1", null, "TIMESTAMP '2026-10-31 23:59:00'", "DATE '9999-12-31'");
    insertSpecies(2, "Y", "S2", null, "DATE '2000-01-01'", "TIMESTAMP '2026-10-31 00:00:00'");
    insertSpecies(3, "Y", "S3", null, "DATE '2026-11-01'", "DATE '9999-12-31'");
    insertSpecies(4, "Y", "S4", null, "DATE '2000-01-01'", "TIMESTAMP '2026-10-30 23:59:59'");

    assertThat(repository.findLumberSpecies("S1", DAY))
        .isEqualTo(new LumberSpecies.AllowedForLumber(1));
    assertThat(repository.findLumberSpecies("S2", DAY))
        .isEqualTo(new LumberSpecies.AllowedForLumber(2));
    assertThat(repository.findLumberSpecies("S3", DAY)).isEqualTo(new LumberSpecies.NotInEffect());
    assertThat(repository.findLumberSpecies("S4", DAY)).isEqualTo(new LumberSpecies.NotInEffect());
  }

  @Test
  void refusesToPickBetweenTwoLumberSpeciesWithOneCode() {
    insertSpecies(1, "Y", "SP", null, "DATE '2000-01-01'", "DATE '9999-12-31'");
    insertSpecies(2, "Y", "PL", "SP", "DATE '2000-01-01'", "DATE '9999-12-31'");

    assertThatThrownBy(() -> repository.findLumberSpecies("SP", DAY))
        .isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }

  @Test
  void findsAGradeWithItsRollupWhateverTheRollupsOwnDates() {
    insert("INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('2B', DATE '2000-01-01', DATE '9999-12-31')");
    insert("INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('ST', DATE '2000-01-01', DATE '9999-12-31')");
    insert("INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('OT', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('OLD', DATE '2000-01-01', DATE '2020-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_GRADE_PRD_ROLLUP VALUES "
            + "(1, '2B', 'R', 'S', DATE '2104-03-21', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_GRADE_PRD_ROLLUP VALUES "
            + "(2, 'ST', NULL, 'S', DATE '2000-01-01', DATE '2001-01-01')");

    assertThat(repository.findLumberGrade("2B", DAY)).contains(new LumberGrade("R", "S"));
    assertThat(repository.findLumberGrade("ST", DAY)).contains(new LumberGrade(null, "S"));
    assertThat(repository.findLumberGrade("OT", DAY)).contains(new LumberGrade(null, null));
    assertThat(repository.findLumberGrade("OLD", DAY)).isEmpty();
    assertThat(repository.findLumberGrade("QQ", DAY)).isEmpty();
  }

  @Test
  void refusesAGradeWithTwoRollups() {
    insert("INSERT INTO THE.LUMBER_GRADE_CODE VALUES ('2B', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_GRADE_PRD_ROLLUP VALUES "
            + "(1, '2B', 'R', 'S', DATE '2000-01-01', DATE '2010-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_GRADE_PRD_ROLLUP VALUES "
            + "(2, '2B', 'R', NULL, DATE '2011-01-01', DATE '9999-12-31')");

    assertThatThrownBy(() -> repository.findLumberGrade("2B", DAY))
        .isInstanceOf(IncorrectResultSizeDataAccessException.class);
  }

  @Test
  void nonClsNeedsItsOwnProductCodeInEffectOnTheReferenceDay() {
    insert("INSERT INTO THE.LUMBER_PRODUCT_CODE VALUES ('R', DATE '2000-01-01', DATE '9999-12-31')");
    assertThat(repository.isNonClsLumberProductInEffect(DAY)).isFalse();

    insert("INSERT INTO THE.LUMBER_PRODUCT_CODE VALUES ('NC', DATE '2026-10-01', DATE '2026-10-31')");
    assertThat(repository.isNonClsLumberProductInEffect(DAY.minusMonths(1))).isFalse();
    assertThat(repository.isNonClsLumberProductInEffect(DAY.withDayOfMonth(1))).isTrue();
    assertThat(repository.isNonClsLumberProductInEffect(DAY)).isTrue();
    assertThat(repository.isNonClsLumberProductInEffect(DAY.plusDays(1))).isFalse();
  }

  @Test
  void knowsWhichVolumeUnitsAndFinishesAreInEffect() {
    insert(
        "INSERT INTO THE.ISP_ALLOWABLE_VOLUME_UNIT VALUES "
            + "('MBM', 'Y', 'N', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_ALLOWABLE_VOLUME_UNIT VALUES "
            + "('BDT', 'N', 'Y', DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.LUMBER_FINISH_TYPE_CODE VALUES ('D', DATE '2000-01-01', DATE"
            + " '9999-12-31')");
    insert(
        "INSERT INTO THE.LUMBER_FINISH_TYPE_CODE VALUES ('R', DATE '2000-01-01', DATE"
            + " '2026-10-30')");

    assertThat(repository.isVolumeUnitAllowedForNonClsLumber("MBM", DAY)).isTrue();
    assertThat(repository.isVolumeUnitAllowedForNonClsLumber("BDT", DAY)).isFalse();
    assertThat(repository.isVolumeUnitAllowedForNonClsLumber("M3", DAY)).isFalse();
    assertThat(repository.isLumberFinishTypeInEffect("D", DAY)).isTrue();
    assertThat(repository.isLumberFinishTypeInEffect("R", DAY)).isFalse();
  }

  /** Limits are inclusive, a missing limit leaves that side open, and every match comes back. */
  @Test
  void findsEveryConversionFactorWhoseSizeRangeHoldsTheLine() {
    insert(
        "INSERT INTO THE.ISP_LUMBER_VOL_CONV_FACTOR VALUES ('3E', 'MBM', 'D', 0.8950000, 38, 38,"
            + " 89, 89, DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_VOL_CONV_FACTOR VALUES ('0S', 'MBM', 'D', 0.9000000, NULL, 50,"
            + " NULL, NULL, DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_VOL_CONV_FACTOR VALUES ('4E', 'MBM', 'D', 0.8000000, 39, NULL,"
            + " NULL, NULL, DATE '2000-01-01', DATE '9999-12-31')");
    insert(
        "INSERT INTO THE.ISP_LUMBER_VOL_CONV_FACTOR VALUES ('0M', 'MBM', NULL, 1.0000000, NULL,"
            + " NULL, NULL, NULL, DATE '2000-01-01', DATE '9999-12-31')");

    assertThat(repository.findNonClsConversionFactors("MBM", "D", 38, 89, DAY))
        .containsExactly(
            new LumberConversionFactor("0S", new BigDecimal("0.9000000")),
            new LumberConversionFactor("3E", new BigDecimal("0.8950000")));
    assertThat(repository.findNonClsConversionFactors("MBM", "D", 38, 90, DAY))
        .extracting(LumberConversionFactor::ispLumberVolConvFactorId)
        .containsExactly("0S");
    assertThat(repository.findNonClsConversionFactors("MBM", "D", 60, 90, DAY))
        .extracting(LumberConversionFactor::ispLumberVolConvFactorId)
        .containsExactly("4E");
  }

  @Test
  void findsPriceRangesForTheZoneSpeciesAndForClsTheGrade() {
    insert(
        "INSERT INTO THE.ISP_UNIT_RATE_RANGE (ISP_UNIT_RATE_RANGE_ID, UNIT_RATE_RANGE_RECORD_TYPE,"
            + " ISP_SELL_PRICE_ZONE_CODE, MIN_RATE_PER_CONVERTED_VOLUME,"
            + " MAX_RATE_PER_CONVERTED_VOLUME, LUMBER_GRADE_CODE, ISP_TREE_SPECIES_ID,"
            + " EFFECTIVE_DATE, EXPIRY_DATE) VALUES"
            + " (1, 'CLS', 'Z1', 300.00, 1000.00, '2B', 1, DATE '2000-01-01', DATE '9999-12-31'),"
            + " (2, 'CLS', 'Z2', 1.00, 2.00, '2B', 1, DATE '2000-01-01', DATE '9999-12-31'),"
            + " (3, 'CLS', 'Z1', 1.00, 2.00, 'ST', 1, DATE '2000-01-01', DATE '9999-12-31'),"
            + " (4, 'NCLS', 'Z1', 250.00, 900.00, NULL, 1, DATE '2000-01-01', DATE '9999-12-31'),"
            + " (5, 'NCLS', 'Z1', 1.00, 2.00, NULL, 1, DATE '2000-01-01', DATE '2026-10-30')");

    assertThat(repository.findClsUnitPriceRanges("Z1", 1, "2B", DAY))
        .containsExactly(
            new LumberUnitPriceRange(new BigDecimal("300.00"), new BigDecimal("1000.00")));
    assertThat(repository.findNonClsUnitPriceRanges("Z1", 1, DAY))
        .containsExactly(
            new LumberUnitPriceRange(new BigDecimal("250.00"), new BigDecimal("900.00")));
    assertThat(repository.findClsUnitPriceRanges("Z1", 2, "2B", DAY)).isEmpty();
  }
}
