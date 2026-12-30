package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.isp.millreportvalidation.LumberLineValidatorTest.AssumedLumberReferenceFacts;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The approval rules for stored lines. Each case changes one thing about a line that has nothing
 * wrong, and expects exactly the codes named, so a rule that also fires elsewhere fails here.
 */
class StoredLineValidatorTest {

  private static final LocalDate MARCH_31 = LocalDate.of(2026, 3, 31);

  private final StoredLineValidator validator = new StoredLineValidator();
  private final AssumedLumberReferenceFacts lumberFacts = new AssumedLumberReferenceFacts();
  private final SeededChipLineFacts chipFacts = new SeededChipLineFacts();

  /** A lumber line a test can change before it is checked. */
  private static final class LumberLine {
    String clsIndicator = "Y";
    Long speciesId = 17L;
    boolean speciesAllowed = true;
    String product = "R";
    boolean productInEffect = true;
    String grade = "2B";
    String gradeDescription;
    String volumeCode;
    boolean volumeCodeFits;
    String unit;
    String finish;
    Integer thickness = 2;
    Integer width = 4;
    String volume = "10";
    String amount = "5000";
    String price = "500";
    boolean overridden;

    static LumberLine nonCls() {
      LumberLine line = new LumberLine();
      line.clsIndicator = "N";
      line.product = "NC";
      line.grade = null;
      line.volumeCode = "3E";
      line.volumeCodeFits = true;
      line.unit = "MBM";
      line.finish = "D";
      line.thickness = 38;
      line.width = 89;
      return line;
    }

    LumberLine graded(String lumberGradeCode, String lumberProductCode) {
      grade = lumberGradeCode;
      product = lumberProductCode;
      return this;
    }

    StoredLumberLine stored() {
      return new StoredLumberLine(
          clsIndicator,
          speciesId,
          speciesId == null ? null : "SP",
          speciesAllowed,
          product,
          productInEffect,
          grade,
          gradeDescription,
          volumeCode,
          volumeCodeFits,
          unit,
          finish,
          thickness,
          width,
          new BigDecimal(volume),
          new BigDecimal(amount),
          price == null ? null : new BigDecimal(price),
          overridden);
    }
  }

  /** A chip line a test can change before it is checked. */
  private static final class ChipLine {
    String volumeCode = "0D";
    boolean volumeCodeInEffect = true;
    String species = "WW";
    String destination = "PGPP";
    String description;
    String wholeLog = "N";
    String volume = "10";
    String amount = "1000";
    String price = "100";
    boolean overridden;

    StoredChipLine stored() {
      return new StoredChipLine(
          volumeCode,
          volumeCodeInEffect,
          species,
          destination,
          description,
          wholeLog,
          new BigDecimal(volume),
          new BigDecimal(amount),
          price == null ? null : new BigDecimal(price),
          overridden);
    }
  }

  private List<MillReportFinding> check(LumberLine line, String zone) {
    return validator.validateLumberLine(line.stored(), 3, zone, MARCH_31, lumberFacts);
  }

  private List<MillReportFinding> check(ChipLine line, String zone) {
    return validator.validateChipLine(line.stored(), 2, zone, MARCH_31, chipFacts);
  }

  private static List<String> errors(List<MillReportFinding> findings) {
    return findings.stream()
        .filter(MillReportFinding::isBlockingError)
        .map(MillReportFinding::code)
        .toList();
  }

  private static List<String> flags(List<MillReportFinding> findings) {
    return findings.stream()
        .filter(finding -> !finding.isBlockingError())
        .map(MillReportFinding::code)
        .toList();
  }

  private static Arguments cls(String name, Consumer<LumberLine> change, String... codes) {
    LumberLine line = new LumberLine();
    change.accept(line);
    return Arguments.of("CLS " + name, line, List.of(codes));
  }

  private static Arguments nonCls(String name, Consumer<LumberLine> change, String... codes) {
    LumberLine line = LumberLine.nonCls();
    change.accept(line);
    return Arguments.of("non-CLS " + name, line, List.of(codes));
  }

  private static Arguments chip(String name, Consumer<ChipLine> change, String... codes) {
    ChipLine line = new ChipLine();
    change.accept(line);
    return Arguments.of(name, line, List.of(codes));
  }

  static Stream<Arguments> lumberErrors() {
    return Stream.of(
        cls("nothing wrong", line -> {}),
        cls("group missing", line -> line.clsIndicator = null, "LUMBER_GROUP_INVALID"),
        cls("species missing", line -> line.speciesId = null, "LUMBER_SPECIES_REQUIRED"),
        cls("species", line -> line.speciesAllowed = false, "LUMBER_SPECIES_NOT_IN_EFFECT"),
        cls("product missing", line -> line.product = null, "LUMBER_PRODUCT_REQUIRED"),
        cls("product", line -> line.productInEffect = false, "LUMBER_PRODUCT_INVALID"),
        cls("product NC", line -> line.product = "NC", "LUMBER_PRODUCT_INVALID"),
        cls(
            "stud of a random-lengths grade",
            line -> line.product = "S",
            "LUMBER_PRODUCT_NOT_ALLOWED_FOR_GRADE"),
        cls(
            "random length of a stud grade",
            line -> line.graded("ST", "R"),
            "LUMBER_PRODUCT_NOT_ALLOWED_FOR_GRADE"),
        cls("either product of a grade with both", line -> line.graded("EC", "S")),
        cls("either product of a grade with neither", line -> line.graded("AD", "S")),
        cls("grade missing", line -> line.grade = null, "LUMBER_GRADE_REQUIRED"),
        cls("grade", line -> line.grade = "XX", "LUMBER_GRADE_NOT_IN_EFFECT"),
        cls(
            "grade OT without a description",
            line -> line.grade = "OT",
            "LUMBER_GRADE_DESCRIPTION_REQUIRED"),
        cls("thickness missing", line -> line.thickness = null, "LUMBER_THICKNESS_REQUIRED"),
        cls("thickness negative", line -> line.thickness = -1, "LUMBER_THICKNESS_INVALID"),
        cls("width missing", line -> line.width = null, "LUMBER_WIDTH_REQUIRED"),
        cls("width zero", line -> line.width = 0, "LUMBER_WIDTH_INVALID"),
        cls("no volume code, as CLS needs none", line -> line.volumeCode = null),
        nonCls("nothing wrong", line -> {}),
        nonCls("grade missing, as non-CLS needs none", line -> line.grade = null),
        nonCls("product R", line -> line.product = "R", "LUMBER_PRODUCT_INVALID"),
        nonCls("product S", line -> line.product = "S", "LUMBER_PRODUCT_INVALID"),
        nonCls(
            "volume code missing",
            line -> line.volumeCode = null,
            "LUMBER_VOLUME_CODE_REQUIRED"),
        nonCls("volume code", line -> line.volumeCodeFits = false, "LUMBER_VOLUME_CODE_INVALID"),
        nonCls("unit", line -> line.unit = "BDT", "LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED"),
        nonCls("finish", line -> line.finish = "Q", "LUMBER_FINISH_TYPE_NOT_IN_EFFECT"),
        nonCls("volume code for any finish", line -> line.finish = null),
        // A volume code cannot be matched to a size that is missing, so only that is reported.
        nonCls(
            "thickness missing",
            line -> {
              line.thickness = null;
              line.volumeCodeFits = false;
            },
            "LUMBER_THICKNESS_REQUIRED"),
        nonCls("width negative", line -> line.width = -1, "LUMBER_WIDTH_INVALID"),
        nonCls("width zero", line -> line.width = 0));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lumberErrors")
  void lumberErrorsBlockEvenAnOverriddenLine(
      String name, LumberLine line, List<String> expectedCodes) {
    line.overridden = true;

    List<MillReportFinding> findings = check(line, "Z1");

    assertThat(errors(findings)).isEqualTo(expectedCodes);
    assertThat(flags(findings)).isEmpty();
  }

  static Stream<Arguments> lumberFlags() {
    return Stream.of(
        cls("nothing unusual", line -> {}),
        cls(
            "grade OT with a description",
            line -> line.graded("OT", "R").gradeDescription = "Blocks",
            "GRD_OT"),
        cls("description of another grade", line -> line.gradeDescription = "Blocks", "GRD1"),
        cls(
            "thickness 12 and width 14",
            line -> {
              line.thickness = 12;
              line.width = 14;
            }),
        cls(
            "thickness 13 and width 15",
            line -> {
              line.thickness = 13;
              line.width = 15;
            },
            "MAX_THK_C",
            "MAX_WID_C"),
        cls("stud 2 by 6", line -> line.graded("ST", "S").width = 6),
        cls(
            "stud 3 by 7",
            line -> {
              line.graded("ST", "S").width = 7;
              line.thickness = 3;
            },
            "STUD_THICK",
            "STUD_WID"),
        cls(
            "stud of a grade other than ST, 3 by 7",
            line -> {
              line.graded("EC", "S").width = 7;
              line.thickness = 3;
              line.price = "400";
            }),
        cls("thicker than wide", line -> line.thickness = 6, "WID_THICK"),
        cls(
            "negative volume and amount",
            line -> {
              line.volume = "-0.001";
              line.amount = "-0.01";
            },
            "NEG_VOL",
            "NEG_AMT"),
        cls("price just under the maximum", line -> line.price = "899.99"),
        cls("price at the maximum", line -> line.price = "900", "CLS_RNG_H"),
        cls("price at the minimum", line -> line.price = "300"),
        cls("price under the minimum", line -> line.price = "299.99", "CLS_RNG_L"),
        cls("price missing", line -> line.price = null, "CLS_RNG_L"),
        cls("no price range set", line -> line.graded("AD", "R").price = "1"),
        nonCls("nothing unusual", line -> {}),
        nonCls(
            "350 by 350",
            line -> {
              line.thickness = 350;
              line.width = 350;
            }),
        nonCls(
            "351 by 351",
            line -> {
              line.thickness = 351;
              line.width = 351;
            },
            "MAX_THK_NC",
            "MAX_WID_NC"),
        nonCls("price at the maximum", line -> line.price = "1200"),
        nonCls("price over the maximum", line -> line.price = "1200.01", "NC_RNG_H"),
        nonCls("price under the minimum", line -> line.price = "399.99", "NC_RNG_L"),
        nonCls("price missing", line -> line.price = null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("lumberFlags")
  void lumberFlagsAreRaisedUntilTheLineIsOverridden(
      String name, LumberLine line, List<String> expectedCodes) {
    assertThat(flags(check(line, "Z1"))).isEqualTo(expectedCodes);
    assertThat(errors(check(line, "Z1"))).isEmpty();

    line.overridden = true;
    assertThat(check(line, "Z1")).isEmpty();
  }

  @Test
  void lumberFromAMillWithoutAPriceZoneIsFlagged() {
    assertThat(flags(check(new LumberLine(), null))).containsExactly("CLS_RNG_L");
    assertThat(flags(check(LumberLine.nonCls(), null))).containsExactly("NC_RNG_L");
  }

  static Stream<Arguments> chipErrors() {
    return Stream.of(
        chip("nothing wrong", line -> {}),
        chip("volume code missing", line -> line.volumeCode = null, "CHIP_VOLUME_CODE_REQUIRED"),
        chip("volume code", line -> line.volumeCodeInEffect = false, "CHIP_VOLUME_CODE_INVALID"),
        chip(
            "species missing",
            line -> line.species = null,
            ChipLineValidator.CHIP_SPECIES_REQUIRED),
        chip(
            "species",
            line -> line.species = "XX",
            ChipLineValidator.CHIP_ROLLUP_SPECIES_INVALID),
        chip(
            "destination missing",
            line -> line.destination = null,
            ChipLineValidator.CHIP_DESTINATION_REQUIRED),
        chip(
            "destination",
            line -> line.destination = "XX",
            ChipLineValidator.CHIP_DESTINATION_INVALID),
        chip(
            "destination OTH without a description",
            line -> line.destination = "OTH",
            ChipLineValidator.CHIP_DESTINATION_DESCRIPTION_REQUIRED));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("chipErrors")
  void chipErrorsBlockEvenAnOverriddenLine(
      String name, ChipLine line, List<String> expectedCodes) {
    line.overridden = true;

    List<MillReportFinding> findings = check(line, "Z1");

    assertThat(errors(findings)).isEqualTo(expectedCodes);
    assertThat(flags(findings)).isEmpty();
  }

  static Stream<Arguments> chipFlags() {
    return Stream.of(
        chip(
            "destination OTH with a description",
            line -> {
              line.destination = "OTH";
              line.description = "Pellet plant";
            },
            "CHIP_DEST"),
        chip(
            "description of another destination",
            line -> line.description = "Pellet plant",
            "CHP_DEST_2"),
        chip(
            "negative volume and amount",
            line -> {
              line.volume = "-1";
              line.amount = "-1";
            },
            "NEG_VOL",
            "NEG_AMT"),
        chip("price at the maximum", line -> line.price = "200"),
        chip("price over the maximum", line -> line.price = "200.01", "CH_RNG_H"),
        chip("price under the minimum", line -> line.price = "79.99", "CH_RNG_L"),
        chip("no price range set for whole logs", line -> line.wholeLog = "Y"),
        chip("price missing", line -> line.price = null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("chipFlags")
  void chipFlagsAreRaisedUntilTheLineIsOverridden(
      String name, ChipLine line, List<String> expectedCodes) {
    assertThat(flags(check(line, "Z1"))).isEqualTo(expectedCodes);
    assertThat(errors(check(line, "Z1"))).isEmpty();

    line.overridden = true;
    assertThat(check(line, "Z1")).isEmpty();
  }

  @Test
  void chipsFromAMillWithoutAPriceZoneSkipOnlyThePriceCheck() {
    ChipLine line = new ChipLine();
    line.price = "1";
    line.volume = "-1";

    assertThat(flags(check(line, null))).containsExactly("NEG_VOL");
  }

  @Test
  void findingsNameTheLineAndReferenceDataIsReadForTheReportMonth() {
    LumberLine lumberLine = new LumberLine();
    lumberLine.speciesAllowed = false;
    ChipLine chipLine = new ChipLine();
    chipLine.species = "XX";

    assertThat(check(lumberLine, "Z1"))
        .singleElement()
        .satisfies(
            finding -> {
              assertThat(finding.submittedDetail().detailType()).isEqualTo(DetailType.LUMBER);
              assertThat(finding.submittedDetail().positionInFile()).isEqualTo(3);
              assertThat(finding.xmlLineNumber()).isNull();
              assertThat(finding.message())
                  .isEqualTo("Species SP is not a lumber species in effect on 2026-03-31.");
            });
    assertThat(check(chipLine, "Z1"))
        .singleElement()
        .satisfies(
            finding -> {
              assertThat(finding.submittedDetail().detailType()).isEqualTo(DetailType.CHIP);
              assertThat(finding.submittedDetail().positionInFile()).isEqualTo(2);
              assertThat(finding.message())
                  .isEqualTo("Species XX is not in effect on 2026-03-31.");
            });
    assertThat(lumberFacts.referenceDatesAsked()).isNotEmpty().containsOnly(MARCH_31);
    assertThat(chipFacts.lookups)
        .isNotEmpty()
        .allMatch(lookup -> lookup.referenceDate().equals(MARCH_31));
  }
}
