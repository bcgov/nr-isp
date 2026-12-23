package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ca.bc.gov.nrs.isp.millreportvalidation.DerivedLumberLine.LumberGroup;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberConversionFactor;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberGrade;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberSpecies;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts.LumberUnitPriceRange;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.Kind;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParseResult;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParser;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedLumberLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReportSubmitter;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.util.unit.DataSize;

/**
 * Lumber line rules for CLS and non-CLS lines. Unless a test says otherwise, the report is for
 * October 2026 from a mill in selling price zone Z1, and the reference data is assumed:
 * synthetic, not production.
 */
class LumberLineValidatorTest {

  private static final String ZONE = "Z1";
  private static final LocalDate OCTOBER_2026_LAST_DAY = LocalDate.of(2026, 10, 31);
  private static final long SP = 17L;
  private static final long FI = 9L;
  private static final long CE = 6L;
  private static final long WH = 20L;

  private final LumberLineValidator validator = new LumberLineValidator();
  private final AssumedLumberReferenceFacts facts = new AssumedLumberReferenceFacts();

  @Test
  void acceptsAValidClsLineWithoutFindings() {
    LumberLineValidationResult result = validate(clsLine().build());

    assertThat(result.findings()).isEmpty();
    assertThat(result.derivedLumberLines())
        .containsExactly(
            clsDerived(1, 18, SP, "2B", null, "R", 2, 4, "10.000", "5000.00", "10.000", "500.00"));
  }

  @Test
  void codesAreStable() {
    assertThat(
            List.of(
                LumberLineValidator.LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID,
                LumberLineValidator.LUMBER_SPECIES_REQUIRED,
                LumberLineValidator.LUMBER_SPECIES_NOT_IN_EFFECT,
                LumberLineValidator.LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER,
                LumberLineValidator.LUMBER_LENGTH_REQUIRED,
                LumberLineValidator.LUMBER_GRADE_REQUIRED,
                LumberLineValidator.LUMBER_GRADE_NOT_IN_EFFECT,
                LumberLineValidator.LUMBER_GRADE_DESCRIPTION_REQUIRED,
                LumberLineValidator.LUMBER_GRADE_DESCRIPTION_TOO_LONG,
                LumberLineValidator.LUMBER_SIZE_REQUIRED,
                LumberLineValidator.LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN,
                LumberLineValidator.LUMBER_SIZE_INVALID,
                LumberLineValidator.LUMBER_THICKNESS_REQUIRED,
                LumberLineValidator.LUMBER_THICKNESS_INVALID,
                LumberLineValidator.LUMBER_WIDTH_REQUIRED,
                LumberLineValidator.LUMBER_WIDTH_INVALID,
                LumberLineValidator.LUMBER_CLS_VOLUME_UNIT_INVALID,
                LumberLineValidator.LUMBER_NON_CLS_PRODUCT_NOT_IN_EFFECT,
                LumberLineValidator.LUMBER_VOLUME_UNIT_REQUIRED,
                LumberLineValidator.LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED,
                LumberLineValidator.LUMBER_FINISH_TYPE_REQUIRED,
                LumberLineValidator.LUMBER_FINISH_TYPE_NOT_IN_EFFECT,
                LumberLineValidator.LUMBER_VOLUME_OUT_OF_RANGE,
                LumberLineValidator.LUMBER_AMOUNT_OUT_OF_RANGE,
                LumberLineValidator.LUMBER_CONVERTED_VOLUME_TOO_LARGE,
                LumberLineValidator.LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE,
                LumberLineValidator.LUMBER_INVOICE_NUMBER_TOO_LONG))
        .containsExactly(
            "LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID",
            "LUMBER_SPECIES_REQUIRED",
            "LUMBER_SPECIES_NOT_IN_EFFECT",
            "LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER",
            "LUMBER_LENGTH_REQUIRED",
            "LUMBER_GRADE_REQUIRED",
            "LUMBER_GRADE_NOT_IN_EFFECT",
            "LUMBER_GRADE_DESCRIPTION_REQUIRED",
            "LUMBER_GRADE_DESCRIPTION_TOO_LONG",
            "LUMBER_SIZE_REQUIRED",
            "LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN",
            "LUMBER_SIZE_INVALID",
            "LUMBER_THICKNESS_REQUIRED",
            "LUMBER_THICKNESS_INVALID",
            "LUMBER_WIDTH_REQUIRED",
            "LUMBER_WIDTH_INVALID",
            "LUMBER_CLS_VOLUME_UNIT_INVALID",
            "LUMBER_NON_CLS_PRODUCT_NOT_IN_EFFECT",
            "LUMBER_VOLUME_UNIT_REQUIRED",
            "LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED",
            "LUMBER_FINISH_TYPE_REQUIRED",
            "LUMBER_FINISH_TYPE_NOT_IN_EFFECT",
            "LUMBER_VOLUME_OUT_OF_RANGE",
            "LUMBER_AMOUNT_OUT_OF_RANGE",
            "LUMBER_CONVERTED_VOLUME_TOO_LARGE",
            "LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE",
            "LUMBER_INVOICE_NUMBER_TOO_LONG");
  }

  @Test
  void flagCodesAreTheStoredMessageNames() {
    assertThat(
            List.of(
                LumberLineValidator.FLAG_OTHER_GRADE,
                LumberLineValidator.FLAG_GRADE_DESCRIPTION_GIVEN,
                LumberLineValidator.FLAG_CLS_THICKNESS_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_CLS_WIDTH_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_STUD_THICKNESS_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_STUD_WIDTH_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_THICKNESS_GREATER_THAN_WIDTH,
                LumberLineValidator.FLAG_NEGATIVE_VOLUME,
                LumberLineValidator.FLAG_NEGATIVE_AMOUNT,
                LumberLineValidator.FLAG_CLS_PRICE_AT_OR_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_CLS_PRICE_BELOW_RANGE,
                LumberLineValidator.FLAG_NON_CLS_THICKNESS_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_NON_CLS_WIDTH_ABOVE_MAXIMUM,
                LumberLineValidator.FLAG_NO_SINGLE_CONVERSION_FACTOR,
                LumberLineValidator.FLAG_NON_CLS_PRICE_ABOVE_RANGE,
                LumberLineValidator.FLAG_NON_CLS_PRICE_BELOW_RANGE))
        .containsExactly(
            "GRD_OT",
            "GRD1",
            "MAX_THK_C",
            "MAX_WID_C",
            "STUD_THICK",
            "STUD_WID",
            "WID_THICK",
            "NEG_VOL",
            "NEG_AMT",
            "CLS_RNG_H",
            "CLS_RNG_L",
            "MAX_THK_NC",
            "MAX_WID_NC",
            "CONVERT",
            "NC_RNG_H",
            "NC_RNG_L")
        .allMatch(messageName -> messageName.length() <= 10);
  }

  /** The synthetic fixture files, parsed by the real parser. */
  @Nested
  class UploadedFixtures {

    private static final List<String> ANY_CONTENT_SCHEMA =
        List.of(
            "mill-report-xml/any-content-schema/esf-any-content.xsd",
            "mill-report-xml/any-content-schema/isp-any-content.xsd");

    private final MillReportXmlParser parser =
        new MillReportXmlParser(
            new MillReportXmlProperties(DataSize.ofMegabytes(1), true, ANY_CONTENT_SCHEMA));

    @Test
    void fixture01ClsOnlyDerivesTheExpectedLinesWithoutFindings() {
      LumberLineValidationResult result = validateFixture("01-cls-only.xml");

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines())
          .containsExactly(
              withInvoiceNumber(
                  clsDerived(
                      1, 18, SP, "2B", null, "R", 2, 4, "120.500", "66275.00", "120.500", "550.00"),
                  "X1-INV-0101"),
              clsDerived(
                  2, 29, SP, "EC", null, "S", 2, 4, "40.250", "12880.00", "40.250", "320.00"),
              clsDerived(
                  3, 39, FI, "ST", null, "S", 2, 6, "10.000", "3500.00", "10.000", "350.00"));
    }

    @Test
    void fixture08CorrectionDerivesTheExpectedLinesWithoutFindings() {
      LumberLineValidationResult result = validateFixture("08-corrected-01.xml");

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines())
          .containsExactly(
              withInvoiceNumber(
                  clsDerived(
                      1, 18, SP, "2B", null, "R", 2, 4, "125.000", "68750.00", "125.000", "550.00"),
                  "X1-INV-0101"),
              clsDerived(
                  2, 29, SP, "EC", null, "S", 2, 4, "40.250", "12880.00", "40.250", "320.00"));
    }

    @Test
    void fixture02NonClsOnlyConvertsTheFirstLineAndLeavesTheSecondForStaff() {
      LumberLineValidationResult result = validateFixture("02-non-cls-only.xml");

      assertThat(result.derivedLumberLines())
          .containsExactly(
              nonClsDerived(
                  1, 18, SP, "3E", 38, 89, "MBM", "D", "24.000", "13500.00", "35.801", "377.09"),
              nonClsDerived(2, 28, SP, null, 50, 120, "M3", "R", "3.500", "1200.00", null, null));
      assertThat(result.findings())
          .extracting(
              MillReportFinding::kind,
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::submittedDetail,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "NC_RNG_L",
                  18,
                  lumberDetail(1),
                  "The average unit price looks low. Please verify the volume and amount."),
              tuple(
                  Kind.REVIEW_FLAG,
                  "CONVERT",
                  28,
                  lumberDetail(2),
                  "No conversion factor matches volume unit M3, finish R, thickness 50 mm and"
                      + " width 120 mm. Staff will complete the converted volume and average price"
                      + " before approving the report."));
    }

    @Test
    void fixture04MixedDerivesEveryLumberLineWithItsFlags() {
      LumberLineValidationResult result = validateFixture("04-mixed-with-flags.xml");

      assertThat(result.derivedLumberLines())
          .containsExactly(
              clsDerived(
                  1,
                  18,
                  SP,
                  "2B",
                  "Synthetic premium",
                  "R",
                  2,
                  4,
                  "80.000",
                  "76000.00",
                  "80.000",
                  "950.00"),
              nonClsDerived(
                  2, 29, FI, "3E", 38, 89, "MBM", "D", "10.000", "9000.00", "14.917", "603.34"),
              clsDerived(
                  3,
                  39,
                  CE,
                  "OT",
                  "Synthetic mixed grade",
                  "R",
                  1,
                  6,
                  "5.000",
                  "2500.00",
                  "5.000",
                  "500.00"),
              withInvoiceNumber(
                  clsDerived(
                      4, 50, SP, "2B", null, "R", 2, 4, "-2.000", "-1100.00", "-2.000", "550.00"),
                  "X1-CREDIT-01"));
      assertThat(result.findings())
          .extracting(
              MillReportFinding::submittedDetail,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::kind,
              MillReportFinding::code)
          .containsExactly(
              tuple(lumberDetail(1), 18, Kind.REVIEW_FLAG, "GRD1"),
              tuple(lumberDetail(1), 18, Kind.REVIEW_FLAG, "CLS_RNG_H"),
              tuple(lumberDetail(3), 39, Kind.REVIEW_FLAG, "GRD_OT"),
              tuple(lumberDetail(4), 50, Kind.REVIEW_FLAG, "NEG_VOL"),
              tuple(lumberDetail(4), 50, Kind.REVIEW_FLAG, "NEG_AMT"));
    }

    /**
     * Each missing value is reported once, in file order, and a species that cannot be used gets
     * no price range flags, because there is no range to compare with.
     */
    @Test
    void fixture05ReportsEachLumberProblemOnceInFileOrder() {
      LumberLineValidationResult result = validateFixture("05-invalid-business.xml");

      assertThat(result.findings())
          .extracting(
              MillReportFinding::submittedDetail,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::kind,
              MillReportFinding::code,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  lumberDetail(1),
                  18,
                  Kind.BLOCKING_ERROR,
                  "LUMBER_THICKNESS_REQUIRED",
                  "Thickness is required."),
              tuple(
                  lumberDetail(1),
                  18,
                  Kind.BLOCKING_ERROR,
                  "LUMBER_WIDTH_REQUIRED",
                  "Width is required."),
              tuple(
                  lumberDetail(1),
                  18,
                  Kind.BLOCKING_ERROR,
                  "LUMBER_FINISH_TYPE_REQUIRED",
                  "Finish type is required for non-CLS lumber (thickWidthUom MM)."),
              tuple(
                  lumberDetail(2),
                  26,
                  Kind.BLOCKING_ERROR,
                  "LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER",
                  "Species AL is not an ISP species for lumber."),
              tuple(
                  lumberDetail(3),
                  36,
                  Kind.BLOCKING_ERROR,
                  "LUMBER_LENGTH_REQUIRED",
                  "Length is required for CLS lumber (thickWidthUom IN)."));
      assertThat(result.derivedLumberLines().get(0))
          .isEqualTo(
              nonClsDerived(
                  1, 18, WH, null, null, null, "MBM", null, "202.453", "104289.00", null, null));
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @Test
    void fixture14ReportsAnUnknownNonClsSpeciesAsAnErrorAndStillConverts() {
      LumberLineValidationResult result = validateFixture("14-legacy-noncls-unknown-species.xml");

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_SPECIES_NOT_IN_EFFECT",
                  "Species QQ is not an ISP species code in effect on 2026-10-31."));
      assertThat(result.derivedLumberLines())
          .containsExactly(
              nonClsDerived(
                  1, 17, null, "3E", 38, 89, "MBM", "D", "24.000", "13500.00", "35.801",
                  "377.09"));
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    /**
     * Both digits of a two-digit size are read, and fractional inches are refused because the
     * thickness and width columns would round them.
     */
    @Test
    void fixture12ReadsBothSizeDigitsAndRefusesFractionalInches() {
      LumberLineValidationResult result = validateFixture("12-legacy-size-and-decimals.xml");

      assertThat(result.derivedLumberLines().get(0))
          .isEqualTo(
              clsDerived(
                  1, 17, SP, "2B", null, "R", 12, 12, "10.000", "6000.00", "10.000", "600.00"));
      DerivedLumberLine fractionalLine = result.derivedLumberLines().get(1);
      assertThat(fractionalLine.thickness()).isNull();
      assertThat(fractionalLine.width()).isNull();
      assertThat(fractionalLine.lumberProductCode()).isNull();
      assertThat(result.findings())
          .extracting(
              MillReportFinding::kind,
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::submittedDetail,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.BLOCKING_ERROR,
                  "LUMBER_THICKNESS_INVALID",
                  27,
                  lumberDetail(2),
                  "Thickness 1.5 must be a whole number of inches from 1 to 999."),
              tuple(
                  Kind.BLOCKING_ERROR,
                  "LUMBER_WIDTH_INVALID",
                  27,
                  lumberDetail(2),
                  "Width 5.5 must be a whole number of inches from 1 to 999."));
    }

    /** A description longer than its column is reported, not left to fail on insert. */
    @Test
    void fixture15RefusesAGradeDescriptionTooLongToStore() {
      LumberLineValidationResult result = validateFixture("15-legacy-long-grade-description.xml");

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code)
          .containsExactly(
              tuple(Kind.REVIEW_FLAG, "GRD_OT"),
              tuple(Kind.BLOCKING_ERROR, "LUMBER_GRADE_DESCRIPTION_TOO_LONG"));
      assertThat(result.findings().get(1).message())
          .isEqualTo(
              "Grade description is too long to store: it takes 150 bytes and the limit is 120."
                  + " Letters with accents and other characters outside plain English take 2 to 4"
                  + " bytes each.");
      assertThat(result.derivedLumberLines().get(0))
          .isEqualTo(
              clsDerived(1, 17, CE, "OT", null, "R", 1, 6, "5.000", "2500.00", "5.000", "500.00"));
    }

    @Test
    void fixture16RefusesAnUnknownThicknessAndWidthUnit() {
      LumberLineValidationResult result = validateFixture("16-legacy-unknown-thickwidth-uom.xml");

      assertThat(result.findings())
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::submittedDetail,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID",
                  17,
                  lumberDetail(1),
                  "thickWidthUom must be IN for CLS lumber or MM for non-CLS lumber, not 'CM'."));
      assertThat(result.derivedLumberLines().get(0).lumberGroup()).isNull();
      assertThat(facts.questionsAsked).isEmpty();
    }

    private LumberLineValidationResult validateFixture(String fixture) {
      MillReportXmlParseResult parseResult = parser.parse(fixtureBytes(fixture));
      assertThat(parseResult.errors()).isEmpty();
      LumberLineValidationResult result =
          validator.validateUploadedLumberLines(parseResult.submittedMillReport(), ZONE, facts);
      assertThat(facts.referenceDatesAsked()).allMatch(OCTOBER_2026_LAST_DAY::equals);
      return result;
    }

    private static byte[] fixtureBytes(String fixture) {
      String resource = "mill-report-xml/submissions/" + fixture;
      try (InputStream stream =
          LumberLineValidatorTest.class.getClassLoader().getResourceAsStream(resource)) {
        assertThat(stream).as(resource).isNotNull();
        return stream.readAllBytes();
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
  }

  @Nested
  class ThicknessAndWidthUnit {

    @ParameterizedTest
    @ValueSource(strings = {"CM", "in", "", " IN"})
    void refusesAnyUnitOtherThanInOrMmAndDerivesNothingElse(String thicknessAndWidthUnit) {
      LumberLineValidationResult result =
          validate(clsLine().thicknessAndWidthUnit(thicknessAndWidthUnit).build());

      assertThat(codes(result)).containsExactly("LUMBER_THICKNESS_AND_WIDTH_UNIT_INVALID");
      assertThat(result.derivedLumberLines())
          .containsExactly(
              new DerivedLumberLine(
                  lumberDetail(1),
                  18,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null,
                  null));
    }

    @Test
    void inchesMakeAClsLineWithVolumeCode0M() {
      DerivedLumberLine derived = derivedLine(clsLine().build());

      assertThat(derived.lumberGroup()).isEqualTo(LumberGroup.CLS);
      assertThat(derived.ispLumberVolConvFactorId()).isEqualTo("0M");
      assertThat(derived.finishType()).isNull();
    }
  }

  @Nested
  class ClsSize {

    @ParameterizedTest
    @CsvSource({
      "2x4, 2, 4",
      "2X4, 2, 4",
      "1x6, 1, 6",
      "2x10, 2, 10",
      "12x12, 12, 12",
      "9x9, 9, 9",
      "2x04, 2, 4"
    })
    void readsBothDigitsOfThicknessAndWidthFromSize(
        String size, int expectedThickness, int expectedWidth) {
      LumberLineValidationResult result = validate(clsLine().size(size).build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::thickness, DerivedLumberLine::width)
          .containsExactly(expectedThickness, expectedWidth);
    }

    @Test
    void twoDigitThicknessGreaterThanWidthIsFlagged() {
      LumberLineValidationResult result = validate(clsLine().size("10x2").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "WID_THICK",
                  "Thickness 10 is greater than width 2. Staff will review it before approving the"
                      + " report."));
      assertThat(result.derivedLumberLines().get(0).thickness()).isEqualTo(10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3E", "2x", "x4", "0x4", "2x100", "100x2", " 2x4", "2.5x4", "2 x 4"})
    void refusesASizeNotWrittenAsThicknessXWidth(String size) {
      LumberLineValidationResult result = validate(clsLine().size(size).build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_SIZE_INVALID",
                  "Size '"
                      + size
                      + "' must be the thickness and width in whole inches separated by x, such"
                      + " as 2x4 or 12x12."));
      assertThat(result.derivedLumberLines().get(0).thickness()).isNull();
    }

    @Test
    void refusesAZeroWidthInSize() {
      assertThat(codes(validate(clsLine().size("2x0").build())))
          .containsExactly("LUMBER_WIDTH_INVALID");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void needsSizeOrThicknessAndWidth(String blankSize) {
      assertThat(codes(validate(clsLine().size(blankSize).build())))
          .containsExactly("LUMBER_SIZE_REQUIRED");
    }

    @Test
    void readsExplicitThicknessAndWidthWhenThereIsNoSize() {
      LumberLineValidationResult result =
          validate(clsLine().grade("ST").thicknessAndWidth("2.00", "6").build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::thickness, DerivedLumberLine::width)
          .containsExactly(2, 6);
    }

    @Test
    void refusesSizeTogetherWithThicknessOrWidth() {
      SubmittedLumberLine line =
          clsLine().thicknessAndWidth("2", "4").size("2x4").build();

      assertThat(codes(validate(line))).containsExactly("LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN");
      assertThat(codes(validate(clsLine().size("2x4").thickness("2").build())))
          .containsExactly("LUMBER_SIZE_AND_DIMENSIONS_BOTH_GIVEN");
    }

    @Test
    void needsTheOtherDimensionWhenOnlyOneIsGiven() {
      assertThat(codes(validate(clsLine().size(null).thickness("2").build())))
          .containsExactly("LUMBER_WIDTH_REQUIRED");
      assertThat(codes(validate(clsLine().size(null).width("4").build())))
          .containsExactly("LUMBER_THICKNESS_REQUIRED");
    }

    @ParameterizedTest
    @CsvSource({"0, 4", "-2, 4", "1.5, 4", "2.25, 4", "1000, 4"})
    void refusesAThicknessThatIsNotAWholeNumberFrom1To999(String thickness, String width) {
      LumberLineValidationResult result =
          validate(clsLine().thicknessAndWidth(thickness, width).build());

      assertThat(codes(result)).containsExactly("LUMBER_THICKNESS_INVALID");
      assertThat(result.derivedLumberLines().get(0).thickness()).isNull();
      assertThat(result.derivedLumberLines().get(0).width()).isEqualTo(4);
    }

    @ParameterizedTest
    @CsvSource({"2, 0", "2, -4", "2, 5.5"})
    void refusesAWidthThatIsNotAWholeNumberFrom1To999(String thickness, String width) {
      assertThat(codes(validate(clsLine().thicknessAndWidth(thickness, width).build())))
          .containsExactly("LUMBER_WIDTH_INVALID");
    }
  }

  @Nested
  class ClsProduct {

    @ParameterizedTest
    @CsvSource({"5, R", "6, S", "9, S", "10, R"})
    void gradeWithBothProductsIsStudsOnlyFromLength6UpToButNotIncluding10(
        int length, String expectedProduct) {
      assertThat(derivedLine(clsLine().grade("EC").length(length).build()).lumberProductCode())
          .isEqualTo(expectedProduct);
    }

    @ParameterizedTest
    @CsvSource({"2, 6, S", "3, 6, R", "2, 7, R", "1, 2, S"})
    void gradeWithBothProductsIsStudsOnlyUpTo2By6Inches(
        String thickness, String width, String expectedProduct) {
      SubmittedLumberLine line =
          clsLine().grade("EC").thicknessAndWidth(thickness, width).length(8).build();

      assertThat(derivedLine(line).lumberProductCode()).isEqualTo(expectedProduct);
    }

    @Test
    void gradeThatAllowsOnlyRandomLengthsIsRandomLengthsEvenAtStudSize() {
      assertThat(derivedLine(clsLine().grade("2B").size("2x4").length(8).build()))
          .extracting(DerivedLumberLine::lumberProductCode)
          .isEqualTo("R");
    }

    @Test
    void gradeThatAllowsOnlyStudsIsStudsEvenAtRandomLength() {
      LumberLineValidationResult result =
          validate(clsLine().grade("ST").size("2x4").length(16).build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0).lumberProductCode()).isEqualTo("S");
    }

    /** Stud length and size, which would otherwise make it studs. */
    @Test
    void gradeWhoseRollupsNameTheSameProductAllowsOnlyThatProduct() {
      assertThat(LumberLineValidator.clsProductCode(new LumberGrade("R", "R"), 2, 4, 8))
          .isEqualTo("R");
    }

    @Test
    void gradeThatAllowsOnlyOneProductDoesNotNeedValidDimensions() {
      LumberLineValidationResult result = validate(clsLine().grade("2B").size("3E").build());

      assertThat(codes(result)).containsExactly("LUMBER_SIZE_INVALID");
      assertThat(result.derivedLumberLines().get(0).lumberProductCode()).isEqualTo("R");
    }

    @ParameterizedTest
    @CsvSource({"8, S", "12, R"})
    void gradeWithoutAProductRollupFollowsLengthAndSize(int length, String expectedProduct) {
      assertThat(derivedLine(clsLine().grade("AD").length(length).build()).lumberProductCode())
          .isEqualTo(expectedProduct);
    }

    @Test
    void productIsUnknownWithoutLengthUnlessTheGradeFixesIt() {
      LumberLineValidationResult result =
          validate(clsLine().grade("EC").length(null).volumeAndAmount("10.000", "4500.00").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_LENGTH_REQUIRED",
                  "Length is required for CLS lumber (thickWidthUom IN)."));
      assertThat(result.derivedLumberLines().get(0).lumberProductCode()).isNull();
    }

    @Test
    void lengthIsRequiredEvenWhenTheGradeFixesTheProduct() {
      LumberLineValidationResult result = validate(clsLine().grade("2B").length(null).build());

      assertThat(codes(result)).containsExactly("LUMBER_LENGTH_REQUIRED");
      assertThat(result.derivedLumberLines().get(0).lumberProductCode()).isEqualTo("R");
    }
  }

  @Nested
  class ClsGrade {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void isRequired(String blankGrade) {
      LumberLineValidationResult result = validate(clsLine().grade(blankGrade).build());

      assertThat(codes(result)).containsExactly("LUMBER_GRADE_REQUIRED");
      assertThat(result.derivedLumberLines().get(0).lumberGradeCode()).isNull();
    }

    @Test
    void mustBeInEffectOnTheReportMonthsLastDay() {
      LumberLineValidationResult result = validate(clsLine().grade("ZZ").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_GRADE_NOT_IN_EFFECT",
                  "Grade ZZ is not a lumber grade in effect on 2026-10-31."));
      assertThat(result.derivedLumberLines().get(0).lumberGradeCode()).isNull();
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    @Test
    void otherGradeWithADescriptionIsFlagged() {
      LumberLineValidationResult result =
          validate(clsLine().species("CE").grade("OT").gradeDescription("Mixed").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code)
          .containsExactly(tuple(Kind.REVIEW_FLAG, "GRD_OT"));
      assertThat(result.derivedLumberLines().get(0).gradeDescription()).isEqualTo("Mixed");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void otherGradeNeedsADescription(String blankDescription) {
      assertThat(
              codes(
                  validate(
                      clsLine()
                          .species("CE")
                          .grade("OT")
                          .gradeDescription(blankDescription)
                          .build())))
          .containsExactly("LUMBER_GRADE_DESCRIPTION_REQUIRED");
    }

    @Test
    void descriptionWithAListedGradeIsFlagged() {
      LumberLineValidationResult result =
          validate(clsLine().gradeDescription("Synthetic premium").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "GRD1",
                  "A grade description was given for grade 2B. Staff will review it before"
                      + " approving the report."));
    }

    @Test
    void descriptionMayTake120BytesButNoMore() {
      SubmittedLumberLine longestStorable =
          clsLine().species("CE").grade("OT").gradeDescription("D".repeat(120)).build();
      SubmittedLumberLine tooLong =
          clsLine().species("CE").grade("OT").gradeDescription("é".repeat(61)).build();

      assertThat(codes(validate(longestStorable))).containsExactly("GRD_OT");
      assertThat(codes(validate(tooLong)))
          .containsExactly("GRD_OT", "LUMBER_GRADE_DESCRIPTION_TOO_LONG");
    }
  }

  @Nested
  class ClsDimensionFlags {

    @ParameterizedTest
    @CsvSource({
      "12, 12, ''",
      "13, 14, MAX_THK_C",
      "2, 14, ''",
      "2, 15, MAX_WID_C",
      "13, 15, MAX_THK_C MAX_WID_C",
      "4, 4, ''",
      "4, 2, WID_THICK"
    })
    void flagsUnusualClsSizes(String thickness, String width, String expectedFlags) {
      assertThat(codes(validate(clsLine().thicknessAndWidth(thickness, width).build())))
          .containsExactlyElementsOf(flagList(expectedFlags));
    }

    @ParameterizedTest
    @CsvSource({
      "2, 6, ''",
      "3, 6, STUD_THICK",
      "2, 7, STUD_WID",
      "3, 8, STUD_THICK STUD_WID",
      "13, 14, MAX_THK_C STUD_WID",
      "13, 8, MAX_THK_C STUD_WID WID_THICK",
      "2, 15, MAX_WID_C"
    })
    void flagsStudGradeStudsLargerThan2By6(String thickness, String width, String expectedFlags) {
      SubmittedLumberLine line =
          clsLine().species("FI").grade("ST").thicknessAndWidth(thickness, width).build();

      assertThat(codes(validate(line))).containsExactlyElementsOf(flagList(expectedFlags));
    }

    @Test
    void studSizeFlagsApplyOnlyToStudGradeStuds() {
      SubmittedLumberLine randomLengths =
          clsLine()
              .grade("EC")
              .thicknessAndWidth("3", "8")
              .length(8)
              .volumeAndAmount("10.000", "4500.00")
              .build();

      assertThat(derivedLine(randomLengths).lumberProductCode()).isEqualTo("R");
      assertThat(codes(validate(randomLengths))).isEmpty();
    }
  }

  @Nested
  class Species {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void isRequired(String blankSpecies) {
      LumberLineValidationResult result = validate(clsLine().species(blankSpecies).build());

      assertThat(codes(result)).containsExactly("LUMBER_SPECIES_REQUIRED");
      assertThat(result.derivedLumberLines().get(0).ispTreeSpeciesId()).isNull();
    }

    @Test
    void mustBeAllowedForLumberAndThenHasNoPriceRangeCheck() {
      LumberLineValidationResult result =
          validate(clsLine().species("AL").volumeAndAmount("10.000", "50000.00").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_SPECIES_NOT_ALLOWED_FOR_LUMBER",
                  "Species AL is not an ISP species for lumber."));
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    @Test
    void mustBeInEffect() {
      assertThat(validate(clsLine().species("QQ").build()).findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_SPECIES_NOT_IN_EFFECT",
                  "Species QQ is not an ISP species code in effect on 2026-10-31."));
    }

    @Test
    void isLookedUpExactlyAsSubmitted() {
      validate(clsLine().species("sp").build());

      assertThat(facts.questionsAsked).contains("species sp");
    }
  }

  @Nested
  class ClsVolumeUnit {

    @ParameterizedTest
    @ValueSource(strings = {"M3", "mbm", ""})
    void mustBeThousandBoardFeet(String volumeUnit) {
      assertThat(validate(clsLine().volumeUnit(volumeUnit).build()).findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_CLS_VOLUME_UNIT_INVALID",
                  "volumeUnitOfMeasure must be MBM for CLS lumber, not '" + volumeUnit + "'."));
    }

    /** 10 M3 is not 10 MBM, so a price worked out from it would mean nothing. */
    @Test
    void nothingIsConvertedOrPricedFromAnotherUnit() {
      LumberLineValidationResult result =
          validate(clsLine().volumeUnit("M3").volumeAndAmount("10.000", "2500.00").build());

      assertThat(codes(result)).containsExactly("LUMBER_CLS_VOLUME_UNIT_INVALID");
      DerivedLumberLine derived = result.derivedLumberLines().get(0);
      assertThat(derived.ispLumberVolConvFactorId()).isNull();
      assertThat(derived.convertedVolume()).isNull();
      assertThat(derived.averageUnitPrice()).isNull();
      assertThat(derived.volume()).isEqualTo(new BigDecimal("10.000"));
    }

    @Test
    void isKeptOnTheDerivedLine() {
      assertThat(derivedLine(clsLine().build()).volumeUnitOfMeasure()).isEqualTo("MBM");
    }
  }

  @Nested
  class VolumeAmountAndPrice {

    @Test
    void zeroVolumeHasNoAveragePriceAndIsFlaggedAsLow() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("0.000", "5000.00").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "CLS_RNG_L",
                  "Average price cannot be calculated because the volume is zero. Staff will"
                      + " review the line before approving the report."));
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::convertedVolume, DerivedLumberLine::averageUnitPrice)
          .containsExactly(new BigDecimal("0.000"), null);
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    @Test
    void zeroAmountHasAZeroPriceBelowTheRange() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("10.000", "0.00").build());

      assertThat(codes(result)).containsExactly("CLS_RNG_L");
      assertThat(result.derivedLumberLines().get(0).averageUnitPrice())
          .isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void negativeVolumeAndAmountAreFlaggedAndGiveAPositivePrice() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("-2.000", "-1100.00").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "NEG_VOL",
                  "Volume -2.000 is negative. Staff will review it before approving the report."),
              tuple(
                  Kind.REVIEW_FLAG,
                  "NEG_AMT",
                  "Amount -1100.00 is negative. Staff will review it before approving the"
                      + " report."));
      assertThat(result.derivedLumberLines().get(0))
          .extracting(
              DerivedLumberLine::volume,
              DerivedLumberLine::totalSales,
              DerivedLumberLine::convertedVolume,
              DerivedLumberLine::averageUnitPrice)
          .containsExactly(
              new BigDecimal("-2.000"),
              new BigDecimal("-1100.00"),
              new BigDecimal("-2.000"),
              new BigDecimal("550.00"));
    }

    @Test
    void negativeVolumeWithAPositiveAmountGivesANegativePriceBelowTheRange() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("-2.000", "1100.00").build());

      assertThat(codes(result)).containsExactly("NEG_VOL", "CLS_RNG_L");
      assertThat(result.derivedLumberLines().get(0).averageUnitPrice())
          .isEqualTo(new BigDecimal("-550.00"));
    }

    @ParameterizedTest
    @CsvSource({
      "2.000, 10.01, 5.01",
      "2.000, -10.01, -5.01",
      "3.000, 1000.00, 333.33",
      "3.000, 2000.00, 666.67",
      "0.001, 0.01, 10.00"
    })
    void averagePriceIsRoundedHalfAwayFromZero(
        String volume, String amount, String expectedAveragePrice) {
      SubmittedLumberLine line = clsLine().grade("AD").volumeAndAmount(volume, amount).build();

      assertThat(derivedLine(line).averageUnitPrice())
          .isEqualTo(new BigDecimal(expectedAveragePrice));
    }

    @Test
    void storesVolumeAndAmountAtColumnScaleIgnoringTrailingZeros() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("10.0000", "5000.000").build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::volume, DerivedLumberLine::totalSales)
          .containsExactly(new BigDecimal("10.000"), new BigDecimal("5000.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0001", "10000000.000", "99999999"})
    void refusesAVolumeThatDoesNotFitItsColumn(String volume) {
      LumberLineValidationResult result =
          validate(clsLine().grade("AD").volumeAndAmount(volume, "5000.00").build());

      assertThat(codes(result)).containsExactly("LUMBER_VOLUME_OUT_OF_RANGE");
      assertThat(result.derivedLumberLines().get(0))
          .extracting(
              DerivedLumberLine::volume,
              DerivedLumberLine::convertedVolume,
              DerivedLumberLine::averageUnitPrice)
          .containsOnlyNulls();
    }

    @Test
    void acceptsTheLargestVolumeAndAmountTheColumnsHold() {
      LumberLineValidationResult result =
          validate(
              clsLine().grade("AD").volumeAndAmount("9999999.999", "999999999.99").build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0).averageUnitPrice())
          .isEqualTo(new BigDecimal("100.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"5000.001", "1000000000.00"})
    void refusesAnAmountThatDoesNotFitItsColumn(String amount) {
      LumberLineValidationResult result =
          validate(clsLine().grade("AD").volumeAndAmount("10.000", amount).build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code)
          .containsExactly("LUMBER_AMOUNT_OUT_OF_RANGE");
      assertThat(result.derivedLumberLines().get(0))
          .extracting(
              DerivedLumberLine::totalSales,
              DerivedLumberLine::convertedVolume,
              DerivedLumberLine::averageUnitPrice)
          .containsOnlyNulls();
    }

    @Test
    void refusesAnAveragePriceTooLargeToStore() {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("0.001", "99999999.99").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_AVERAGE_UNIT_PRICE_TOO_LARGE",
                  "Average price 99999999990.00 (amount divided by converted volume) is too large"
                      + " to store: it may have at most 9 digits before the decimal point. Check"
                      + " the volume and amount."),
              tuple(
                  "CLS_RNG_H",
                  "The average unit price looks high. Please verify the volume and amount."));
      assertThat(result.derivedLumberLines().get(0).averageUnitPrice()).isNull();
    }
  }

  @Nested
  class ClsPriceRange {

    /**
     * SP grade 2B in zone Z1 expects 300.00 to 900.00; volume is 10.000, so the price before
     * rounding is the amount divided by 10.
     */
    @ParameterizedTest
    @CsvSource({
      "2999.90, 299.99, CLS_RNG_L",
      "2999.95, 300.00, CLS_RNG_L",
      "2999.96, 300.00, CLS_RNG_L",
      "3000.00, 300.00, ''",
      "3000.04, 300.00, ''",
      "8999.96, 900.00, ''",
      "9000.00, 900.00, CLS_RNG_H",
      "9000.04, 900.00, CLS_RNG_H",
      "9000.05, 900.01, CLS_RNG_H",
      "9000.10, 900.01, CLS_RNG_H"
    })
    void flagsAnUnroundedPriceBelowTheMinimumOrAtOrAboveTheMaximum(
        String amount, String expectedAveragePrice, String expectedFlags) {
      LumberLineValidationResult result =
          validate(clsLine().volumeAndAmount("10.000", amount).build());

      assertThat(result.derivedLumberLines().get(0).averageUnitPrice())
          .isEqualTo(new BigDecimal(expectedAveragePrice));
      assertThat(codes(result)).containsExactlyElementsOf(flagList(expectedFlags));
      assertThat(facts.unitPriceRangeLookups)
          .containsExactly(new UnitPriceRangeLookup("CLS", ZONE, SP, "2B", OCTOBER_2026_LAST_DAY));
    }

    @ParameterizedTest
    @CsvSource({"9000.00, high", "9000.04, high", "2999.96, low", "9500.00, high"})
    void messagesKeepMinistryLimitsPrivateEvenWhenThePriceRoundsToALimit(
        String amount, String direction) {
      assertThat(validate(clsLine().volumeAndAmount("10.000", amount).build()).findings())
          .extracting(MillReportFinding::message)
          .containsExactly(
              "The average unit price looks " + direction
                  + ". Please verify the volume and amount.");
    }

    /** A credit divides two negatives; the comparison must not flip with the signs. */
    @ParameterizedTest
    @CsvSource({
      "-9000.04, NEG_VOL NEG_AMT CLS_RNG_H",
      "-9000.00, NEG_VOL NEG_AMT CLS_RNG_H",
      "-8999.96, NEG_VOL NEG_AMT",
      "-2999.96, NEG_VOL NEG_AMT CLS_RNG_L",
      "-3000.04, NEG_VOL NEG_AMT"
    })
    void aCreditIsComparedOnItsPrice(String amount, String expectedFlags) {
      assertThat(codes(validate(clsLine().volumeAndAmount("-10.000", amount).build())))
          .containsExactlyElementsOf(flagList(expectedFlags));
    }

    @Test
    void contradictoryPriceLimitsAreAReferenceDataFailure() {
      assertThatThrownBy(() -> range("900.00", "300.00"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("The minimum lumber unit price exceeds the maximum");
    }

    @Test
    void equalLimitsAreAllowedAndTriggerOnlyTheClsHighFlagAtEquality() {
      facts.clsUnitPriceRanges.put("Z1/17/2B", List.of(range("500.00", "500.00")));

      assertThat(codes(validate(clsLine().build()))).containsExactly("CLS_RNG_H");
    }

    @Test
    void noRangeForTheSpeciesAndGradeMeansNoFlag() {
      SubmittedLumberLine line =
          clsLine()
              .species("CE")
              .grade("OT")
              .gradeDescription("Mixed")
              .volumeAndAmount("1.000", "99999.00")
              .build();

      assertThat(codes(validate(line))).containsExactly("GRD_OT");
    }

    @Test
    void aPriceOutsideAnyOfSeveralRangesIsFlaggedOnce() {
      facts.clsUnitPriceRanges.put(
          "Z1/17/2B",
          List.of(
              range("300.00", "900.00"), range("400.00", "1000.00"), range("200.00", "800.00")));

      assertThat(codes(validate(clsLine().volumeAndAmount("10.000", "9500.00").build())))
          .containsExactly("CLS_RNG_H");
      assertThat(codes(validate(clsLine().volumeAndAmount("10.000", "3500.00").build())))
          .containsExactly("CLS_RNG_L");
    }
  }

  @Nested
  class InvoiceNumber {

    @Test
    void mayTake50BytesButNoMore() {
      assertThat(validate(clsLine().invoiceNumber("I".repeat(50)).build()).findings()).isEmpty();
      assertThat(validate(clsLine().invoiceNumber("é".repeat(25)).build()).findings()).isEmpty();

      LumberLineValidationResult tooLong =
          validate(clsLine().invoiceNumber("é".repeat(26)).build());

      assertThat(tooLong.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_INVOICE_NUMBER_TOO_LONG",
                  "Invoice number is too long to store: it takes 52 bytes and the limit is 50."
                      + " Letters with accents and other characters outside plain English take 2 to"
                      + " 4 bytes each."));
      assertThat(tooLong.derivedLumberLines().get(0).invoiceNumber()).isNull();
    }

    @Test
    void isKeptAsSubmitted() {
      assertThat(derivedLine(clsLine().invoiceNumber(" INV-1 ").build()).invoiceNumber())
          .isEqualTo(" INV-1 ");
    }
  }

  @Nested
  class FindingsAndReferenceData {

    @Test
    void findingsFollowTheFileAndBelongToTheirLine() {
      SubmittedLumberLine first = clsLine().xmlLineNumber(18).species("QQ").build();
      SubmittedLumberLine second = clsLine().xmlLineNumber(29).build();
      SubmittedLumberLine third =
          clsLine().xmlLineNumber(39).grade(null).volumeAndAmount("-1.000", "-500.00").build();

      assertThat(validate(first, second, third).findings())
          .extracting(
              MillReportFinding::submittedDetail,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::kind,
              MillReportFinding::code)
          .containsExactly(
              tuple(lumberDetail(1), 18, Kind.BLOCKING_ERROR, "LUMBER_SPECIES_NOT_IN_EFFECT"),
              tuple(lumberDetail(3), 39, Kind.BLOCKING_ERROR, "LUMBER_GRADE_REQUIRED"),
              tuple(lumberDetail(3), 39, Kind.REVIEW_FLAG, "NEG_VOL"),
              tuple(lumberDetail(3), 39, Kind.REVIEW_FLAG, "NEG_AMT"));
    }

    @Test
    void derivesOneLinePerSubmittedLineInFileOrder() {
      LumberLineValidationResult result =
          validate(clsLine().xmlLineNumber(18).build(), clsLine().xmlLineNumber(29).build());

      assertThat(result.derivedLumberLines())
          .extracting(DerivedLumberLine::submittedDetail, DerivedLumberLine::xmlLineNumber)
          .containsExactly(tuple(lumberDetail(1), 18), tuple(lumberDetail(2), 29));
    }

    @Test
    void aReportWithoutLumberLinesHasNothingToDerive() {
      LumberLineValidationResult result = validate();

      assertThat(result.derivedLumberLines()).isEmpty();
      assertThat(result.findings()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"2026, 10, 2026-10-31", "2024, 2, 2024-02-29", "2023, 2, 2023-02-28"})
    void readsReferenceDataAsOfTheReportMonthsLastDay(
        int reportYear, int reportMonth, LocalDate expectedReferenceDate) {
      validator.validateUploadedLumberLines(
          report(reportYear, reportMonth, List.of(clsLine().build())), ZONE, facts);

      assertThat(facts.referenceDatesAsked()).containsOnly(expectedReferenceDate);
      assertThat(facts.questionsAsked)
          .containsExactly("species SP", "grade 2B", "CLS ranges Z1/17/2B");
    }

    @Test
    void aFailedSpeciesLookupPropagatesUnchanged() {
      DataAccessResourceFailureException failure = databaseUnavailable();
      facts.failure = failure;
      facts.failingQuestion = "species";

      assertThatThrownBy(() -> validate(clsLine().build())).isSameAs(failure);
    }

    @Test
    void aFailedGradeLookupPropagatesUnchanged() {
      DataAccessResourceFailureException failure = databaseUnavailable();
      facts.failure = failure;
      facts.failingQuestion = "grade";

      assertThatThrownBy(() -> validate(clsLine().build())).isSameAs(failure);
    }

    @Test
    void aFailedPriceRangeLookupPropagatesUnchanged() {
      DataAccessResourceFailureException failure = databaseUnavailable();
      facts.failure = failure;
      facts.failingQuestion = "CLS ranges";

      assertThatThrownBy(() -> validate(clsLine().build())).isSameAs(failure);
    }

    @Test
    void anAnswerOfNullIsASystemFailureNotAFinding() {
      facts.speciesByCode.put("SP", null);

      assertThatThrownBy(() -> validate(clsLine().build()))
          .isInstanceOf(NullPointerException.class);
    }

    @Test
    void readsNonClsReferenceDataAsOfTheReportMonthsLastDay() {
      validate(nonClsLine().build());

      assertThat(facts.referenceDatesAsked()).containsOnly(OCTOBER_2026_LAST_DAY);
      assertThat(facts.questionsAsked)
          .containsExactly(
              "product NC",
              "species SP",
              "unit MBM",
              "finish D",
              "factors MBM/D/38/89",
              "NCLS ranges Z1/17");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {"product", "species", "unit", "finish", "grade", "factors", "NCLS ranges"})
    void aFailedNonClsLookupPropagatesUnchanged(String failingQuestion) {
      DataAccessResourceFailureException failure = databaseUnavailable();
      facts.failure = failure;
      facts.failingQuestion = failingQuestion;

      assertThatThrownBy(() -> validate(nonClsLine().grade("2B").build())).isSameAs(failure);
    }

    /** No range is set for a blank zone, so every price check would be skipped in silence. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void needsTheSellingPriceZone(String sellPriceZoneCode) {
      assertThatThrownBy(
              () ->
                  validator.validateUploadedLumberLines(
                      report(2026, 10, List.of(clsLine().build())), sellPriceZoneCode, facts))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("sellPriceZoneCode is required");
    }

    /** A mill that sells only chips may have no zone, and its report has no lumber to price. */
    @Test
    void needsNoSellingPriceZoneWithoutLumberLines() {
      LumberLineValidationResult result =
          validator.validateUploadedLumberLines(report(2026, 10, List.of()), null, facts);

      assertThat(result.derivedLumberLines()).isEmpty();
      assertThat(result.findings()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-0.424"})
    void aConversionFactorThatIsNotMoreThanZeroIsASystemFailure(String conversionFactor) {
      assertThatThrownBy(
              () -> new LumberConversionFactor("0S", new BigDecimal(conversionFactor)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("0S");
    }

    private static DataAccessResourceFailureException databaseUnavailable() {
      return new DataAccessResourceFailureException("database unavailable");
    }
  }

  /**
   * The facts contract for grades and their product rollups, as the assumed data implements it. A
   * database implementation must pass the same cases.
   */
  @Nested
  class GradeRollupContract {

    @Test
    void aRollupDatedInTheFutureStillDecidesTheProduct() {
      assertThat(facts.gradeRollupRows)
          .filteredOn(row -> row.lumberGradeCode().equals("2B"))
          .extracting(GradeRollupRow::effectiveDate)
          .containsExactly(LocalDate.of(2104, 3, 21));

      LumberLineValidationResult result =
          validate(clsLine().grade("2B").size("2x4").length(8).build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0).lumberProductCode()).isEqualTo("R");
    }

    @Test
    void theGradeItselfMustBeInEffectOnTheReportMonthsLastDay() {
      facts.gradeRows.add(
          new GradeRow("XP", LocalDate.of(2000, 1, 1), LocalDate.of(2026, 10, 30)));
      facts.gradeRows.add(
          new GradeRow("NW", LocalDate.of(2026, 10, 31), LocalDate.of(9999, 12, 31)));

      assertThat(codes(validate(clsLine().grade("XP").build())))
          .containsExactly("LUMBER_GRADE_NOT_IN_EFFECT");
      assertThat(codes(validate(clsLine().grade("NW").build()))).isEmpty();
    }

    @Test
    void aGradeWithTwoRollupsIsASystemFailureNotAChoice() {
      facts.gradeRollupRows.add(
          new GradeRollupRow("2B", null, "S", LocalDate.of(2000, 1, 1), LocalDate.of(2010, 1, 1)));

      assertThatThrownBy(() -> validate(clsLine().grade("2B").build()))
          .isInstanceOf(IncorrectResultSizeDataAccessException.class);
    }
  }

  @Nested
  class NonClsDimensions {

    @Test
    void areReadFromThicknessAndWidthInMillimetres() {
      LumberLineValidationResult result = validate(nonClsLine().build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines())
          .containsExactly(
              nonClsDerived(
                  1, 18, SP, "3E", 38, 89, "MBM", "D", "10.000", "9000.00", "14.917", "603.34"));
    }

    @Test
    void sizeIsNotRead() {
      assertThat(validate(nonClsLine().size("2x4").build()).findings()).isEmpty();
      assertThat(codes(validate(nonClsLine().thicknessAndWidth(null, null).size("38x89").build())))
          .containsExactly("LUMBER_THICKNESS_REQUIRED", "LUMBER_WIDTH_REQUIRED");
      assertThat(facts.conversionFactorLookups).hasSize(1);
    }

    @Test
    void thicknessAndWidthAreEachRequired() {
      assertThat(codes(validate(nonClsLine().thickness(null).build())))
          .containsExactly("LUMBER_THICKNESS_REQUIRED");
      assertThat(codes(validate(nonClsLine().width(null).build())))
          .containsExactly("LUMBER_WIDTH_REQUIRED");
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
      "0, 89, LUMBER_THICKNESS_INVALID",
      "-38, 89, LUMBER_THICKNESS_INVALID",
      "38.5, 89, LUMBER_THICKNESS_INVALID",
      "38, 0, LUMBER_WIDTH_INVALID",
      "38, -89, LUMBER_WIDTH_INVALID",
      "38, 88.9, LUMBER_WIDTH_INVALID"
    })
    void mustBeWholeMillimetresFrom1To999(String thickness, String width, String expectedCode) {
      LumberLineValidationResult result =
          validate(nonClsLine().thicknessAndWidth(thickness, width).build());

      assertThat(codes(result)).containsExactly(expectedCode);
      assertThat(result.findings().get(0).message()).contains("whole number of millimetres");
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @Test
    void acceptsAWholeNumberWrittenWithDecimals() {
      assertThat(derivedLine(nonClsLine().thicknessAndWidth("38.00", "89.0").build()))
          .extracting(DerivedLumberLine::thickness, DerivedLumberLine::width)
          .containsExactly(38, 89);
    }

    @ParameterizedTest
    @CsvSource({
      "350, 89, CONVERT",
      "351, 89, MAX_THK_NC CONVERT",
      "38, 350, CONVERT",
      "38, 351, MAX_WID_NC CONVERT",
      "351, 351, MAX_THK_NC MAX_WID_NC CONVERT"
    })
    void flagsThicknessOrWidthAbove350Millimetres(
        String thickness, String width, String expectedFlags) {
      assertThat(codes(validate(nonClsLine().thicknessAndWidth(thickness, width).build())))
          .containsExactlyElementsOf(flagList(expectedFlags));
    }
  }

  @Nested
  class NonClsUnitFinishAndGrade {

    @Test
    void aMissingOrExpiredProductBlocksOnlyNonClsLinesWithOneLookupPerReport() {
      facts.nonClsProductInEffect = false;

      LumberLineValidationResult result =
          validate(nonClsLine().build(), clsLine().build(), nonClsLine().build());

      assertThat(facts.questionsAsked).containsOnlyOnce("product NC");
      assertThat(result.findings())
          .extracting(
              MillReportFinding::submittedDetail, MillReportFinding::kind, MillReportFinding::code)
          .containsExactly(
              tuple(lumberDetail(1), Kind.BLOCKING_ERROR, "LUMBER_NON_CLS_PRODUCT_NOT_IN_EFFECT"),
              tuple(lumberDetail(3), Kind.BLOCKING_ERROR, "LUMBER_NON_CLS_PRODUCT_NOT_IN_EFFECT"));
      assertThat(result.derivedLumberLines())
          .extracting(DerivedLumberLine::lumberProductCode)
          .containsExactly(null, "R", null);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void finishTypeIsRequired(String blankFinishType) {
      LumberLineValidationResult result =
          validate(nonClsLine().finishType(blankFinishType).build());

      assertThat(codes(result)).containsExactly("LUMBER_FINISH_TYPE_REQUIRED");
      assertThat(result.derivedLumberLines().get(0).ispLumberVolConvFactorId()).isNull();
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"X", "d"})
    void finishTypeMustBeInEffect(String finishType) {
      assertThat(validate(nonClsLine().finishType(finishType).build()).findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_FINISH_TYPE_NOT_IN_EFFECT",
                  "Finish type "
                      + finishType
                      + " is not a lumber finish type in effect on 2026-10-31."));
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @ParameterizedTest
    @NullAndEmptySource
    void volumeUnitIsRequired(String blankVolumeUnit) {
      assertThat(codes(validate(nonClsLine().volumeUnit(blankVolumeUnit).build())))
          .containsExactly("LUMBER_VOLUME_UNIT_REQUIRED");
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @Test
    void volumeUnitMustBeAllowedForNonClsLumber() {
      assertThat(validate(nonClsLine().volumeUnit("BDT").build()).findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_NON_CLS_VOLUME_UNIT_NOT_ALLOWED",
                  "Volume unit BDT is not a unit allowed for non-CLS lumber on 2026-10-31."));
      assertThat(facts.conversionFactorLookups).isEmpty();
    }

    @Test
    void unitAndFinishAreKeptForReview() {
      assertThat(derivedLine(nonClsLine().volumeUnit("M3").finishType("R").build()))
          .extracting(
              DerivedLumberLine::volumeUnitOfMeasure,
              DerivedLumberLine::finishType,
              DerivedLumberLine::lumberProductCode,
              DerivedLumberLine::lumberGroup)
          .containsExactly("M3", "R", "NC", LumberGroup.NON_CLS);
    }

    @Test
    void anOptionalGradeIsStoredWithoutReviewWhenItIsInEffect() {
      LumberLineValidationResult result =
          validate(nonClsLine().grade("2B").gradeDescription("Mill grade").build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::lumberGradeCode, DerivedLumberLine::gradeDescription)
          .containsExactly("2B", "Mill grade");
    }

    @Test
    void aGradeThatIsGivenMustBeInEffect() {
      LumberLineValidationResult result = validate(nonClsLine().grade("ZZ").build());

      assertThat(codes(result)).containsExactly("LUMBER_GRADE_NOT_IN_EFFECT");
      assertThat(result.derivedLumberLines().get(0).lumberGradeCode()).isNull();
    }

    @Test
    void gradeDescriptionMustFitItsColumn() {
      assertThat(codes(validate(nonClsLine().gradeDescription("D".repeat(121)).build())))
          .containsExactly("LUMBER_GRADE_DESCRIPTION_TOO_LONG");
    }
  }

  @Nested
  class NonClsConversion {

    @Test
    void usesTheOneMatchingFactorAskedForWithWholeMillimetres() {
      DerivedLumberLine derived = derivedLine(nonClsLine().thicknessAndWidth("38.0", "89").build());

      assertThat(derived.ispLumberVolConvFactorId()).isEqualTo("3E");
      assertThat(facts.conversionFactorLookups).containsExactly("MBM/D/38/89");
    }

    /** 1.4917 x 24 = 35.8008: 13500.00 / 35.8008 = 377.0865, but 13500.00 / 35.801 = 377.0844. */
    @Test
    void averagePriceDividesByTheConvertedVolumeBeforeItIsRounded() {
      DerivedLumberLine derived =
          derivedLine(nonClsLine().volumeAndAmount("24.000", "13500.00").build());

      assertThat(derived.convertedVolume()).isEqualTo(new BigDecimal("35.801"));
      assertThat(derived.averageUnitPrice()).isEqualTo(new BigDecimal("377.09"));
    }

    @ParameterizedTest
    @CsvSource({"0.001, 0.002", "-0.001, -0.002", "0.003, 0.005", "1.000, 1.500"})
    void convertedVolumeIsRoundedHalfAwayFromZero(String volume, String expectedConvertedVolume) {
      facts.conversionFactorRows.add(
          new ConversionFactorRow("H1", "M3", "D", null, null, null, null, "1.5"));

      assertThat(
              derivedLine(nonClsLine().volumeUnit("M3").volumeAndAmount(volume, "100.00").build())
                  .convertedVolume())
          .isEqualTo(new BigDecimal(expectedConvertedVolume));
    }

    @Test
    void noMatchingFactorLeavesConvertedVolumeAndPriceForStaff() {
      LumberLineValidationResult result =
          validate(nonClsLine().thicknessAndWidth("25", "89").build());

      assertThat(codes(result)).containsExactly("CONVERT");
      assertThat(result.derivedLumberLines().get(0))
          .extracting(
              DerivedLumberLine::ispLumberVolConvFactorId,
              DerivedLumberLine::convertedVolume,
              DerivedLumberLine::averageUnitPrice)
          .containsOnlyNulls();
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    @Test
    void severalMatchingFactorsAreNotGuessedBetween() {
      facts.conversionFactorRows.add(
          new ConversionFactorRow("0S", "MBM", "D", null, null, null, null, ".6162127"));
      facts.conversionFactorRows.add(
          new ConversionFactorRow("4E", "MBM", "D", 30, 60, 70, 200, ".6321"));

      LumberLineValidationResult result = validate(nonClsLine().build());

      assertThat(result.findings())
          .extracting(MillReportFinding::kind, MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  Kind.REVIEW_FLAG,
                  "CONVERT",
                  "3 conversion factors match volume unit MBM, finish D, thickness 38 mm and width"
                      + " 89 mm. Staff will choose one and complete the converted volume and"
                      + " average price before approving the report."));
      assertThat(result.derivedLumberLines().get(0))
          .extracting(
              DerivedLumberLine::ispLumberVolConvFactorId,
              DerivedLumberLine::convertedVolume,
              DerivedLumberLine::averageUnitPrice)
          .containsOnlyNulls();
    }

    @Test
    void zeroVolumeHasAZeroConvertedVolumeAndNoPrice() {
      LumberLineValidationResult result =
          validate(nonClsLine().volumeAndAmount("0.000", "9000.00").build());

      assertThat(result.findings()).isEmpty();
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::convertedVolume, DerivedLumberLine::averageUnitPrice)
          .containsExactly(new BigDecimal("0.000"), null);
      assertThat(facts.unitPriceRangeLookups).isEmpty();
    }

    @Test
    void negativeVolumeAndAmountAreFlaggedAndConverted() {
      LumberLineValidationResult result =
          validate(nonClsLine().volumeAndAmount("-10.000", "-9000.00").build());

      assertThat(codes(result)).containsExactly("NEG_VOL", "NEG_AMT");
      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::convertedVolume, DerivedLumberLine::averageUnitPrice)
          .containsExactly(new BigDecimal("-14.917"), new BigDecimal("603.34"));
    }

    @Test
    void refusesAConvertedVolumeTooLargeToStore() {
      LumberLineValidationResult result =
          validate(nonClsLine().volumeAndAmount("9999999.999", "999999999.99").build());

      assertThat(result.findings())
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  "LUMBER_CONVERTED_VOLUME_TOO_LARGE",
                  "Converted volume 14916999.999 is too large to store: it may have at most 7"
                      + " digits before the decimal point. Check the volume."),
              tuple(
                  "NC_RNG_L",
                  "The average unit price looks low. Please verify the volume and amount."));
      assertThat(result.derivedLumberLines().get(0).convertedVolume()).isNull();
    }
  }

  @Nested
  class NonClsPriceRange {

    /** A factor of 1 for M3 finish D makes the average price the amount divided by the volume. */
    @BeforeEach
    void convertCubicMetresOneForOne() {
      facts.conversionFactorRows.add(
          new ConversionFactorRow("T1", "M3", "D", null, null, null, null, "1"));
    }

    /** SP non-CLS lumber in zone Z1 expects 400.00 to 1200.00; volume is 10.000. */
    @ParameterizedTest
    @CsvSource({
      "3999.90, 399.99, NC_RNG_L",
      "3999.96, 400.00, NC_RNG_L",
      "4000.00, 400.00, ''",
      "4000.04, 400.00, ''",
      "11999.96, 1200.00, ''",
      "12000.00, 1200.00, ''",
      "12000.04, 1200.00, NC_RNG_H",
      "12000.10, 1200.01, NC_RNG_H"
    })
    void flagsAPriceBeyondEitherLimitBeforeRounding(
        String amount, String expectedAveragePrice, String expectedFlags) {
      LumberLineValidationResult result =
          validate(nonClsLine().volumeUnit("M3").volumeAndAmount("10.000", amount).build());

      assertThat(result.derivedLumberLines().get(0).averageUnitPrice())
          .isEqualTo(new BigDecimal(expectedAveragePrice));
      assertThat(codes(result)).containsExactlyElementsOf(flagList(expectedFlags));
      assertThat(facts.unitPriceRangeLookups)
          .containsExactly(new UnitPriceRangeLookup("NCLS", ZONE, SP, null, OCTOBER_2026_LAST_DAY));
    }

    /**
     * Factor 3E converts 3.000 MBM to 4.4751, so the limits are 1790.04 and 5370.12 in sales; one
     * cent past either is a price that rounds to the limit but lies beyond it.
     */
    @ParameterizedTest
    @CsvSource({
      "1790.03, 400.00, NC_RNG_L",
      "1790.04, 400.00, ''",
      "5370.12, 1200.00, ''",
      "5370.13, 1200.00, NC_RNG_H"
    })
    void comparesExactlyWhenTheConvertedVolumeDoesNotDivideEvenly(
        String amount, String expectedAveragePrice, String expectedFlags) {
      LumberLineValidationResult result =
          validate(nonClsLine().volumeAndAmount("3.000", amount).build());

      assertThat(result.derivedLumberLines().get(0))
          .extracting(DerivedLumberLine::convertedVolume, DerivedLumberLine::averageUnitPrice)
          .containsExactly(new BigDecimal("4.475"), new BigDecimal(expectedAveragePrice));
      assertThat(codes(result)).containsExactlyElementsOf(flagList(expectedFlags));
    }

    @ParameterizedTest
    @CsvSource({"12000.04, high", "3999.96, low"})
    void nonClsFlagsDoNotRevealPriceLimits(String amount, String direction) {
      SubmittedLumberLine line =
          nonClsLine().volumeUnit("M3").volumeAndAmount("10.000", amount).build();

      assertThat(validate(line).findings())
          .extracting(MillReportFinding::message)
          .containsExactly(
              "The average unit price looks " + direction
                  + ". Please verify the volume and amount.");
    }

    @Test
    void noRangeForTheSpeciesMeansNoFlag() {
      assertThat(
              codes(
                  validate(
                      nonClsLine()
                          .species("WH")
                          .volumeUnit("M3")
                          .volumeAndAmount("10.000", "1.00")
                          .build())))
          .isEmpty();
    }
  }

  private LumberLineValidationResult validate(SubmittedLumberLine... lumberLines) {
    return validator.validateUploadedLumberLines(
        report(2026, 10, List.of(lumberLines)), ZONE, facts);
  }

  private DerivedLumberLine derivedLine(SubmittedLumberLine lumberLine) {
    return validate(lumberLine).derivedLumberLines().get(0);
  }

  private static List<String> codes(LumberLineValidationResult result) {
    return result.findings().stream().map(MillReportFinding::code).toList();
  }

  private static List<String> flagList(String spaceSeparatedFlags) {
    return spaceSeparatedFlags.isBlank() ? List.of() : List.of(spaceSeparatedFlags.split(" "));
  }

  private static SubmittedDetail lumberDetail(int positionInFile) {
    return new SubmittedDetail(DetailType.LUMBER, positionInFile);
  }

  private static LumberUnitPriceRange range(String minimum, String maximum) {
    return new LumberUnitPriceRange(new BigDecimal(minimum), new BigDecimal(maximum));
  }

  private static SubmittedMillReport report(
      int reportYear, int reportMonth, List<SubmittedLumberLine> lumberLines) {
    return new SubmittedMillReport(
        14,
        reportYear,
        reportMonth,
        null,
        lumberLines,
        List.of(),
        new SubmittedMillReportSubmitter(
            51, 9990, "X4 Synthetic Submitter", null, "2505550123", null));
  }

  /** A CLS line as derived from a file with no invoice number. */
  private static DerivedLumberLine clsDerived(
      int positionInFile,
      int xmlLineNumber,
      long ispTreeSpeciesId,
      String lumberGradeCode,
      String gradeDescription,
      String lumberProductCode,
      int thickness,
      int width,
      String volume,
      String totalSales,
      String convertedVolume,
      String averageUnitPrice) {
    return new DerivedLumberLine(
        lumberDetail(positionInFile),
        xmlLineNumber,
        LumberGroup.CLS,
        ispTreeSpeciesId,
        lumberGradeCode,
        gradeDescription,
        lumberProductCode,
        "0M",
        thickness,
        width,
        "MBM",
        null,
        new BigDecimal(volume),
        new BigDecimal(totalSales),
        new BigDecimal(convertedVolume),
        new BigDecimal(averageUnitPrice),
        null);
  }

  /** A non-CLS line as derived from a file with no grade and no invoice number. */
  private static DerivedLumberLine nonClsDerived(
      int positionInFile,
      int xmlLineNumber,
      Long ispTreeSpeciesId,
      String ispLumberVolConvFactorId,
      Integer thickness,
      Integer width,
      String volumeUnitOfMeasure,
      String finishType,
      String volume,
      String totalSales,
      String convertedVolume,
      String averageUnitPrice) {
    return new DerivedLumberLine(
        lumberDetail(positionInFile),
        xmlLineNumber,
        LumberGroup.NON_CLS,
        ispTreeSpeciesId,
        null,
        null,
        "NC",
        ispLumberVolConvFactorId,
        thickness,
        width,
        volumeUnitOfMeasure,
        finishType,
        new BigDecimal(volume),
        new BigDecimal(totalSales),
        convertedVolume == null ? null : new BigDecimal(convertedVolume),
        averageUnitPrice == null ? null : new BigDecimal(averageUnitPrice),
        null);
  }

  private static DerivedLumberLine withInvoiceNumber(DerivedLumberLine line, String invoiceNumber) {
    return new DerivedLumberLine(
        line.submittedDetail(),
        line.xmlLineNumber(),
        line.lumberGroup(),
        line.ispTreeSpeciesId(),
        line.lumberGradeCode(),
        line.gradeDescription(),
        line.lumberProductCode(),
        line.ispLumberVolConvFactorId(),
        line.thickness(),
        line.width(),
        line.volumeUnitOfMeasure(),
        line.finishType(),
        line.volume(),
        line.totalSales(),
        line.convertedVolume(),
        line.averageUnitPrice(),
        invoiceNumber);
  }

  private static LumberLineBuilder clsLine() {
    return new LumberLineBuilder();
  }

  /**
   * A valid non-CLS line: SP, finish D, 38 by 89 mm, 10.000 MBM for 9000.00. Factor 3E (1.4917)
   * converts it to 14.917, an average price of 603.34 within SP's non-CLS range.
   */
  private static LumberLineBuilder nonClsLine() {
    return new LumberLineBuilder()
        .grade(null)
        .finishType("D")
        .thicknessAndWidth("38", "89")
        .length(null)
        .thicknessAndWidthUnit("MM")
        .volumeAndAmount("10.000", "9000.00");
  }

  /**
   * Builds a submitted lumber line. It starts as a valid CLS line: SP grade 2B, size 2x4, length
   * 8, 10.000 MBM for 5000.00, an average price of 500.00 within SP 2B's range.
   */
  private static final class LumberLineBuilder {

    private int xmlLineNumber = 18;
    private String species = "SP";
    private String lumberGrade = "2B";
    private String gradeDescription;
    private String size = "2x4";
    private String finishType;
    private BigDecimal thickness;
    private BigDecimal width;
    private Integer length = 8;
    private String thicknessAndWidthUnit = "IN";
    private String volumeUnit = "MBM";
    private BigDecimal volume = new BigDecimal("10.000");
    private BigDecimal amount = new BigDecimal("5000.00");
    private String invoiceNumber;

    LumberLineBuilder xmlLineNumber(int value) {
      xmlLineNumber = value;
      return this;
    }

    LumberLineBuilder species(String value) {
      species = value;
      return this;
    }

    LumberLineBuilder grade(String value) {
      lumberGrade = value;
      return this;
    }

    LumberLineBuilder gradeDescription(String value) {
      gradeDescription = value;
      return this;
    }

    LumberLineBuilder size(String value) {
      size = value;
      return this;
    }

    LumberLineBuilder finishType(String value) {
      finishType = value;
      return this;
    }

    LumberLineBuilder thickness(String value) {
      thickness = value == null ? null : new BigDecimal(value);
      return this;
    }

    LumberLineBuilder width(String value) {
      width = value == null ? null : new BigDecimal(value);
      return this;
    }

    /** Explicit thickness and width, and no size. */
    LumberLineBuilder thicknessAndWidth(String thicknessValue, String widthValue) {
      size = null;
      return thickness(thicknessValue).width(widthValue);
    }

    LumberLineBuilder length(Integer value) {
      length = value;
      return this;
    }

    LumberLineBuilder thicknessAndWidthUnit(String value) {
      thicknessAndWidthUnit = value;
      return this;
    }

    LumberLineBuilder volumeUnit(String value) {
      volumeUnit = value;
      return this;
    }

    LumberLineBuilder volumeAndAmount(String volumeValue, String amountValue) {
      volume = new BigDecimal(volumeValue);
      amount = new BigDecimal(amountValue);
      return this;
    }

    LumberLineBuilder invoiceNumber(String value) {
      invoiceNumber = value;
      return this;
    }

    SubmittedLumberLine build() {
      return new SubmittedLumberLine(
          xmlLineNumber,
          species,
          lumberGrade,
          gradeDescription,
          size,
          finishType,
          thickness,
          width,
          length,
          thicknessAndWidthUnit,
          volumeUnit,
          volume,
          amount,
          invoiceNumber);
    }
  }

  record UnitPriceRangeLookup(
      String group,
      String sellPriceZoneCode,
      long ispTreeSpeciesId,
      String lumberGradeCode,
      LocalDate referenceDate) {}

  /** One ISP_LUMBER_VOL_CONV_FACTOR row; a null limit leaves that side open. */
  record ConversionFactorRow(
      String ispLumberVolConvFactorId,
      String volumeUnit,
      String finishType,
      Integer minimumThickness,
      Integer maximumThickness,
      Integer minimumWidth,
      Integer maximumWidth,
      String conversionFactor) {

    boolean matches(String unit, String finish, int thickness, int width) {
      return volumeUnit.equals(unit)
          && finishType.equals(finish)
          && (minimumThickness == null || minimumThickness <= thickness)
          && (maximumThickness == null || thickness <= maximumThickness)
          && (minimumWidth == null || minimumWidth <= width)
          && (maximumWidth == null || width <= maximumWidth);
    }
  }

  /** One LUMBER_GRADE_CODE row. */
  record GradeRow(String lumberGradeCode, LocalDate effectiveDate, LocalDate expiryDate) {}

  /** One ISP_LUMBER_GRADE_PRD_ROLLUP row. */
  record GradeRollupRow(
      String lumberGradeCode,
      String randomLengthsProductCode,
      String studsProductCode,
      LocalDate effectiveDate,
      LocalDate expiryDate) {}

  /**
   * Assumed reference data, answered as stored data would be, recording each question asked.
   * Species: AL (not for lumber), CE 6, FI 9, SP 17, WH 20. Grades 2B, EC, OT, ST and AD are in
   * effect from 2000. Their rollups: 2B to R only, EC and OT to S and R, ST to S only, AD none;
   * every rollup row is dated from 2104-03-21, which the contract does not read. CLS ranges in
   * zone Z1: SP 2B 300-900, SP EC 100-500, FI ST 300-900; none for CE OT. Non-CLS: units MBM and
   * M3, finishes D and R, one factor 3E (MBM, D, 30-60 by 70-200 mm, 1.4917), ranges SP and FI
   * 400-1200, none for WH.
   */
  static final class AssumedLumberReferenceFacts implements LumberReferenceFacts {

    final Map<String, LumberSpecies> speciesByCode =
        new HashMap<>(
            Map.of(
                "AL", new LumberSpecies.NotAllowedForLumber(),
                "CE", new LumberSpecies.AllowedForLumber(6),
                "FI", new LumberSpecies.AllowedForLumber(9),
                "SP", new LumberSpecies.AllowedForLumber(17),
                "WH", new LumberSpecies.AllowedForLumber(20)));
    final List<GradeRow> gradeRows =
        new ArrayList<>(
            List.of("2B", "EC", "OT", "ST", "AD").stream()
                .map(
                    code ->
                        new GradeRow(code, LocalDate.of(2000, 1, 1), LocalDate.of(9999, 12, 31)))
                .toList());
    final List<GradeRollupRow> gradeRollupRows =
        new ArrayList<>(
            List.of(
                futureDatedRollup("2B", "R", null),
                futureDatedRollup("EC", "R", "S"),
                futureDatedRollup("OT", "R", "S"),
                futureDatedRollup("ST", null, "S")));
    final Map<String, List<LumberUnitPriceRange>> clsUnitPriceRanges =
        new HashMap<>(
            Map.of(
                "Z1/17/2B", List.of(range("300.00", "900.00")),
                "Z1/17/EC", List.of(range("100.00", "500.00")),
                "Z1/9/ST", List.of(range("300.00", "900.00"))));

    boolean nonClsProductInEffect = true;
    final Set<String> nonClsVolumeUnits = new HashSet<>(Set.of("MBM", "M3"));
    final Set<String> finishTypes = new HashSet<>(Set.of("D", "R"));
    final List<ConversionFactorRow> conversionFactorRows =
        new ArrayList<>(
            List.of(new ConversionFactorRow("3E", "MBM", "D", 30, 60, 70, 200, "1.4917")));
    final Map<String, List<LumberUnitPriceRange>> nonClsUnitPriceRanges =
        new HashMap<>(
            Map.of(
                "Z1/17", List.of(range("400.00", "1200.00")),
                "Z1/9", List.of(range("400.00", "1200.00"))));

    final List<String> questionsAsked = new ArrayList<>();
    final List<String> conversionFactorLookups = new ArrayList<>();
    final List<UnitPriceRangeLookup> unitPriceRangeLookups = new ArrayList<>();
    private final List<LocalDate> referenceDates = new ArrayList<>();
    RuntimeException failure;
    String failingQuestion;

    List<LocalDate> referenceDatesAsked() {
      return referenceDates;
    }

    @Override
    public LumberSpecies findLumberSpecies(String speciesCode, LocalDate referenceDate) {
      ask("species " + speciesCode, referenceDate);
      return speciesByCode.getOrDefault(speciesCode, new LumberSpecies.NotInEffect());
    }

    /**
     * The grade's own dates decide whether it is in effect. Its rollup row applies whatever its
     * dates, and two rollup rows for one grade are a contradiction, never a choice.
     */
    @Override
    public Optional<LumberGrade> findLumberGrade(String lumberGradeCode, LocalDate referenceDate) {
      ask("grade " + lumberGradeCode, referenceDate);
      boolean gradeInEffect =
          gradeRows.stream()
              .anyMatch(
                  row ->
                      row.lumberGradeCode().equals(lumberGradeCode)
                          && !row.effectiveDate().isAfter(referenceDate)
                          && !row.expiryDate().isBefore(referenceDate));
      if (!gradeInEffect) {
        return Optional.empty();
      }
      List<GradeRollupRow> rollups =
          gradeRollupRows.stream()
              .filter(row -> row.lumberGradeCode().equals(lumberGradeCode))
              .toList();
      if (rollups.size() > 1) {
        throw new IncorrectResultSizeDataAccessException(1, rollups.size());
      }
      return Optional.of(
          rollups.isEmpty()
              ? new LumberGrade(null, null)
              : new LumberGrade(
                  rollups.get(0).randomLengthsProductCode(), rollups.get(0).studsProductCode()));
    }

    private static GradeRollupRow futureDatedRollup(
        String lumberGradeCode, String randomLengthsProductCode, String studsProductCode) {
      return new GradeRollupRow(
          lumberGradeCode,
          randomLengthsProductCode,
          studsProductCode,
          LocalDate.of(2104, 3, 21),
          LocalDate.of(9999, 12, 31));
    }

    @Override
    public boolean isNonClsLumberProductInEffect(LocalDate referenceDate) {
      ask("product NC", referenceDate);
      return nonClsProductInEffect;
    }

    @Override
    public boolean isVolumeUnitAllowedForNonClsLumber(
        String volumeUnitOfMeasure, LocalDate referenceDate) {
      ask("unit " + volumeUnitOfMeasure, referenceDate);
      return nonClsVolumeUnits.contains(volumeUnitOfMeasure);
    }

    @Override
    public boolean isLumberFinishTypeInEffect(
        String lumberFinishTypeCode, LocalDate referenceDate) {
      ask("finish " + lumberFinishTypeCode, referenceDate);
      return finishTypes.contains(lumberFinishTypeCode);
    }

    @Override
    public List<LumberConversionFactor> findNonClsConversionFactors(
        String volumeUnitOfMeasure,
        String lumberFinishTypeCode,
        int thickness,
        int width,
        LocalDate referenceDate) {
      String key = volumeUnitOfMeasure + "/" + lumberFinishTypeCode + "/" + thickness + "/" + width;
      ask("factors " + key, referenceDate);
      conversionFactorLookups.add(key);
      return conversionFactorRows.stream()
          .filter(row -> row.matches(volumeUnitOfMeasure, lumberFinishTypeCode, thickness, width))
          .map(
              row ->
                  new LumberConversionFactor(
                      row.ispLumberVolConvFactorId(), new BigDecimal(row.conversionFactor())))
          .toList();
    }

    @Override
    public List<LumberUnitPriceRange> findNonClsUnitPriceRanges(
        String sellPriceZoneCode, long ispTreeSpeciesId, LocalDate referenceDate) {
      String key = sellPriceZoneCode + "/" + ispTreeSpeciesId;
      ask("NCLS ranges " + key, referenceDate);
      unitPriceRangeLookups.add(
          new UnitPriceRangeLookup(
              "NCLS", sellPriceZoneCode, ispTreeSpeciesId, null, referenceDate));
      return nonClsUnitPriceRanges.getOrDefault(key, List.of());
    }

    @Override
    public List<LumberUnitPriceRange> findClsUnitPriceRanges(
        String sellPriceZoneCode,
        long ispTreeSpeciesId,
        String lumberGradeCode,
        LocalDate referenceDate) {
      String key = sellPriceZoneCode + "/" + ispTreeSpeciesId + "/" + lumberGradeCode;
      ask("CLS ranges " + key, referenceDate);
      unitPriceRangeLookups.add(
          new UnitPriceRangeLookup(
              "CLS", sellPriceZoneCode, ispTreeSpeciesId, lumberGradeCode, referenceDate));
      return clsUnitPriceRanges.getOrDefault(key, List.of());
    }

    private void ask(String question, LocalDate referenceDate) {
      questionsAsked.add(question);
      referenceDates.add(referenceDate);
      if (failure != null && question.startsWith(failingQuestion)) {
        throw failure;
      }
    }
  }
}
