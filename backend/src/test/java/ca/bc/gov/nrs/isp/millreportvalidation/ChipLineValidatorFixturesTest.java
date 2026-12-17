package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.Kind;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParseResult;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParser;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/**
 * The synthetic mill report files, parsed by the real parser and run through the chip rules with
 * the reference data the files assume (mill 9990 in zone Z1, October 2026). Every value here is
 * worked out independently in the expected results that accompany the files.
 */
class ChipLineValidatorFixturesTest {

  private static final String ZONE = "Z1";

  private static final List<String> ANY_CONTENT_SCHEMA =
      List.of(
          "mill-report-xml/any-content-schema/esf-any-content.xsd",
          "mill-report-xml/any-content-schema/isp-any-content.xsd");

  private final MillReportXmlParser parser =
      new MillReportXmlParser(
          new MillReportXmlProperties(DataSize.ofMegabytes(1), true, ANY_CONTENT_SCHEMA));
  private final ChipLineValidator validator = new ChipLineValidator();
  private final SeededChipLineFacts facts = new SeededChipLineFacts();

  /**
   * Species to rollup, rollup alone, species with rollup, and three units of measure. This is the
   * known-total case for the chip summary report: 3,550.000 submitted, 1,851.460 converted,
   * 168,000.00 sold.
   */
  @Test
  void chipOnlyReport() {
    List<DerivedChipLine> derivedLines = derive("03-chip-only.xml");

    assertThat(derivedLines)
        .extracting(
            line -> line.submittedDetail().positionInFile(),
            line -> line.submittedLine().xmlLineNumber(),
            DerivedChipLine::chipRollupCode,
            DerivedChipLine::chipVolumeConversionFactorId,
            DerivedChipLine::wholeLogIndicator,
            DerivedChipLine::chipDestinationId,
            DerivedChipLine::destinationDescription,
            DerivedChipLine::invoiceNumber,
            DerivedChipLine::volume,
            DerivedChipLine::totalSales,
            DerivedChipLine::convertedVolume,
            DerivedChipLine::averageUnitPrice)
        .containsExactly(
            tuple(
                1,
                17,
                "WW",
                "0D",
                "N",
                SeededChipLineFacts.PGPP_DESTINATION_ID,
                null,
                "X1-CHP-0301",
                new BigDecimal("1000.000"),
                new BigDecimal("125000.00"),
                new BigDecimal("918.592"),
                new BigDecimal("136.08")),
            tuple(
                2,
                26,
                "CE",
                "0Z",
                "Y",
                SeededChipLineFacts.OTHER_DESTINATION_ID,
                "Synthetic local buyer",
                null,
                new BigDecimal("2500.000"),
                new BigDecimal("40000.00"),
                new BigDecimal("882.868"),
                new BigDecimal("45.31")),
            tuple(
                3,
                35,
                "DC",
                "0B",
                "N",
                SeededChipLineFacts.PGPP_DESTINATION_ID,
                "Synthetic note",
                null,
                new BigDecimal("50.000"),
                new BigDecimal("3000.00"),
                new BigDecimal("50.000"),
                new BigDecimal("60.00")));
    assertThat(findings(derivedLines))
        .extracting(
            MillReportFinding::kind,
            MillReportFinding::code,
            MillReportFinding::xmlLineNumber,
            MillReportFinding::submittedDetail)
        .containsExactly(
            tuple(Kind.REVIEW_FLAG, "CHIP_DEST", 26, new SubmittedDetail(DetailType.CHIP, 2)),
            tuple(Kind.REVIEW_FLAG, "CHP_DEST_2", 35, new SubmittedDetail(DetailType.CHIP, 3)));

    assertThat(total(derivedLines, DerivedChipLine::volume))
        .isEqualTo(new BigDecimal("3550.000"));
    assertThat(total(derivedLines, DerivedChipLine::convertedVolume))
        .isEqualTo(new BigDecimal("1851.460"));
    assertThat(total(derivedLines, DerivedChipLine::totalSales))
        .isEqualTo(new BigDecimal("168000.00"));
    assertThat(facts.lookups)
        .extracting(SeededChipLineFacts.Lookup::referenceDate)
        .containsOnly(LocalDate.of(2026, 10, 31));
  }

  /** Lumber lines come first in the file; only the chip line is derived here. */
  @Test
  void mixedReport() {
    List<DerivedChipLine> derivedLines = derive("04-mixed-with-flags.xml");

    assertThat(derivedLines)
        .extracting(
            DerivedChipLine::submittedDetail,
            line -> line.submittedLine().xmlLineNumber(),
            DerivedChipLine::chipRollupCode,
            DerivedChipLine::chipVolumeConversionFactorId,
            DerivedChipLine::volume,
            DerivedChipLine::totalSales,
            DerivedChipLine::convertedVolume,
            DerivedChipLine::averageUnitPrice,
            DerivedChipLine::findings)
        .containsExactly(
            tuple(
                new SubmittedDetail(DetailType.CHIP, 1),
                61,
                "WW",
                "0D",
                new BigDecimal("300.000"),
                new BigDecimal("30000.00"),
                new BigDecimal("275.578"),
                new BigDecimal("108.86"),
                List.of()));
  }

  /**
   * Unit XYZ is not a chip unit and destination ZZZZ is not in effect on 31 October 2026. The
   * species still rolls up, but nothing can be converted.
   */
  @Test
  void invalidChipLine() {
    List<DerivedChipLine> derivedLines = derive("05-invalid-business.xml");

    assertThat(derivedLines).hasSize(1);
    DerivedChipLine derived = derivedLines.get(0);
    assertThat(derived.findings())
        .extracting(
            MillReportFinding::kind,
            MillReportFinding::code,
            MillReportFinding::message,
            MillReportFinding::xmlLineNumber,
            MillReportFinding::submittedDetail)
        .containsExactly(
            tuple(
                Kind.BLOCKING_ERROR,
                "CHIP_UNIT_NOT_ALLOWED",
                "Unit of measure XYZ is not a chip unit of measure on 2026-10-31.",
                45,
                new SubmittedDetail(DetailType.CHIP, 1)),
            tuple(
                Kind.BLOCKING_ERROR,
                "CHIP_DESTINATION_INVALID",
                "Destination code ZZZZ is not a valid chip destination on 2026-10-31.",
                45,
                new SubmittedDetail(DetailType.CHIP, 1)));
    assertThat(derived.chipRollupCode()).isEqualTo("WW");
    assertThat(derived.chipVolumeConversionFactorId()).isNull();
    assertThat(derived.chipDestinationId()).isNull();
    assertThat(derived.volume()).isEqualTo(new BigDecimal("10.000"));
    assertThat(derived.totalSales()).isEqualTo(new BigDecimal("1000.00"));
    assertThat(derived.convertedVolume()).isNull();
    assertThat(derived.averageUnitPrice()).isNull();
  }

  /** The correction adds one chip line to a lumber-only report. */
  @Test
  void correctedReport() {
    List<DerivedChipLine> derivedLines = derive("08-corrected-01.xml");

    assertThat(derivedLines)
        .extracting(
            line -> line.submittedLine().xmlLineNumber(),
            DerivedChipLine::chipRollupCode,
            DerivedChipLine::chipVolumeConversionFactorId,
            DerivedChipLine::volume,
            DerivedChipLine::totalSales,
            DerivedChipLine::convertedVolume,
            DerivedChipLine::averageUnitPrice,
            DerivedChipLine::findings)
        .containsExactly(
            tuple(
                39,
                "WW",
                "0D",
                new BigDecimal("200.000"),
                new BigDecimal("25000.00"),
                new BigDecimal("183.718"),
                new BigDecimal("136.08"),
                List.of()));
  }

  /** A payload without the wrapper gives the same line as the first line of the chip report. */
  @Test
  void barePayload() {
    DerivedChipLine bare = derive("09-bare-payload.xml").get(0);
    DerivedChipLine wrapped = derive("03-chip-only.xml").get(0);

    assertThat(bare.submittedLine().xmlLineNumber()).isEqualTo(9);
    assertThat(bare)
        .usingRecursiveComparison()
        .ignoringFields("submittedLine.xmlLineNumber")
        .isEqualTo(wrapped);
  }

  private List<DerivedChipLine> derive(String fixture) {
    MillReportXmlParseResult result = parser.parse(fixtureBytes(fixture));
    assertThat(result.errors()).isEmpty();
    SubmittedMillReport report = result.submittedMillReport();
    return validator.deriveAndValidateUploadedChipLines(report, ZONE, facts);
  }

  private static List<MillReportFinding> findings(List<DerivedChipLine> derivedLines) {
    return derivedLines.stream().flatMap(line -> line.findings().stream()).toList();
  }

  /** The sum of a stored column over the lines, as a summary report adds them. */
  private static BigDecimal total(
      List<DerivedChipLine> derivedLines, Function<DerivedChipLine, BigDecimal> column) {
    return derivedLines.stream().map(column).reduce(BigDecimal::add).orElseThrow();
  }

  private static byte[] fixtureBytes(String fixture) {
    String resource = "mill-report-xml/submissions/" + fixture;
    try (InputStream stream =
        ChipLineValidatorFixturesTest.class.getClassLoader().getResourceAsStream(resource)) {
      assertThat(stream).as(resource).isNotNull();
      return stream.readAllBytes();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }
}
