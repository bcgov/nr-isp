package ca.bc.gov.nrs.isp.millreportxml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlError.Code;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.unit.DataSize;

/**
 * The parser's own behaviour: limits, XML safety, the ESF wrapper and the model it builds. It
 * validates against a schema that accepts any content, so these tests hold whichever ISP schema
 * bundle is installed.
 */
class MillReportXmlParserTest {

  static final List<String> ANY_CONTENT_SCHEMA =
      List.of(
          "mill-report-xml/any-content-schema/esf-any-content.xsd",
          "mill-report-xml/any-content-schema/isp-any-content.xsd");

  private static final String SYNTHETIC_COMMENT = "Scierie synthétique, résumé X1";

  @TempDir static Path temporaryDirectory;

  private final MillReportXmlParser parser = parser(DataSize.ofMegabytes(1), true);

  static MillReportXmlParser parser(DataSize maxFileSize, boolean acceptBarePayload) {
    return new MillReportXmlParser(
        new MillReportXmlProperties(maxFileSize, acceptBarePayload, ANY_CONTENT_SCHEMA));
  }

  static byte[] fixture(String fileName) {
    String resource = "mill-report-xml/submissions/" + fileName;
    try (InputStream stream =
        MillReportXmlParserTest.class.getClassLoader().getResourceAsStream(resource)) {
      assertThat(stream).as(resource).isNotNull();
      return stream.readAllBytes();
    } catch (IOException ex) {
      throw new UncheckedIOException(ex);
    }
  }

  static String fixtureText(String fileName) {
    return new String(fixture(fileName), StandardCharsets.UTF_8);
  }

  private SubmittedMillReport parsed(byte[] uploadedFileBytes) {
    MillReportXmlParseResult result = parser.parse(uploadedFileBytes);
    assertThat(result.errors()).isEmpty();
    assertThat(result.isParsed()).isTrue();
    return result.submittedMillReport();
  }

  private static MillReportXmlError onlyError(MillReportXmlParseResult result) {
    assertThat(result.isParsed()).isFalse();
    assertThat(result.submittedMillReport()).isNull();
    assertThat(result.errors()).hasSize(1);
    return result.errors().getFirst();
  }

  @Test
  void readsEveryFieldOfAWrappedReportAsSubmitted() {
    SubmittedMillReport report = parsed(fixture("01-cls-only.xml"));

    assertThat(report.millReportXmlLineNumber()).isEqualTo(14);
    assertThat(report.reportYear()).isEqualTo(2026);
    assertThat(report.reportMonth()).isEqualTo(10);
    assertThat(report.reportComment()).isEqualTo("X1 fixture 01: CLS only");
    assertThat(report.submitter())
        .isEqualTo(
            new SubmittedMillReportSubmitter(
                51,
                9990,
                "X1 Synthetic Submitter",
                "x1.submitter@example.com",
                "2505550123",
                null));
    assertThat(report.chipLines()).isEmpty();
    // Record equality compares BigDecimal with its scale, so 120.500 must stay 120.500.
    assertThat(report.lumberLines())
        .containsExactly(
            new SubmittedLumberLine(
                18,
                "SP",
                "2B",
                null,
                "2x4",
                null,
                null,
                null,
                8,
                "IN",
                "MBM",
                new BigDecimal("120.500"),
                new BigDecimal("66275.00"),
                "X1-INV-0101"),
            new SubmittedLumberLine(
                29,
                "SP",
                "EC",
                null,
                "2X4",
                null,
                null,
                null,
                8,
                "IN",
                "MBM",
                new BigDecimal("40.250"),
                new BigDecimal("12880.00"),
                null),
            new SubmittedLumberLine(
                39,
                "FI",
                "ST",
                null,
                null,
                null,
                new BigDecimal("2"),
                new BigDecimal("6"),
                9,
                "IN",
                "MBM",
                new BigDecimal("10.000"),
                new BigDecimal("3500.00"),
                null));
  }

  @Test
  void keepsLumberAndChipLinesOfAMixedReportInFileOrder() {
    SubmittedMillReport report = parsed(fixture("04-mixed-with-flags.xml"));

    assertThat(report.lumberLines())
        .extracting(SubmittedLumberLine::xmlLineNumber)
        .containsExactly(18, 29, 39, 50);
    assertThat(report.lumberLines().get(1))
        .isEqualTo(
            new SubmittedLumberLine(
                29,
                "FI",
                null,
                null,
                null,
                "D",
                new BigDecimal("38"),
                new BigDecimal("89"),
                null,
                "MM",
                "MBM",
                new BigDecimal("10.000"),
                new BigDecimal("9000.00"),
                null));
    assertThat(report.lumberLines().get(3).volume()).isEqualTo(new BigDecimal("-2.000"));
    assertThat(report.lumberLines().get(3).amount()).isEqualTo(new BigDecimal("-1100.00"));
    assertThat(report.chipLines())
        .containsExactly(
            new SubmittedChipLine(
                61,
                "SP",
                null,
                "BDT",
                "N",
                "PGPP",
                null,
                new BigDecimal("300.000"),
                new BigDecimal("30000.00"),
                null));
  }

  @Test
  void readsChipLinesAndAnAbsentComment() {
    SubmittedMillReport report = parsed(fixture("03-chip-only.xml"));

    assertThat(report.reportComment()).isNull();
    assertThat(report.lumberLines()).isEmpty();
    assertThat(report.chipLines())
        .extracting(SubmittedChipLine::xmlLineNumber)
        .containsExactly(17, 26, 35);
    assertThat(report.chipLines().get(1))
        .isEqualTo(
            new SubmittedChipLine(
                26,
                null,
                "CE",
                "M3",
                "Y",
                "OTH",
                "Synthetic local buyer",
                new BigDecimal("2500.000"),
                new BigDecimal("40000.00"),
                null));
  }

  @Test
  void readsTheContactPhoneExtension() {
    SubmittedMillReport report = parsed(fixture("13-legacy-short-extension.xml"));

    assertThat(report.submitter().contactPhoneExtension()).isEqualTo("12");
  }

  @Test
  void acceptsABarePayloadWithLinesFromTheOriginalFile() {
    SubmittedMillReport report = parsed(fixture("09-bare-payload.xml"));

    assertThat(report.millReportXmlLineNumber()).isEqualTo(6);
    assertThat(report.chipLines()).extracting(SubmittedChipLine::xmlLineNumber).containsExactly(9);
    assertThat(report.submitter().submitterXmlLineNumber()).isEqualTo(19);
  }

  @Test
  void refusesABarePayloadWhenTheWrapperIsRequired() {
    MillReportXmlError error =
        onlyError(parser(DataSize.ofMegabytes(1), false).parse(fixture("09-bare-payload.xml")));

    assertThat(error.code()).isEqualTo(Code.BARE_PAYLOAD_NOT_ACCEPTED);
    // The root start tag spans lines 3 to 5; positions name the line where a tag ends.
    assertThat(error.xmlLineNumber()).isEqualTo(5);
  }

  @Test
  void keepsTextExactlyAsWrittenAndTrimsOnlyNumbers() {
    String file =
        fixtureText("01-cls-only.xml")
            .replace("<isp:size>2x4</isp:size>", "<isp:size></isp:size>")
            .replace("<isp:volume>120.500</isp:volume>", "<isp:volume>\n  120.500 </isp:volume>")
            .replace(
                "<isp:invoiceNumber>X1-INV-0101</isp:invoiceNumber>",
                "<isp:invoiceNumber> X1 &amp; <![CDATA[<0101>]]> </isp:invoiceNumber>")
            .replace(
                "<isp:contactName>X1 Synthetic Submitter</isp:contactName>",
                "<isp:contactName>X1 <!-- comment --> Synthetic</isp:contactName>");

    SubmittedMillReport report = parsed(file.getBytes(StandardCharsets.UTF_8));

    SubmittedLumberLine firstLine = report.lumberLines().getFirst();
    assertThat(firstLine.size()).isEmpty();
    assertThat(firstLine.volume()).isEqualTo(new BigDecimal("120.500"));
    assertThat(firstLine.invoiceNumber()).isEqualTo(" X1 & <0101> ");
    assertThat(report.submitter().contactName()).isEqualTo("X1  Synthetic");
  }

  static Stream<Arguments> encodedFiles() {
    String latin1Fixture =
        new String(fixture("10-encoding-iso-8859-1.xml"), StandardCharsets.ISO_8859_1);
    String utf8Fixture =
        new String(fixture("11-encoding-utf8-bom.xml"), StandardCharsets.UTF_8).substring(1);
    return Stream.of(
        Arguments.of("ISO-8859-1 declared", fixture("10-encoding-iso-8859-1.xml")),
        Arguments.of("UTF-8 with byte order mark", fixture("11-encoding-utf8-bom.xml")),
        Arguments.of(
            "windows-1252 declared",
            latin1Fixture
                .replace("ISO-8859-1", "windows-1252")
                .getBytes(Charset.forName("windows-1252"))),
        Arguments.of(
            "UTF-16 with byte order mark",
            utf8Fixture.replace("\"UTF-8\"", "\"UTF-16\"").getBytes(StandardCharsets.UTF_16)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("encodedFiles")
  void decodesTheFileInItsOwnEncoding(String encoding, byte[] uploadedFileBytes) {
    SubmittedMillReport report = parsed(uploadedFileBytes);

    assertThat(report.reportComment()).isEqualTo(SYNTHETIC_COMMENT);
    assertThat(report.chipLines()).extracting(SubmittedChipLine::xmlLineNumber).containsExactly(18);
  }

  @Test
  void rejectsBytesThatDoNotMatchTheDeclaredEncoding() {
    String latin1Fixture =
        new String(fixture("10-encoding-iso-8859-1.xml"), StandardCharsets.ISO_8859_1);
    byte[] latin1BytesDeclaredAsUtf8 =
        latin1Fixture.replace("ISO-8859-1", "UTF-8").getBytes(StandardCharsets.ISO_8859_1);
    byte[] latin1BytesWithoutDeclaration =
        latin1Fixture
            .substring(latin1Fixture.indexOf('\n') + 1)
            .getBytes(StandardCharsets.ISO_8859_1);

    MillReportXmlError declared = onlyError(parser.parse(latin1BytesDeclaredAsUtf8));
    MillReportXmlError undeclared = onlyError(parser.parse(latin1BytesWithoutDeclaration));

    assertThat(declared.code()).isEqualTo(Code.NOT_WELL_FORMED);
    assertThat(declared.xmlLineNumber()).isEqualTo(17);
    assertThat(declared.message()).contains("encoding");
    assertThat(undeclared.code()).isEqualTo(Code.NOT_WELL_FORMED);
    assertThat(undeclared.xmlLineNumber()).isEqualTo(16);
  }

  @Test
  void rejectsAFileOverTheSizeLimitBeforeReadingIt() {
    byte[] file = fixture("01-cls-only.xml");
    MillReportXmlParser limitedParser = parser(DataSize.ofBytes(file.length - 1), true);
    byte[] notXmlAtAll = new byte[file.length];

    MillReportXmlError tooLarge = onlyError(limitedParser.parse(file));
    MillReportXmlError tooLargeAndNotXml = onlyError(limitedParser.parse(notXmlAtAll));

    assertThat(tooLarge)
        .isEqualTo(
            new MillReportXmlError(
                Code.FILE_TOO_LARGE,
                null,
                null,
                "The file is 2,705 bytes; a mill report file may be at most 2,704 bytes."));
    assertThat(tooLargeAndNotXml.code()).isEqualTo(Code.FILE_TOO_LARGE);
    assertThat(parser(DataSize.ofBytes(file.length), true).parse(file).isParsed()).isTrue();
  }

  static Stream<Arguments> filesWithADoctype() throws IOException {
    Path secretFile = Files.writeString(temporaryDirectory.resolve("secret.txt"), "X2-SECRET");
    Path externalDtd =
        Files.writeString(
            temporaryDirectory.resolve("external.dtd"),
            "<!ENTITY secret SYSTEM \"" + secretFile.toUri() + "\">");
    String report =
        fixtureText("09-bare-payload.xml")
            .replace("X1 Synthetic Submitter", "&secret;")
            .replaceFirst("<!--[^>]*-->\n", "");
    return Stream.of(
        Arguments.of(
            "external entity",
            report.replace(
                "?>\n",
                "?>\n<!DOCTYPE isp:ISPSubmission [<!ENTITY secret SYSTEM \""
                    + secretFile.toUri()
                    + "\">]>\n")),
        Arguments.of(
            "external DTD",
            report.replace(
                "?>\n",
                "?>\n<!DOCTYPE isp:ISPSubmission SYSTEM \"" + externalDtd.toUri() + "\">\n")),
        Arguments.of(
            "entity expansion",
            report.replace(
                "?>\n",
                "?>\n<!DOCTYPE isp:ISPSubmission [<!ENTITY a \"aaaaaaaaaa\">"
                    + "<!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;\">"
                    + "<!ENTITY secret \"&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;\">]>\n")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("filesWithADoctype")
  void refusesAnyDoctypeBeforeProcessingIt(String attack, String file) {
    MillReportXmlError error = onlyError(parser.parse(file.getBytes(StandardCharsets.UTF_8)));

    assertThat(error.code()).isEqualTo(Code.NOT_WELL_FORMED);
    assertThat(error.xmlLineNumber()).isEqualTo(2);
    assertThat(error.message()).contains("DOCTYPE").doesNotContain("X2-SECRET");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "%PDF-1.7 not xml",
        "<?xml version=\"1.0\"?>\n<isp:ISPSubmission xmlns:isp=\"urn:x\">\n<isp:ISPMillReport>",
        "<a>\n<b>\n</a>",
        "<a/>\n<b/>"
      })
  void rejectsFilesThatAreNotWellFormed(String file) {
    MillReportXmlError error = onlyError(parser.parse(file.getBytes(StandardCharsets.UTF_8)));

    assertThat(error.code()).isEqualTo(Code.NOT_WELL_FORMED);
    assertThat(error.xmlLineNumber()).isNotNull();
    assertThat(error.message()).isNotBlank();
  }

  @Test
  void rejectsAPayloadWithoutTheIspNamespace() {
    MillReportXmlError error =
        onlyError(parser.parse(fixture("06c-invalid-wrapper-namespace.xml")));

    assertThat(error.code()).isEqualTo(Code.UNSUPPORTED_PAYLOAD);
    assertThat(error.xmlLineNumber()).isEqualTo(13);
    assertThat(error.message())
        .isEqualTo(
            "esf:submissionContent must hold isp:ISPSubmission in namespace"
                + " http://www.for.gov.bc.ca/schema/isp; found 'ISPSubmission' with no namespace.");
  }

  @Test
  void rejectsASecondPayload() {
    MillReportXmlError error = onlyError(parser.parse(fixture("06d-invalid-two-payloads.xml")));

    assertThat(error.code()).isEqualTo(Code.MULTIPLE_PAYLOADS);
    assertThat(error.xmlLineNumber()).isEqualTo(36);
  }

  /** A 1 MiB file can hold hundreds of thousands of extra elements. */
  @Test
  void reportsOnlyTheFirstOfManyExtraPayloads() {
    String file =
        fixtureText("01-cls-only.xml")
            .replace(
                "  </esf:submissionContent>", "<extra/>".repeat(500) + "</esf:submissionContent>");

    MillReportXmlError error = onlyError(parser.parse(file.getBytes(StandardCharsets.UTF_8)));

    assertThat(error.code()).isEqualTo(Code.MULTIPLE_PAYLOADS);
  }

  /** The validator reports every invalid attribute of an element at the end of its start tag. */
  @Test
  void joinsOnlyPairsOfErrorsThatShareOnePosition() {
    String attributes =
        IntStream.range(0, 150).mapToObj(i -> " a" + i + "=\"x\"").collect(Collectors.joining());
    String file =
        fixtureText("01-cls-only.xml")
            .replace("<esf:ESFSubmission", "<esf:ESFSubmission" + attributes);

    List<MillReportXmlError> errors =
        parser.parse(file.getBytes(StandardCharsets.UTF_8)).errors();

    assertThat(errors)
        .hasSize(75)
        .allSatisfy(error -> assertThat(error.message()).hasSizeLessThan(400));
  }

  /** Checking stops before the payload, which must not read as a file without one. */
  @Test
  void reportsTheErrorLimitRatherThanAMissingPayloadItNeverReached() {
    MillReportXmlParser strictParser =
        new MillReportXmlParser(
            new MillReportXmlProperties(
                DataSize.ofMegabytes(1),
                true,
                List.of(
                    "mill-report-xml/strict-metadata-schema/esf-strict-metadata.xsd",
                    "mill-report-xml/any-content-schema/isp-any-content.xsd")));
    String file =
        fixtureText("01-cls-only.xml")
            .replace(
                "  <esf:submissionMetadata>",
                "<esf:number>x</esf:number>\n".repeat(101) + "  <esf:submissionMetadata>");

    List<MillReportXmlError> errors =
        strictParser.parse(file.getBytes(StandardCharsets.UTF_8)).errors();

    assertThat(errors).hasSize(MillReportXmlStructure.MAX_REPORTED_SCHEMA_ERRORS + 1);
    assertThat(errors.getFirst().code()).isEqualTo(Code.SCHEMA_VIOLATION);
    assertThat(errors.getLast().code()).isEqualTo(Code.TOO_MANY_ERRORS);
  }

  @Test
  void readsOnlyTheSubmissionInsideSubmissionContent() {
    String file =
        fixtureText("01-cls-only.xml")
            .replace(
                "  <esf:submissionContent>",
                "<esf:note><isp:ISPSubmission><isp:ISPMillReport/></isp:ISPSubmission></esf:note>"
                    + "<esf:submissionContent>");

    SubmittedMillReport report = parsed(file.getBytes(StandardCharsets.UTF_8));

    assertThat(report.reportYear()).isEqualTo(2026);
    assertThat(report.lumberLines()).hasSize(3);
  }

  @Test
  void rejectsAWrapperWithoutAPayload() {
    String file = fixtureText("06c-invalid-wrapper-namespace.xml");
    String emptyContent =
        file.substring(0, file.indexOf("    <ISPSubmission"))
            + file.substring(file.indexOf("  </esf:submissionContent>"));

    MillReportXmlError error =
        onlyError(parser.parse(emptyContent.getBytes(StandardCharsets.UTF_8)));

    assertThat(error.code()).isEqualTo(Code.MISSING_PAYLOAD);
    assertThat(error.xmlLineNumber()).isEqualTo(12);
  }

  @Test
  void rejectsIspElementsOtherThanTheSubmissionAsPayloadOrRoot() {
    String unwrappedReportAndSubmitter =
        fixtureText("01-cls-only.xml")
            .replace("    <isp:ISPSubmission>\n", "")
            .replace("    </isp:ISPSubmission>\n", "");
    String millReportAsRoot =
        "<isp:ISPMillReport xmlns:isp=\"http://www.for.gov.bc.ca/schema/isp\"/>";

    MillReportXmlParseResult payloadResult =
        parser.parse(unwrappedReportAndSubmitter.getBytes(StandardCharsets.UTF_8));
    MillReportXmlError rootError =
        onlyError(parser.parse(millReportAsRoot.getBytes(StandardCharsets.UTF_8)));

    assertThat(payloadResult.errors())
        .extracting(MillReportXmlError::code, MillReportXmlError::xmlLineNumber)
        .containsExactly(
            tuple(Code.UNSUPPORTED_PAYLOAD, 13), tuple(Code.MULTIPLE_PAYLOADS, 50));
    assertThat(payloadResult.errors().getFirst().message())
        .contains("found 'isp:ISPMillReport' in namespace");
    assertThat(rootError.code()).isEqualTo(Code.UNSUPPORTED_ROOT_ELEMENT);
    assertThat(rootError.message())
        .startsWith("The file must start with esf:ESFSubmission or isp:ISPSubmission;");
  }

  @Test
  void failsLoudlyWhenTheSchemaAcceptsAnElementTheReaderDoesNotKnow() {
    byte[] file =
        fixtureText("01-cls-only.xml")
            .replace(
                "<isp:length>9</isp:length>",
                "<isp:length>9</isp:length><isp:colour>red</isp:colour>")
            .getBytes(StandardCharsets.UTF_8);

    assertThatThrownBy(() -> parser.parse(file))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("[colour]");
  }

  @Test
  void failsLoudlyWhenTheSchemaAcceptsAnElementAfterTheSubmitter() {
    byte[] file =
        fixtureText("01-cls-only.xml")
            .replace("</isp:ISPSubmitter>", "</isp:ISPSubmitter><isp:ISPAgent/>")
            .getBytes(StandardCharsets.UTF_8);

    assertThatThrownBy(() -> parser.parse(file))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ISPAgent after isp:ISPSubmitter");
  }

  private static MillReportXmlParser parserWithSchemaFiles(List<String> schemaFiles) {
    return new MillReportXmlParser(
        new MillReportXmlProperties(DataSize.ofKilobytes(1), true, schemaFiles));
  }

  @Test
  void requiresSchemaFiles() {
    assertThatThrownBy(() -> parserWithSchemaFiles(List.of()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("isp.mill-report-xml.schema-files");
  }

  @Test
  void stopsWhenASchemaFileIsMissing() {
    assertThatThrownBy(() -> parserWithSchemaFiles(List.of("mill-report-xml/no-such-schema.xsd")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("mill-report-xml/no-such-schema.xsd");
  }

  @Test
  void refusesASchemaImportByAbsoluteUrl() {
    assertThatThrownBy(
            () ->
                parserWithSchemaFiles(
                    List.of("mill-report-xml/import-schema/absolute-import.xsd")))
        .hasStackTraceContaining("must be a path relative to the importing file");
  }

  @Test
  void resolvesASchemaImportRelativeToTheImportingFile() {
    MillReportXmlParser relativeImportParser =
        parserWithSchemaFiles(List.of("mill-report-xml/import-schema/relative-import.xsd"));
    String submitterWhereTheImportedTypeIsRequired =
        "<isp:ISPSubmission xmlns:isp=\"http://www.for.gov.bc.ca/schema/isp\">"
            + "<isp:ISPSubmitter/></isp:ISPSubmission>";

    MillReportXmlError error =
        onlyError(
            relativeImportParser.parse(
                submitterWhereTheImportedTypeIsRequired.getBytes(StandardCharsets.UTF_8)));

    assertThat(error.code()).isEqualTo(Code.SCHEMA_VIOLATION);
    assertThat(error.message()).contains("isp:ISPMillReport");
  }
}
