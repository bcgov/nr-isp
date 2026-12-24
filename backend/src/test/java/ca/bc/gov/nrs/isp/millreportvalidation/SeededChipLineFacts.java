package ca.bc.gov.nrs.isp.millreportvalidation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chip reference data for tests, seeded with the values the synthetic fixtures assume. None of it
 * is production data. Tests change the collections to set up other cases, and read {@link
 * #lookups} to see what the rules asked and for which day.
 */
final class SeededChipLineFacts implements ChipLineFacts {

  static final long PGPP_DESTINATION_ID = 501L;
  static final long OTHER_DESTINATION_ID = 502L;

  final Set<String> treeSpeciesCodes = new HashSet<>(Set.of("AL", "CE", "FI", "SP", "WH"));
  final Set<String> chipRollupCodes = new HashSet<>(Set.of("CE", "DC", "WW"));
  final Map<String, Set<String>> chipRollupCodesBySpecies =
      new HashMap<>(
          Map.of(
              "AL", Set.of("DC"),
              "CE", Set.of("CE"),
              "FI", Set.of("WW"),
              "SP", Set.of("WW"),
              "WH", Set.of("WW")));
  final Set<String> chipUnitsOfMeasure = new HashSet<>(Set.of("BDT", "BDU", "M3", "ODT"));
  final Map<String, List<ChipConversionFactor>> conversionFactorsByUnit =
      new HashMap<>(
          Map.of(
              "BDT", List.of(factor("0D", "0.9185917")),
              "M3", List.of(factor("0Z", "0.3531472")),
              "BDU", List.of(factor("0B", "1")),
              "ODT", List.of(factor("0O", "0.9185917"))));
  final Map<String, List<Long>> destinationIdsByCode =
      new HashMap<>(
          Map.of("PGPP", List.of(PGPP_DESTINATION_ID), "OTH", List.of(OTHER_DESTINATION_ID)));

  /** Keyed by zone, rollup species and whole-log indicator, joined by slashes. */
  final Map<String, List<ChipPriceRange>> priceRangesByZoneRollupAndWholeLog =
      new HashMap<>(
          Map.of(
              "Z1/WW/N", List.of(range("80.00", "200.00")),
              "Z1/CE/Y", List.of(range("30.00", "150.00")),
              "Z1/DC/N", List.of(range("40.00", "120.00"))));

  final List<Lookup> lookups = new ArrayList<>();

  record Lookup(String question, String subject, LocalDate referenceDate) {}

  static ChipConversionFactor factor(String chipVolumeConversionFactorId, String conversionFactor) {
    return new ChipConversionFactor(chipVolumeConversionFactorId, new BigDecimal(conversionFactor));
  }

  static ChipPriceRange range(String minimum, String maximum) {
    return new ChipPriceRange(new BigDecimal(minimum), new BigDecimal(maximum));
  }

  @Override
  public boolean isTreeSpeciesInEffect(String speciesCode, LocalDate referenceDate) {
    lookups.add(new Lookup("isTreeSpeciesInEffect", speciesCode, referenceDate));
    return treeSpeciesCodes.contains(speciesCode);
  }

  @Override
  public boolean isChipRollupInEffect(String chipRollupCode, LocalDate referenceDate) {
    lookups.add(new Lookup("isChipRollupInEffect", chipRollupCode, referenceDate));
    return chipRollupCodes.contains(chipRollupCode);
  }

  @Override
  public Set<String> findChipRollupCodesOfSpecies(String speciesCode, LocalDate referenceDate) {
    lookups.add(new Lookup("findChipRollupCodesOfSpecies", speciesCode, referenceDate));
    return chipRollupCodesBySpecies.getOrDefault(speciesCode, Set.of());
  }

  @Override
  public boolean isUnitOfMeasureAllowedForChips(String unitOfMeasure, LocalDate referenceDate) {
    lookups.add(new Lookup("isUnitOfMeasureAllowedForChips", unitOfMeasure, referenceDate));
    return chipUnitsOfMeasure.contains(unitOfMeasure);
  }

  @Override
  public List<ChipConversionFactor> findChipConversionFactors(
      String unitOfMeasure, LocalDate referenceDate) {
    lookups.add(new Lookup("findChipConversionFactors", unitOfMeasure, referenceDate));
    return conversionFactorsByUnit.getOrDefault(unitOfMeasure, List.of());
  }

  @Override
  public List<Long> findChipDestinationIds(String chipDestinationCode, LocalDate referenceDate) {
    lookups.add(new Lookup("findChipDestinationIds", chipDestinationCode, referenceDate));
    return destinationIdsByCode.getOrDefault(chipDestinationCode, List.of());
  }

  @Override
  public List<ChipPriceRange> findChipPriceRanges(
      String sellPriceZoneCode,
      String chipRollupCode,
      String wholeLogIndicator,
      LocalDate referenceDate) {
    String key = sellPriceZoneCode + "/" + chipRollupCode + "/" + wholeLogIndicator;
    lookups.add(new Lookup("findChipPriceRanges", key, referenceDate));
    return priceRangesByZoneRollupAndWholeLog.getOrDefault(key, List.of());
  }

  List<String> questionsAsked() {
    return lookups.stream().map(Lookup::question).toList();
  }
}
