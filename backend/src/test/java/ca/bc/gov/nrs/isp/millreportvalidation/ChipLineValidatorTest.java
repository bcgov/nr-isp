package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts.ChipPriceRange;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.Kind;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReportSubmitter;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;

class ChipLineValidatorTest {

  private static final String ZONE = "Z1";
  private static final int LINE = 20;
  private static final LocalDate OCTOBER_2026_LAST_DAY = LocalDate.of(2026, 10, 31);

  private final ChipLineValidator validator = new ChipLineValidator();
  private final SeededChipLineFacts facts = new SeededChipLineFacts();

  @Test
  void acceptsACompleteLineAndStoresItsValuesAtColumnPrecision() {
    DerivedChipLine derived = derive(chipLine());

    assertThat(derived.findings()).isEmpty();
    assertThat(derived.hasBlockingError()).isFalse();
    assertThat(derived.submittedDetail()).isEqualTo(new SubmittedDetail(DetailType.CHIP, 1));
    assertThat(derived.chipRollupCode()).isEqualTo("WW");
    assertThat(derived.chipVolumeConversionFactorId()).isEqualTo("0B");
    assertThat(derived.wholeLogIndicator()).isEqualTo("N");
    assertThat(derived.chipDestinationId()).isEqualTo(SeededChipLineFacts.PGPP_DESTINATION_ID);
    assertThat(derived.destinationDescription()).isNull();
    assertThat(derived.invoiceNumber()).isNull();
    assertThat(derived.volume()).isEqualTo(new BigDecimal("10.000"));
    assertThat(derived.totalSales()).isEqualTo(new BigDecimal("1000.00"));
    assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("10.000"));
    assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("100.00"));
  }

  @Test
  void storesSubmittedNumbersWithTheColumnsDecimals() {
    DerivedChipLine derived = derive(chipLine().volume("10").amount("1000"));

    assertThat(derived.volume()).isEqualTo(new BigDecimal("10.000"));
    assertThat(derived.totalSales()).isEqualTo(new BigDecimal("1000.00"));
  }

  @Test
  void derivesEveryChipLineInFileOrderAndTiesEachFindingToItsLine() {
    SubmittedMillReport report =
        report(
            chipLine().xmlLineNumber(17).build(),
            chipLine().xmlLineNumber(26).unitOfMeasure("XYZ").build(),
            chipLine().xmlLineNumber(35).volume("-1.000").amount("-100.00").build());

    List<DerivedChipLine> derivedLines =
        validator.deriveAndValidateUploadedChipLines(report, ZONE, facts);

    assertThat(derivedLines)
        .extracting(DerivedChipLine::submittedDetail, DerivedChipLine::hasBlockingError)
        .containsExactly(
            tuple(new SubmittedDetail(DetailType.CHIP, 1), false),
            tuple(new SubmittedDetail(DetailType.CHIP, 2), true),
            tuple(new SubmittedDetail(DetailType.CHIP, 3), false));
    assertThat(derivedLines.stream().flatMap(line -> line.findings().stream()))
        .extracting(
            MillReportFinding::kind,
            MillReportFinding::code,
            MillReportFinding::xmlLineNumber,
            MillReportFinding::submittedDetail)
        .containsExactly(
            tuple(
                Kind.BLOCKING_ERROR,
                "CHIP_UNIT_NOT_ALLOWED",
                26,
                new SubmittedDetail(DetailType.CHIP, 2)),
            tuple(Kind.REVIEW_FLAG, "NEG_VOL", 35, new SubmittedDetail(DetailType.CHIP, 3)),
            tuple(Kind.REVIEW_FLAG, "NEG_AMT", 35, new SubmittedDetail(DetailType.CHIP, 3)));
  }

  @Test
  void aReportWithoutChipLinesHasNoDerivedChipLines() {
    assertThat(validator.deriveAndValidateUploadedChipLines(report(), ZONE, facts)).isEmpty();
    assertThat(facts.lookups).isEmpty();
  }

  @Test
  void codesAreStable() {
    assertThat(
            List.of(
                ChipLineValidator.CHIP_UNIT_REQUIRED,
                ChipLineValidator.CHIP_UNIT_NOT_ALLOWED,
                ChipLineValidator.CHIP_UNIT_WITHOUT_CONVERSION_FACTOR,
                ChipLineValidator.CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS,
                ChipLineValidator.CHIP_SPECIES_REQUIRED,
                ChipLineValidator.CHIP_SPECIES_INVALID,
                ChipLineValidator.CHIP_ROLLUP_SPECIES_INVALID,
                ChipLineValidator.CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES,
                ChipLineValidator.CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES,
                ChipLineValidator.CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES,
                ChipLineValidator.CHIP_WHOLE_LOG_INDICATOR_INVALID,
                ChipLineValidator.CHIP_DESTINATION_REQUIRED,
                ChipLineValidator.CHIP_DESTINATION_INVALID,
                ChipLineValidator.CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE,
                ChipLineValidator.CHIP_DESTINATION_DESCRIPTION_REQUIRED,
                ChipLineValidator.CHIP_DESTINATION_DESCRIPTION_TOO_LONG,
                ChipLineValidator.CHIP_VOLUME_REQUIRED,
                ChipLineValidator.CHIP_VOLUME_OUT_OF_RANGE,
                ChipLineValidator.CHIP_AMOUNT_REQUIRED,
                ChipLineValidator.CHIP_AMOUNT_OUT_OF_RANGE,
                ChipLineValidator.CHIP_INVOICE_NUMBER_TOO_LONG,
                ChipLineValidator.CHIP_CONVERTED_VOLUME_OUT_OF_RANGE,
                ChipLineValidator.CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE,
                ChipLineValidator.DESTINATION_OTHER_FLAG,
                ChipLineValidator.DESCRIPTION_WITHOUT_OTHER_DESTINATION_FLAG,
                ChipLineValidator.NEGATIVE_VOLUME_FLAG,
                ChipLineValidator.NEGATIVE_AMOUNT_FLAG,
                ChipLineValidator.AVERAGE_UNIT_PRICE_ABOVE_RANGE_FLAG,
                ChipLineValidator.AVERAGE_UNIT_PRICE_BELOW_RANGE_FLAG))
        .containsExactly(
            "CHIP_UNIT_REQUIRED",
            "CHIP_UNIT_NOT_ALLOWED",
            "CHIP_UNIT_WITHOUT_CONVERSION_FACTOR",
            "CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS",
            "CHIP_SPECIES_REQUIRED",
            "CHIP_SPECIES_INVALID",
            "CHIP_ROLLUP_SPECIES_INVALID",
            "CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES",
            "CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES",
            "CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES",
            "CHIP_WHOLE_LOG_INDICATOR_INVALID",
            "CHIP_DESTINATION_REQUIRED",
            "CHIP_DESTINATION_INVALID",
            "CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE",
            "CHIP_DESTINATION_DESCRIPTION_REQUIRED",
            "CHIP_DESTINATION_DESCRIPTION_TOO_LONG",
            "CHIP_VOLUME_REQUIRED",
            "CHIP_VOLUME_OUT_OF_RANGE",
            "CHIP_AMOUNT_REQUIRED",
            "CHIP_AMOUNT_OUT_OF_RANGE",
            "CHIP_INVOICE_NUMBER_TOO_LONG",
            "CHIP_CONVERTED_VOLUME_OUT_OF_RANGE",
            "CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE",
            "CHIP_DEST",
            "CHP_DEST_2",
            "NEG_VOL",
            "NEG_AMT",
            "CH_RNG_H",
            "CH_RNG_L");
  }

  /** Converted volume and average unit price, and the rounding of each. */
  @Nested
  class Conversion {

    @Test
    void roundsTheConvertedVolumeHalfAwayFromZero() {
      facts.conversionFactorsByUnit.put(
          "BDU", List.of(SeededChipLineFacts.factor("0B", "0.5")));

      assertThat(derive(chipLine().rollupSpeciesOnly("CE").volume("0.001")).convertedVolume())
          .isEqualTo(new BigDecimal("0.001"));
      assertThat(derive(chipLine().rollupSpeciesOnly("CE").volume("-0.001")).convertedVolume())
          .isEqualTo(new BigDecimal("-0.001"));
    }

    /** Multiplying the factor and volume as doubles would give 24,609.945499999998. */
    @Test
    void roundsTheExactProductOfFactorAndVolume() {
      DerivedChipLine derived = derive(chipLine().unitOfMeasure("M3").volume("69687.500"));

      assertThat(derived.chipVolumeConversionFactorId()).isEqualTo("0Z");
      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("24609.946"));
    }

    /** From the stored 0.919 it would be 1,088.14. */
    @Test
    void dividesTheAmountByTheUnroundedConvertedVolume() {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").unitOfMeasure("BDT").volume("1.000"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("0.919"));
      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("1088.62"));
    }

    @ParameterizedTest
    @CsvSource({"0.01, 0.01", "-0.01, -0.01", "0.03, 0.02", "-0.03, -0.02"})
    void roundsTheAverageUnitPriceHalfAwayFromZero(String amount, String averageUnitPrice) {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("2.000").amount(amount));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal(averageUnitPrice));
    }

    @Test
    void keepsTheAverageUnitPriceOfAConvertedVolumeThatRoundsToZero() {
      DerivedChipLine derived =
          derive(
              chipLine()
                  .rollupSpeciesOnly("CE")
                  .unitOfMeasure("M3")
                  .volume("0.001")
                  .amount("0.10"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("0.000"));
      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("283.17"));
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void aZeroVolumeHasNoAverageUnitPriceAndNoPriceRangeCheck() {
      DerivedChipLine derived = derive(chipLine().volume("0.000").amount("500.00"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("0.000"));
      assertThat(derived.averageUnitPrice()).isNull();
      assertThat(derived.findings()).isEmpty();
      assertThat(facts.questionsAsked()).doesNotContain("findChipPriceRanges");
    }

    @Test
    void aZeroAmountHasAZeroAverageUnitPrice() {
      DerivedChipLine derived = derive(chipLine().volume("10.000").amount("0.00"));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("0.00"));
      assertThat(codes(derived)).containsExactly("CH_RNG_L");
    }

    @Test
    void aCreditOfVolumeAndAmountIsFlaggedButPricedLikeASale() {
      DerivedChipLine derived = derive(chipLine().volume("-10.000").amount("-1000.00"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("-10.000"));
      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("100.00"));
      assertThat(derived.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code)
          .containsExactly(tuple(Kind.REVIEW_FLAG, "NEG_VOL"), tuple(Kind.REVIEW_FLAG, "NEG_AMT"));
    }

    @Test
    void aNegativeVolumeSoldForAPositiveAmountHasANegativePrice() {
      DerivedChipLine derived = derive(chipLine().volume("-10.000").amount("1000.00"));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("-100.00"));
      assertThat(codes(derived)).containsExactly("NEG_VOL", "CH_RNG_L");
    }
  }

  @Nested
  class UnitOfMeasure {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void isRequired(String unitOfMeasure) {
      DerivedChipLine derived = derive(chipLine().unitOfMeasure(unitOfMeasure));

      assertThat(messages(derived)).containsExactly("Unit of measure is required.");
      assertThat(codes(derived)).containsExactly("CHIP_UNIT_REQUIRED");
      assertThat(facts.questionsAsked())
          .doesNotContain("isUnitOfMeasureAllowedForChips", "findChipConversionFactors");
    }

    @ParameterizedTest
    @ValueSource(strings = {"MBM", "XYZ", "bdt"})
    void mustBeAllowedForChips(String unitOfMeasure) {
      DerivedChipLine derived = derive(chipLine().unitOfMeasure(unitOfMeasure));

      assertThat(messages(derived))
          .containsExactly(
              "Unit of measure " + unitOfMeasure + " is not a chip unit of measure on 2026-10-31.");
      assertThat(codes(derived)).containsExactly("CHIP_UNIT_NOT_ALLOWED");
      assertThat(derived.chipVolumeConversionFactorId()).isNull();
      assertThat(derived.convertedVolume()).isNull();
      assertThat(derived.averageUnitPrice()).isNull();
      assertThat(facts.questionsAsked())
          .doesNotContain("findChipConversionFactors", "findChipPriceRanges");
    }

    @Test
    void mustHaveAConversionFactor() {
      facts.chipUnitsOfMeasure.add("TON");

      DerivedChipLine derived = derive(chipLine().unitOfMeasure("TON"));

      assertThat(messages(derived))
          .containsExactly(
              "Unit of measure TON has no chip conversion factor on 2026-10-31, so the volume"
                  + " cannot be converted. Please contact the ministry.");
      assertThat(codes(derived)).containsExactly("CHIP_UNIT_WITHOUT_CONVERSION_FACTOR");
      assertThat(derived.chipVolumeConversionFactorId()).isNull();
      assertThat(derived.convertedVolume()).isNull();
      assertThat(derived.averageUnitPrice()).isNull();
      assertThat(derived.volume()).isEqualTo(new BigDecimal("10.000"));
      assertThat(facts.questionsAsked()).doesNotContain("findChipPriceRanges");
    }

    /**
     * Provisional (D-09j). Any one of the factors could be the wrong one, so none is used, and
     * CHIP_DEST keeps its one meaning: destination OTH.
     */
    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.9185917"})
    void aConversionFactorThatIsNotMoreThanZeroIsASystemFailure(String conversionFactor) {
      assertThatThrownBy(() -> SeededChipLineFacts.factor("0D", conversionFactor))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("0D");
    }

    @Test
    void mustHaveOnlyOneConversionFactor() {
      facts.conversionFactorsByUnit.put(
          "BDT",
          List.of(
              SeededChipLineFacts.factor("0D", "0.9185917"),
              SeededChipLineFacts.factor("1D", "0.9")));

      DerivedChipLine derived = derive(chipLine().unitOfMeasure("BDT"));

      assertThat(messages(derived))
          .containsExactly(
              "Unit of measure BDT has more than one chip conversion factor on 2026-10-31, so the"
                  + " volume cannot be converted reliably. Please contact the ministry to correct"
                  + " the conversion factors.");
      assertThat(codes(derived))
          .containsExactly("CHIP_UNIT_WITH_SEVERAL_CONVERSION_FACTORS")
          .doesNotContain("CHIP_DEST");
      assertThat(derived.chipVolumeConversionFactorId()).isNull();
      assertThat(derived.convertedVolume()).isNull();
      assertThat(derived.averageUnitPrice()).isNull();
    }
  }

  @Nested
  class SpeciesAndRollupSpecies {

    @Test
    void aSpeciesAloneGivesItsRollupSpecies() {
      DerivedChipLine derived = derive(chipLine().species("SP"));

      assertThat(derived.chipRollupCode()).isEqualTo("WW");
      assertThat(derived.findings()).isEmpty();
      assertThat(facts.questionsAsked()).doesNotContain("isChipRollupInEffect");
    }

    @Test
    void aRollupSpeciesAloneIsUsedAsGiven() {
      DerivedChipLine derived = derive(chipLine().species(null).rollupSpecies("CE"));

      assertThat(derived.chipRollupCode()).isEqualTo("CE");
      assertThat(derived.findings()).isEmpty();
      assertThat(facts.questionsAsked())
          .doesNotContain("isTreeSpeciesInEffect", "findChipRollupCodesOfSpecies");
    }

    @Test
    void aSpeciesWithItsRollupSpeciesUsesTheRollupSpecies() {
      DerivedChipLine derived = derive(chipLine().species("AL").rollupSpecies("DC"));

      assertThat(derived.chipRollupCode()).isEqualTo("DC");
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void theSpeciesMustRollUpToTheGivenRollupSpecies() {
      DerivedChipLine derived = derive(chipLine().species("SP").rollupSpecies("CE"));

      assertThat(messages(derived))
          .containsExactly("Species SP does not roll up to rollup species CE on 2026-10-31.");
      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_NOT_IN_ROLLUP_SPECIES");
    }

    @ParameterizedTest
    @CsvSource(
        value = {"NULL, NULL", "'', ''", "' ', '  '"},
        nullValues = "NULL")
    void oneOfThemIsRequired(String species, String rollupSpecies) {
      DerivedChipLine derived = derive(chipLine().species(species).rollupSpecies(rollupSpecies));

      assertThat(messages(derived))
          .containsExactly("Species or rollup species is required. Give one or both.");
      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_REQUIRED");
      assertThat(derived.chipRollupCode()).isNull();
    }

    @Test
    void aBlankSpeciesCountsAsNotGiven() {
      DerivedChipLine derived = derive(chipLine().species("").rollupSpecies("CE"));

      assertThat(derived.chipRollupCode()).isEqualTo("CE");
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void theSpeciesMustBeValid() {
      DerivedChipLine derived = derive(chipLine().species("QQ"));

      assertThat(messages(derived))
          .containsExactly("Species QQ is not a valid ISP species code on 2026-10-31.");
      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_INVALID");
      assertThat(derived.chipRollupCode()).isNull();
      assertThat(facts.questionsAsked()).doesNotContain("findChipRollupCodesOfSpecies");
    }

    @Test
    void anInvalidSpeciesWithAValidRollupSpeciesIsOneError() {
      DerivedChipLine derived = derive(chipLine().species("QQ").rollupSpecies("WW"));

      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_INVALID");
      assertThat(derived.chipRollupCode()).isEqualTo("WW");
    }

    @Test
    void theRollupSpeciesMustBeValid() {
      DerivedChipLine derived = derive(chipLine().species("SP").rollupSpecies("ZZ"));

      assertThat(messages(derived))
          .containsExactly(
              "Rollup species ZZ is not a valid chip rollup species code on 2026-10-31.");
      assertThat(codes(derived)).containsExactly("CHIP_ROLLUP_SPECIES_INVALID");
      assertThat(derived.chipRollupCode()).isNull();
      assertThat(facts.questionsAsked()).doesNotContain("findChipRollupCodesOfSpecies");
    }

    @Test
    void bothInvalidAreTwoErrors() {
      DerivedChipLine derived = derive(chipLine().species("QQ").rollupSpecies("ZZ"));

      assertThat(codes(derived))
          .containsExactly("CHIP_SPECIES_INVALID", "CHIP_ROLLUP_SPECIES_INVALID");
    }

    /** Without a rollup species the line has no price range and no place in the chip totals. */
    @Test
    void aSpeciesAloneMustRollUpToSomething() {
      facts.treeSpeciesCodes.add("PL");

      DerivedChipLine derived = derive(chipLine().species("PL"));

      assertThat(messages(derived))
          .containsExactly(
              "Species PL does not roll up to any chip rollup species on 2026-10-31. Give the"
                  + " rollup species instead, or contact the ministry.");
      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_WITHOUT_ROLLUP_SPECIES");
      assertThat(derived.chipRollupCode()).isNull();
      assertThat(facts.questionsAsked()).doesNotContain("findChipPriceRanges");
    }

    /** Any one of the rollup species could be the wrong one, so none is guessed. */
    @Test
    void aSpeciesAloneMustRollUpToOnlyOneRollupSpecies() {
      facts.chipRollupCodesBySpecies.put("SP", Set.of("WW", "CE"));

      DerivedChipLine derived = derive(chipLine().species("SP"));

      assertThat(messages(derived))
          .containsExactly(
              "Species SP rolls up to more than one chip rollup species on 2026-10-31 (CE, WW)."
                  + " Give the rollup species as well to say which.");
      assertThat(codes(derived)).containsExactly("CHIP_SPECIES_WITH_SEVERAL_ROLLUP_SPECIES");
      assertThat(derived.chipRollupCode()).isNull();
    }

    @Test
    void theRollupSpeciesSaysWhichWhenTheSpeciesRollsUpToSeveral() {
      facts.chipRollupCodesBySpecies.put("SP", Set.of("WW", "CE"));

      DerivedChipLine derived = derive(chipLine().species("SP").rollupSpecies("WW"));

      assertThat(derived.chipRollupCode()).isEqualTo("WW");
      assertThat(derived.findings()).isEmpty();
    }
  }

  /** Provisional (D-09q): the schema's case-sensitive Y or N. */
  @Nested
  class WholeLogIndicator {

    @ParameterizedTest
    @ValueSource(strings = {"Y", "N"})
    void isStoredAsGiven(String wholeLogIndicator) {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").wholeLogIndicator(wholeLogIndicator));

      assertThat(derived.wholeLogIndicator()).isEqualTo(wholeLogIndicator);
      assertThat(derived.hasBlockingError()).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"y", "n", "X", " Y"})
    void mustBeYOrN(String wholeLogIndicator) {
      DerivedChipLine derived = derive(chipLine().wholeLogIndicator(wholeLogIndicator));

      assertThat(messages(derived))
          .containsExactly("Whole log indicator must be Y (the chips are from whole logs) or N.");
      assertThat(codes(derived)).containsExactly("CHIP_WHOLE_LOG_INDICATOR_INVALID");
      assertThat(derived.wholeLogIndicator()).isNull();
      assertThat(facts.questionsAsked()).doesNotContain("findChipPriceRanges");
    }

    @Test
    void selectsThePriceRange() {
      SubmittedChipLine wholeLogCedar =
          chipLine().rollupSpeciesOnly("CE").wholeLogIndicator("Y").amount("1600.00").build();
      SubmittedChipLine otherCedar =
          chipLine().rollupSpeciesOnly("CE").wholeLogIndicator("N").amount("1600.00").build();

      List<DerivedChipLine> derivedLines =
          validator.deriveAndValidateUploadedChipLines(
              report(wholeLogCedar, otherCedar), ZONE, facts);

      assertThat(codes(derivedLines.get(0))).containsExactly("CH_RNG_H");
      assertThat(codes(derivedLines.get(1))).isEmpty();
      assertThat(facts.lookups)
          .filteredOn(lookup -> lookup.question().equals("findChipPriceRanges"))
          .extracting(SeededChipLineFacts.Lookup::subject)
          .containsExactly("Z1/CE/Y", "Z1/CE/N");
    }
  }

  @Nested
  class Destination {

    @Test
    void aKnownDestinationWithoutDescriptionNeedsNothingElse() {
      DerivedChipLine derived = derive(chipLine().destinationCode("PGPP"));

      assertThat(derived.chipDestinationId()).isEqualTo(SeededChipLineFacts.PGPP_DESTINATION_ID);
      assertThat(derived.destinationDescription()).isNull();
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void aDescriptionWithAKnownDestinationIsFlaggedAndStored() {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("PGPP").destinationDescription("Synthetic note"));

      assertThat(derived.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "CHP_DEST_2",
                  "A destination description was given, but the destination is not OTH (other)."
                      + " Please verify."));
      assertThat(derived.destinationDescription()).isEqualTo("Synthetic note");
      assertThat(derived.chipDestinationId()).isEqualTo(SeededChipLineFacts.PGPP_DESTINATION_ID);
    }

    @Test
    void aBlankDescriptionCountsAsNone() {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("PGPP").destinationDescription("   "));

      assertThat(derived.findings()).isEmpty();
      assertThat(derived.destinationDescription()).isNull();
    }

    @Test
    void otherWithADescriptionIsFlaggedForReview() {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("OTH").destinationDescription("Synthetic buyer"));

      assertThat(derived.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "CHIP_DEST",
                  "Destination is OTH (other). Please verify the destination description."));
      assertThat(derived.chipDestinationId()).isEqualTo(SeededChipLineFacts.OTHER_DESTINATION_ID);
      assertThat(derived.destinationDescription()).isEqualTo("Synthetic buyer");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void otherNeedsADescription(String destinationDescription) {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("OTH").destinationDescription(destinationDescription));

      assertThat(messages(derived))
          .containsExactly(
              "Destination code is OTH (other), so a destination description is required.");
      assertThat(codes(derived)).containsExactly("CHIP_DESTINATION_DESCRIPTION_REQUIRED");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void isRequired(String destinationCode) {
      DerivedChipLine derived = derive(chipLine().destinationCode(destinationCode));

      assertThat(messages(derived)).containsExactly("Destination code is required.");
      assertThat(codes(derived)).containsExactly("CHIP_DESTINATION_REQUIRED");
      assertThat(derived.chipDestinationId()).isNull();
      assertThat(facts.questionsAsked()).doesNotContain("findChipDestinationIds");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ZZZZ", "oth", "PGPP "})
    void mustBeInEffect(String destinationCode) {
      DerivedChipLine derived =
          derive(chipLine().destinationCode(destinationCode).destinationDescription("Note"));

      assertThat(messages(derived))
          .containsExactly(
              "Destination code "
                  + destinationCode
                  + " is not a valid chip destination on 2026-10-31.");
      assertThat(codes(derived)).containsExactly("CHIP_DESTINATION_INVALID");
      assertThat(derived.chipDestinationId()).isNull();
    }

    /** The stored destination must be the one record in effect for the report month. */
    @Test
    void mustBeInEffectOnlyOnce() {
      facts.destinationIdsByCode.put("OTH", List.of(502L, 503L));

      DerivedChipLine derived =
          derive(chipLine().destinationCode("OTH").destinationDescription("Synthetic buyer"));

      assertThat(messages(derived))
          .containsExactly(
              "Destination code OTH has more than one chip destination record on 2026-10-31."
                  + " Please contact the ministry to correct the destination records.");
      assertThat(codes(derived)).containsExactly("CHIP_DESTINATION_IN_EFFECT_MORE_THAN_ONCE");
      assertThat(derived.chipDestinationId()).isNull();
    }

    /** Provisional (D-09f): the schema allows 200 characters, the column 120 bytes. */
    @Test
    void theDescriptionMustFitItsColumn() {
      assertThat(derive(chipLine().destinationDescription("d".repeat(120))).findings())
          .extracting(MillReportFinding::code)
          .containsExactly("CHP_DEST_2");

      DerivedChipLine tooLong = derive(chipLine().destinationDescription("d".repeat(121)));
      assertThat(codes(tooLong))
          .containsExactly("CHP_DEST_2", "CHIP_DESTINATION_DESCRIPTION_TOO_LONG");
      assertThat(messages(tooLong).get(1))
          .isEqualTo(
              "Destination description is too long to store: it takes 121 bytes and the limit is"
                  + " 120. Letters with accents and other characters outside plain English take 2"
                  + " to 4 bytes each.");

      DerivedChipLine accented =
          derive(chipLine().destinationCode("OTH").destinationDescription("é".repeat(61)));
      assertThat(codes(accented))
          .containsExactly("CHIP_DEST", "CHIP_DESTINATION_DESCRIPTION_TOO_LONG");
      assertThat(messages(accented).get(1)).contains("it takes 122 bytes");
    }

    @Test
    void aLongDescriptionIsReportedEvenWhenTheDestinationIsInvalid() {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("ZZZZ").destinationDescription("d".repeat(121)));

      assertThat(codes(derived))
          .containsExactly("CHIP_DESTINATION_INVALID", "CHIP_DESTINATION_DESCRIPTION_TOO_LONG");
    }
  }

  @Nested
  class VolumeAndAmount {

    @ParameterizedTest
    @CsvSource({
      "9999999.999, 9999999.999, ''",
      "-9999999.999, -9999999.999, NEG_VOL",
      "1.2340, 1.234, ''",
    })
    void storesAVolumeThatFitsItsColumn(String volume, String storedVolume, String flags) {
      DerivedChipLine derived = derive(chipLine().rollupSpeciesOnly("CE").volume(volume));

      assertThat(derived.volume()).isEqualTo(new BigDecimal(storedVolume));
      assertThat(codes(derived)).containsExactlyElementsOf(codeList(flags));
    }

    @ParameterizedTest
    @CsvSource({
      "10000000.000, CHIP_VOLUME_OUT_OF_RANGE",
      "9999999999, CHIP_VOLUME_OUT_OF_RANGE",
      "-10000000, NEG_VOL CHIP_VOLUME_OUT_OF_RANGE",
      "1.0005, CHIP_VOLUME_OUT_OF_RANGE",
    })
    void rejectsAVolumeThatDoesNotFitItsColumn(String volume, String codes) {
      DerivedChipLine derived = derive(chipLine().rollupSpeciesOnly("CE").volume(volume));

      assertThat(codes(derived)).containsExactlyElementsOf(codeList(codes));
      assertThat(messages(derived))
          .contains(
              "Volume must be between -9,999,999.999 and 9,999,999.999, with at most 3 decimals.");
      assertThat(derived.volume()).isNull();
      assertThat(derived.convertedVolume()).isNull();
      assertThat(derived.averageUnitPrice()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
      "999999999.99, 999999999.99, ''",
      "-999999999.99, -999999999.99, NEG_AMT",
      "12.340, 12.34, ''",
    })
    void storesAnAmountThatFitsItsColumn(String amount, String storedAmount, String flags) {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("9999999.999").amount(amount));

      assertThat(derived.totalSales()).isEqualTo(new BigDecimal(storedAmount));
      assertThat(codes(derived)).containsExactlyElementsOf(codeList(flags));
    }

    @ParameterizedTest
    @CsvSource({
      "1000000000.00, CHIP_AMOUNT_OUT_OF_RANGE",
      "-1000000000, NEG_AMT CHIP_AMOUNT_OUT_OF_RANGE",
      "1.005, CHIP_AMOUNT_OUT_OF_RANGE",
    })
    void rejectsAnAmountThatDoesNotFitItsColumn(String amount, String codes) {
      DerivedChipLine derived = derive(chipLine().rollupSpeciesOnly("CE").amount(amount));

      assertThat(codes(derived)).containsExactlyElementsOf(codeList(codes));
      assertThat(messages(derived))
          .contains(
              "Amount must be between -999,999,999.99 and 999,999,999.99, with at most 2"
                  + " decimals.");
      assertThat(derived.totalSales()).isNull();
      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("10.000"));
      assertThat(derived.averageUnitPrice()).isNull();
    }

    @Test
    void volumeIsRequired() {
      DerivedChipLine derived = derive(chipLine().volume(null));

      assertThat(messages(derived)).containsExactly("Volume is required.");
      assertThat(codes(derived)).containsExactly("CHIP_VOLUME_REQUIRED");
    }

    @Test
    void amountIsRequired() {
      DerivedChipLine derived = derive(chipLine().amount(null));

      assertThat(messages(derived)).containsExactly("Amount is required.");
      assertThat(codes(derived)).containsExactly("CHIP_AMOUNT_REQUIRED");
      assertThat(derived.averageUnitPrice()).isNull();
    }

    @Test
    void negativeValuesAreFlaggedWithTheirOwnMessages() {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("-1.000").amount("-1.00"));

      assertThat(derived.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple("NEG_VOL", "Volume is less than 0. Please verify."),
              tuple("NEG_AMT", "Amount is less than 0. Please verify."));
    }
  }

  /** Provisional (D-09f): the column holds 50 bytes. */
  @Nested
  class InvoiceNumber {

    @Test
    void isStoredWhenItFits() {
      String invoiceNumber = "I".repeat(50);

      DerivedChipLine derived = derive(chipLine().invoiceNumber(invoiceNumber));

      assertThat(derived.invoiceNumber()).isEqualTo(invoiceNumber);
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void mustFitItsColumnInBytes() {
      DerivedChipLine derived = derive(chipLine().invoiceNumber("é".repeat(50)));

      assertThat(codes(derived)).containsExactly("CHIP_INVOICE_NUMBER_TOO_LONG");
      assertThat(messages(derived))
          .containsExactly(
              "Invoice number is too long to store: it takes 100 bytes and the limit is 50."
                  + " Letters with accents and other characters outside plain English take 2 to 4"
                  + " bytes each.");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void aBlankInvoiceNumberIsStoredAsNone(String invoiceNumber) {
      DerivedChipLine derived = derive(chipLine().invoiceNumber(invoiceNumber));

      assertThat(derived.invoiceNumber()).isNull();
      assertThat(derived.findings()).isEmpty();
    }
  }

  /** Derived values must fit their columns too, or the line could not be stored. */
  @Nested
  class DerivedValueColumns {

    @Test
    void theConvertedVolumeMustFitItsColumn() {
      facts.conversionFactorsByUnit.put("BDU", List.of(SeededChipLineFacts.factor("0B", "2")));

      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("5000000.000").amount("1000.00"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("10000000.000"));
      assertThat(codes(derived)).containsExactly("CHIP_CONVERTED_VOLUME_OUT_OF_RANGE");
      assertThat(messages(derived))
          .containsExactly(
              "Volume 5000000.000 BDU converts to 10000000.000, which is outside the range ISP can"
                  + " store (-9,999,999.999 to 9,999,999.999). Check the volume and the unit of"
                  + " measure.");
    }

    @Test
    void theLargestConvertedVolumeFits() {
      facts.conversionFactorsByUnit.put("BDU", List.of(SeededChipLineFacts.factor("0B", "0.5")));

      DerivedChipLine derived = derive(chipLine().rollupSpeciesOnly("CE").volume("9999999.999"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("5000000.000"));
      assertThat(derived.findings()).isEmpty();
    }

    @Test
    void theAverageUnitPriceMustFitItsColumn() {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("0.001").amount("1000000.00"));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("1000000000.00"));
      assertThat(codes(derived)).containsExactly("CHIP_AVERAGE_UNIT_PRICE_OUT_OF_RANGE");
      assertThat(messages(derived))
          .containsExactly(
              "Amount 1000000.00 for a converted volume of 0.001 gives an average unit price of"
                  + " 1000000000.00, which is outside the range ISP can store (-999,999,999.99 to"
                  + " 999,999,999.99). Check the volume and the amount.");
    }

    /** The converted volume is stored as 0.000, which no amount could have been divided by. */
    @Test
    void theAverageUnitPriceMessageShowsTheVolumeItWasCalculatedFrom() {
      DerivedChipLine derived =
          derive(
              chipLine()
                  .rollupSpeciesOnly("CE")
                  .unitOfMeasure("M3")
                  .volume("0.001")
                  .amount("353147.20"));

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("0.000"));
      assertThat(messages(derived))
          .singleElement()
          .asString()
          .startsWith("Amount 353147.20 for a converted volume of 0.0003531472 gives");
    }

    @Test
    void theLargestAverageUnitPriceFits() {
      DerivedChipLine derived =
          derive(chipLine().rollupSpeciesOnly("CE").volume("0.001").amount("999999.99"));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("999999990.00"));
      assertThat(derived.findings()).isEmpty();
    }
  }

  /**
   * Whitewood (WW) chips not from whole logs in zone Z1 are expected to sell for 80.00 to 200.00.
   * The BDU factor is 1, so the average unit price is the amount divided by the volume.
   */
  @Nested
  class PriceRanges {

    @ParameterizedTest(name = "{0} / {1} -> [{2}]")
    @CsvSource({
      "200.00, 1.000, ''",
      "200.01, 1.000, CH_RNG_H",
      "199.99, 1.000, ''",
      "80.00, 1.000, ''",
      "79.99, 1.000, CH_RNG_L",
      "80.01, 1.000, ''",
      "-2000.00, -10.000, NEG_VOL NEG_AMT",
      "-2000.10, -10.000, NEG_VOL NEG_AMT CH_RNG_H",
      "-799.90, -10.000, NEG_VOL NEG_AMT CH_RNG_L",
    })
    void flagsAPriceOnlyOutsideTheRange(String amount, String volume, String flags) {
      DerivedChipLine derived = derive(chipLine().species("SP").volume(volume).amount(amount));

      assertThat(codes(derived)).containsExactlyElementsOf(codeList(flags));
      assertThat(derived.findings()).noneMatch(MillReportFinding::isBlockingError);
    }

    @Test
    void theRangeFlagsSayWhichWay() {
      assertThat(derive(chipLine().amount("2000.01")).findings())
          .extracting(MillReportFinding::kind, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "The average unit price is above the expected range for this rollup species."
                      + " Please verify."));
      assertThat(derive(chipLine().amount("799.99")).findings())
          .extracting(MillReportFinding::kind, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "The average unit price is below the expected range for this rollup species."
                      + " Please verify."));
    }

    /** Stored as 200.00 and 80.00, but the unrounded prices are 200.002 and 79.998. */
    @ParameterizedTest
    @CsvSource({"1000.01, 200.00, CH_RNG_H", "399.99, 80.00, CH_RNG_L"})
    void comparesTheUnroundedAverageUnitPrice(
        String amount, String storedAverageUnitPrice, String flag) {
      DerivedChipLine derived = derive(chipLine().volume("5.000").amount(amount));

      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal(storedAverageUnitPrice));
      assertThat(codes(derived)).containsExactly(flag);
    }

    @Test
    void noRangeForTheRollupSpeciesAndWholeLogMeansNoFlag() {
      DerivedChipLine derived = derive(chipLine().wholeLogIndicator("Y").amount("99999.00"));

      assertThat(derived.findings()).isEmpty();
      assertThat(facts.lookups)
          .filteredOn(lookup -> lookup.question().equals("findChipPriceRanges"))
          .extracting(SeededChipLineFacts.Lookup::subject)
          .containsExactly("Z1/WW/Y");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void missingZoneSkipsOnlyThePriceRangeCheck(String zone) {
      List<DerivedChipLine> lines =
          validator.deriveAndValidateUploadedChipLines(
              report(
                  chipLine().amount("99999.00").build(),
                  chipLine().volume("-1.000").amount("-100.00").build(),
                  chipLine().destinationCode("ZZZZ").build()),
              zone,
              facts);

      assertThat(lines.getFirst().findings()).isEmpty();
      assertThat(lines.getFirst().averageUnitPrice()).isEqualByComparingTo("9999.90");
      assertThat(codes(lines.get(1))).containsExactly("NEG_VOL", "NEG_AMT");
      assertThat(codes(lines.get(2))).containsExactly("CHIP_DESTINATION_INVALID");
      assertThat(facts.questionsAsked()).doesNotContain("findChipPriceRanges");
    }

    @Test
    void refusesAnInvertedPriceRangeInsteadOfFlaggingBothHighAndLow() {
      assertThatThrownBy(() -> SeededChipLineFacts.range("200.00", "80.00"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("The minimum chip unit price exceeds the maximum");
    }

    @Test
    void everyRangeInEffectCanRaiseItsFlag() {
      facts.priceRangesByZoneRollupAndWholeLog.put(
          "Z1/WW/N",
          List.of(
              SeededChipLineFacts.range("80.00", "200.00"),
              SeededChipLineFacts.range("100.00", "150.00")));

      assertThat(codes(derive(chipLine().amount("1600.00")))).containsExactly("CH_RNG_H");
      assertThat(codes(derive(chipLine().amount("900.00")))).containsExactly("CH_RNG_L");
      assertThat(codes(derive(chipLine().amount("1200.00")))).isEmpty();
    }

    @Test
    void anInvalidLineIsStillCheckedForStaff() {
      DerivedChipLine derived =
          derive(chipLine().destinationCode("ZZZZ").amount("2500.00"));

      assertThat(codes(derived)).containsExactly("CHIP_DESTINATION_INVALID", "CH_RNG_H");
    }
  }

  /** Provisional (D-09k): every lookup is for the last day of the report month. */
  @Nested
  class ReferenceDate {

    @Test
    void everyLookupIsForTheLastDayOfTheReportMonth() {
      derive(chipLine().species("SP").rollupSpecies("WW"));

      assertThat(facts.questionsAsked())
          .containsExactly(
              "isUnitOfMeasureAllowedForChips",
              "findChipConversionFactors",
              "isTreeSpeciesInEffect",
              "isChipRollupInEffect",
              "findChipRollupCodesOfSpecies",
              "findChipDestinationIds",
              "findChipPriceRanges");
      assertThat(facts.lookups)
          .extracting(SeededChipLineFacts.Lookup::referenceDate)
          .containsOnly(OCTOBER_2026_LAST_DAY);
    }

    @ParameterizedTest
    @CsvSource({"2024-02, 2024-02-29", "2026-02, 2026-02-28", "2026-12, 2026-12-31"})
    void isTheLastCalendarDayOfTheMonth(String reportMonth, String referenceDate) {
      YearMonth month = YearMonth.parse(reportMonth);
      SubmittedMillReport report =
          new SubmittedMillReport(
              14,
              month.getYear(),
              month.getMonthValue(),
              null,
              List.of(),
              List.of(chipLine().build()),
              submitter());

      validator.deriveAndValidateUploadedChipLines(report, ZONE, facts);

      assertThat(ChipLineValidator.referenceDateForReportMonth(month))
          .isEqualTo(LocalDate.parse(referenceDate));
      assertThat(facts.lookups)
          .extracting(SeededChipLineFacts.Lookup::referenceDate)
          .containsOnly(LocalDate.parse(referenceDate));
    }
  }

  /** A failed or broken lookup is a system failure, never a finding about the file. */
  @Nested
  class FailedLookup {

    enum Question {
      IS_TREE_SPECIES_IN_EFFECT,
      IS_CHIP_ROLLUP_IN_EFFECT,
      FIND_CHIP_ROLLUP_CODES_OF_SPECIES,
      IS_UNIT_OF_MEASURE_ALLOWED_FOR_CHIPS,
      FIND_CHIP_CONVERSION_FACTORS,
      FIND_CHIP_DESTINATION_IDS,
      FIND_CHIP_PRICE_RANGES
    }

    private final SubmittedMillReport reportAskingEveryQuestion =
        report(chipLine().species("SP").rollupSpecies("WW").build());

    @ParameterizedTest
    @EnumSource(Question.class)
    void propagatesTheFailureUnchanged(Question failingQuestion) {
      DataAccessResourceFailureException databaseDown =
          new DataAccessResourceFailureException("database unavailable");

      assertThatThrownBy(
              () ->
                  validator.deriveAndValidateUploadedChipLines(
                      reportAskingEveryQuestion,
                      ZONE,
                      new BrokenFacts(failingQuestion, databaseDown)))
          .isSameAs(databaseDown);
    }

    @ParameterizedTest
    @EnumSource(
        value = Question.class,
        names = {
          "FIND_CHIP_ROLLUP_CODES_OF_SPECIES",
          "FIND_CHIP_CONVERSION_FACTORS",
          "FIND_CHIP_DESTINATION_IDS",
          "FIND_CHIP_PRICE_RANGES"
        })
    void failsOnAMissingAnswer(Question unansweredQuestion) {
      assertThatThrownBy(
              () ->
                  validator.deriveAndValidateUploadedChipLines(
                      reportAskingEveryQuestion, ZONE, new BrokenFacts(unansweredQuestion, null)))
          .isInstanceOf(NullPointerException.class);
    }

    @Test
    void failsOnAnInvalidReportPeriod() {
      SubmittedMillReport report =
          new SubmittedMillReport(14, 2026, 13, null, List.of(), List.of(), submitter());

      assertThatThrownBy(() -> validator.deriveAndValidateUploadedChipLines(report, ZONE, facts))
          .isInstanceOf(DateTimeException.class);
    }

    /**
     * Answers like {@link SeededChipLineFacts}, except that one question throws the given failure,
     * or answers null when there is none.
     */
    private final class BrokenFacts implements ChipLineFacts {

      private final Question brokenQuestion;
      private final RuntimeException failure;

      BrokenFacts(Question brokenQuestion, RuntimeException failure) {
        this.brokenQuestion = brokenQuestion;
        this.failure = failure;
      }

      private boolean isBroken(Question question) {
        if (question == brokenQuestion && failure != null) {
          throw failure;
        }
        return question == brokenQuestion;
      }

      @Override
      public boolean isTreeSpeciesInEffect(String speciesCode, LocalDate referenceDate) {
        isBroken(Question.IS_TREE_SPECIES_IN_EFFECT);
        return facts.isTreeSpeciesInEffect(speciesCode, referenceDate);
      }

      @Override
      public boolean isChipRollupInEffect(String chipRollupCode, LocalDate referenceDate) {
        isBroken(Question.IS_CHIP_ROLLUP_IN_EFFECT);
        return facts.isChipRollupInEffect(chipRollupCode, referenceDate);
      }

      @Override
      public Set<String> findChipRollupCodesOfSpecies(
          String speciesCode, LocalDate referenceDate) {
        return isBroken(Question.FIND_CHIP_ROLLUP_CODES_OF_SPECIES)
            ? null
            : facts.findChipRollupCodesOfSpecies(speciesCode, referenceDate);
      }

      @Override
      public boolean isUnitOfMeasureAllowedForChips(
          String unitOfMeasure, LocalDate referenceDate) {
        isBroken(Question.IS_UNIT_OF_MEASURE_ALLOWED_FOR_CHIPS);
        return facts.isUnitOfMeasureAllowedForChips(unitOfMeasure, referenceDate);
      }

      @Override
      public List<ChipConversionFactor> findChipConversionFactors(
          String unitOfMeasure, LocalDate referenceDate) {
        return isBroken(Question.FIND_CHIP_CONVERSION_FACTORS)
            ? null
            : facts.findChipConversionFactors(unitOfMeasure, referenceDate);
      }

      @Override
      public List<Long> findChipDestinationIds(
          String chipDestinationCode, LocalDate referenceDate) {
        return isBroken(Question.FIND_CHIP_DESTINATION_IDS)
            ? null
            : facts.findChipDestinationIds(chipDestinationCode, referenceDate);
      }

      @Override
      public List<ChipPriceRange> findChipPriceRanges(
          String sellPriceZoneCode,
          String chipRollupCode,
          String wholeLogIndicator,
          LocalDate referenceDate) {
        return isBroken(Question.FIND_CHIP_PRICE_RANGES)
            ? null
            : facts.findChipPriceRanges(
                sellPriceZoneCode, chipRollupCode, wholeLogIndicator, referenceDate);
      }
    }
  }

  private DerivedChipLine derive(ChipLine chipLine) {
    List<DerivedChipLine> derivedLines =
        validator.deriveAndValidateUploadedChipLines(report(chipLine.build()), ZONE, facts);
    assertThat(derivedLines).hasSize(1);
    return derivedLines.get(0);
  }

  private static List<String> codes(DerivedChipLine derivedChipLine) {
    return derivedChipLine.findings().stream().map(MillReportFinding::code).toList();
  }

  private static List<String> messages(DerivedChipLine derivedChipLine) {
    return derivedChipLine.findings().stream().map(MillReportFinding::message).toList();
  }

  private static List<String> codeList(String spaceSeparatedCodes) {
    return spaceSeparatedCodes.isBlank()
        ? List.of()
        : Arrays.asList(spaceSeparatedCodes.trim().split(" +"));
  }

  private static SubmittedMillReport report(SubmittedChipLine... chipLines) {
    return new SubmittedMillReport(14, 2026, 10, null, List.of(), List.of(chipLines), submitter());
  }

  private static SubmittedMillReportSubmitter submitter() {
    return new SubmittedMillReportSubmitter(
        51, 9990, "X5 Synthetic Submitter", null, "2505550123", null);
  }

  /**
   * A chip line that passes every rule: whitewood (SP) chips in bone-dry units (factor 1), not
   * from whole logs, to a known destination, 10 units for 1,000.00, so 100.00 a unit.
   */
  private static ChipLine chipLine() {
    return new ChipLine();
  }

  private static final class ChipLine {

    private int xmlLineNumber = LINE;
    private String species = "SP";
    private String rollupSpecies;
    private String unitOfMeasure = "BDU";
    private String wholeLogIndicator = "N";
    private String destinationCode = "PGPP";
    private String destinationDescription;
    private String volume = "10.000";
    private String amount = "1000.00";
    private String invoiceNumber;

    ChipLine xmlLineNumber(int value) {
      xmlLineNumber = value;
      return this;
    }

    ChipLine species(String value) {
      species = value;
      return this;
    }

    ChipLine rollupSpecies(String value) {
      rollupSpecies = value;
      return this;
    }

    /** Gives the rollup species instead of the species. */
    ChipLine rollupSpeciesOnly(String value) {
      species = null;
      rollupSpecies = value;
      return this;
    }

    ChipLine unitOfMeasure(String value) {
      unitOfMeasure = value;
      return this;
    }

    ChipLine wholeLogIndicator(String value) {
      wholeLogIndicator = value;
      return this;
    }

    ChipLine destinationCode(String value) {
      destinationCode = value;
      return this;
    }

    ChipLine destinationDescription(String value) {
      destinationDescription = value;
      return this;
    }

    ChipLine volume(String value) {
      volume = value;
      return this;
    }

    ChipLine amount(String value) {
      amount = value;
      return this;
    }

    ChipLine invoiceNumber(String value) {
      invoiceNumber = value;
      return this;
    }

    SubmittedChipLine build() {
      return new SubmittedChipLine(
          xmlLineNumber,
          species,
          rollupSpecies,
          unitOfMeasure,
          wholeLogIndicator,
          destinationCode,
          destinationDescription,
          volume == null ? null : new BigDecimal(volume),
          amount == null ? null : new BigDecimal(amount),
          invoiceNumber);
    }
  }
}
