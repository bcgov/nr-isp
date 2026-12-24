package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParseResult;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParser;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedChipLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedLumberLine;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReportSubmitter;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.util.unit.DataSize;

/**
 * Header rules for uploaded reports. Every test runs on a fixed instant and a clock in UTC, so the
 * results show the B.C. calendar is used and never depend on today's date. Unless a test says
 * otherwise, processing happens at noon on 15 December 2026 in B.C., mill 9990 is in effect as
 * {@code MILL_ID} 99001 and its month is not approved.
 */
class MillReportHeaderValidatorTest {

  private static final ZoneId BRITISH_COLUMBIA = ZoneId.of("America/Vancouver");
  private static final Instant NOON_15_DECEMBER_2026_IN_BC =
      LocalDateTime.of(2026, 12, 15, 12, 0).atZone(BRITISH_COLUMBIA).toInstant();

  private static final int MILL_NUMBER = 9990;
  private static final long MILL_ID = 99001L;
  private static final int REPORT_ELEMENT_LINE = 14;
  private static final int SUBMITTER_ELEMENT_LINE = 51;

  private static final String APPROVED_MONTH_MESSAGE =
      "An approved Sales Summary for this mill and this month already exists. If you need to"
          + " re-submit for this month, please contact the ministry.";

  private static final SubmittedLumberLine LUMBER_LINE =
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
          "X3-INV-1");

  private static final SubmittedChipLine CHIP_LINE =
      new SubmittedChipLine(
          18,
          "SP",
          null,
          "BDT",
          "N",
          "PGPP",
          null,
          new BigDecimal("1000.000"),
          new BigDecimal("125000.00"),
          "X3-INV-2");

  private final MillReportHeaderValidator validator = validatorAt(NOON_15_DECEMBER_2026_IN_BC);
  private final RecordingHeaderFacts millInEffectAndMonthOpen =
      new RecordingHeaderFacts(new MillForReportMonth.InEffect(MILL_ID, false), false);

  @Test
  void acceptsACompleteHeader() {
    assertThat(validate(report(2026, 10, submitter()))).isEmpty();
    assertThat(millInEffectAndMonthOpen.millLookups)
        .containsExactly(new MillLookup(MILL_NUMBER, LocalDate.of(2026, 10, 31)));
    assertThat(millInEffectAndMonthOpen.approvalLookups)
        .containsExactly(new ApprovalLookup(MILL_ID, YearMonth.of(2026, 10)));
  }

  @Test
  void reportsEveryHeaderProblemAsABlockingReportErrorInFileOrder() {
    SubmittedMillReport report =
        new SubmittedMillReport(
            REPORT_ELEMENT_LINE,
            2010,
            10,
            null,
            List.of(),
            List.of(),
            submitter(null, null, "not-an-email", "X3 Synthetic Submitter"));

    List<MillReportFinding> findings = validate(report);

    assertThat(findings)
        .extracting(MillReportFinding::code, MillReportFinding::xmlLineNumber)
        .containsExactly(
            tuple(MillReportHeaderValidator.REPORT_YEAR_OUT_OF_RANGE, REPORT_ELEMENT_LINE),
            tuple(MillReportHeaderValidator.NO_DETAIL_LINES, REPORT_ELEMENT_LINE),
            tuple(MillReportHeaderValidator.CONTACT_PHONE_REQUIRED, SUBMITTER_ELEMENT_LINE),
            tuple(MillReportHeaderValidator.CONTACT_EMAIL_INVALID, SUBMITTER_ELEMENT_LINE));
    assertThat(findings).allMatch(MillReportFinding::isBlockingError);
    assertThat(findings).allMatch(finding -> finding.submittedDetail() == null);
  }

  @Test
  void codesAreStable() {
    assertThat(
            List.of(
                MillReportHeaderValidator.REPORT_YEAR_OUT_OF_RANGE,
                MillReportHeaderValidator.REPORT_MONTH_INVALID,
                MillReportHeaderValidator.REPORT_MONTH_ALREADY_APPROVED,
                MillReportHeaderValidator.REPORT_COMMENT_TOO_LONG,
                MillReportHeaderValidator.NO_DETAIL_LINES,
                MillReportHeaderValidator.MILL_NOT_IN_EFFECT,
                MillReportHeaderValidator.MILL_IN_EFFECT_MORE_THAN_ONCE,
                MillReportHeaderValidator.MILL_NOT_AVAILABLE,
                MillReportHeaderValidator.CONTACT_PHONE_REQUIRED,
                MillReportHeaderValidator.CONTACT_PHONE_INVALID,
                MillReportHeaderValidator.CONTACT_PHONE_TOO_LONG,
                MillReportHeaderValidator.CONTACT_EMAIL_INVALID,
                MillReportHeaderValidator.CONTACT_EMAIL_TOO_LONG,
                MillReportHeaderValidator.CONTACT_NAME_TOO_LONG))
        .containsExactly(
            "REPORT_YEAR_OUT_OF_RANGE",
            "REPORT_MONTH_INVALID",
            "REPORT_MONTH_ALREADY_APPROVED",
            "REPORT_COMMENT_TOO_LONG",
            "NO_DETAIL_LINES",
            "MILL_NOT_IN_EFFECT",
            "MILL_IN_EFFECT_MORE_THAN_ONCE",
            "MILL_NOT_AVAILABLE",
            "CONTACT_PHONE_REQUIRED",
            "CONTACT_PHONE_INVALID",
            "CONTACT_PHONE_TOO_LONG",
            "CONTACT_EMAIL_INVALID",
            "CONTACT_EMAIL_TOO_LONG",
            "CONTACT_NAME_TOO_LONG");
  }

  /** X1's synthetic files, parsed by the real parser, for the header values they cover. */
  @Nested
  class UploadedFixtures {

    private static final List<String> ANY_CONTENT_SCHEMA =
        List.of(
            "mill-report-xml/any-content-schema/esf-any-content.xsd",
            "mill-report-xml/any-content-schema/isp-any-content.xsd");

    private final MillReportXmlParser parser =
        new MillReportXmlParser(
            new MillReportXmlProperties(DataSize.ofMegabytes(1), true, ANY_CONTENT_SCHEMA));

    @ParameterizedTest
    @CsvSource({
      "01-cls-only.xml, 2505550123",
      "03-chip-only.xml, 2505550123",
      "05-invalid-business.xml, 2505550123",
      "10-encoding-iso-8859-1.xml, 2505550123",
      "11-encoding-utf8-bom.xml, 2505550123",
      "13-legacy-short-extension.xml, 250555012312"
    })
    void acceptsTheHeaderAndStoresThePhone(String fixture, String expectedStoredPhone) {
      SubmittedMillReport report = parsed(fixtureBytes(fixture));

      assertThat(validate(report)).isEmpty();
      assertThat(MillReportHeaderValidator.contactPhoneNumberAsStored(report.submitter()))
          .isEqualTo(expectedStoredPhone);
      assertThat(millInEffectAndMonthOpen.millLookups)
          .containsExactly(new MillLookup(MILL_NUMBER, LocalDate.of(2026, 10, 31)));
    }

    @Test
    void reuploadForAnApprovedMonthGetsOnlyTheApprovedMonthMessage() {
      SubmittedMillReport report = parsed(fixtureBytes("07-duplicate-of-01.xml"));
      RecordingHeaderFacts approvedMonth =
          new RecordingHeaderFacts(new MillForReportMonth.InEffect(MILL_ID, false), true);

      assertThat(validator.validateUploadedReportHeader(report, approvedMonth))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.REPORT_MONTH_ALREADY_APPROVED,
                  REPORT_ELEMENT_LINE,
                  APPROVED_MONTH_MESSAGE));
    }

    @ParameterizedTest
    @CsvSource({"0012, 0012", "' +0007 ', 0007", "-0000, 0000"})
    void storesEveryExtensionDigitFromTheFile(String submittedExtension, String expectedDigits) {
      SubmittedMillReport report = parsedWithExtension(submittedExtension);

      assertThat(validate(report)).isEmpty();
      assertThat(report.submitter().contactPhoneExtension()).isEqualTo(expectedDigits);
      assertThat(MillReportHeaderValidator.contactPhoneNumberAsStored(report.submitter()))
          .isEqualTo("2505550123" + expectedDigits);
    }

    @Test
    void refusesExcessLeadingZerosInsteadOfShorteningTheExtension() {
      assertThat(validate(parsedWithExtension("00012")))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_PHONE_TOO_LONG);
    }

    private SubmittedMillReport parsedWithExtension(String extension) {
      String xml =
          new String(fixtureBytes("13-legacy-short-extension.xml"), StandardCharsets.UTF_8)
              .replace(
                  ">12</isp:contactPhoneExtension>", ">" + extension + "</isp:contactPhoneExtension>");
      return parsed(xml.getBytes(StandardCharsets.UTF_8));
    }

    private SubmittedMillReport parsed(byte[] xml) {
      MillReportXmlParseResult result = parser.parse(xml);
      assertThat(result.errors()).isEmpty();
      return result.submittedMillReport();
    }

    private static byte[] fixtureBytes(String fixture) {
      String resource = "mill-report-xml/submissions/" + fixture;
      try (InputStream stream =
          MillReportHeaderValidatorTest.class.getClassLoader().getResourceAsStream(resource)) {
        assertThat(stream).as(resource).isNotNull();
        return stream.readAllBytes();
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
  }

  @Nested
  class ReportPeriod {

    @ParameterizedTest
    @ValueSource(ints = {2011, 2012, 2025, 2026})
    void acceptsYearsFrom2011ToTheCurrentYear(int reportYear) {
      assertThat(validate(report(reportYear, 1, submitter()))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2010, 2027, 9999})
    void refusesYearsBefore2011OrAfterTheCurrentYear(int reportYear) {
      assertThat(validate(report(reportYear, 1, submitter())))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.REPORT_YEAR_OUT_OF_RANGE,
                  "Report year " + reportYear + " must be between 2011 and 2026."));
    }

    @Test
    void theCurrentYearFollowsTheBritishColumbiaCalendar() {
      Instant lastSecondOf2026InBc =
          LocalDateTime.of(2026, 12, 31, 23, 59, 59).atZone(BRITISH_COLUMBIA).toInstant();
      Instant firstSecondOf2027InBc = lastSecondOf2026InBc.plusSeconds(1);
      assertThat(lastSecondOf2026InBc.atZone(ZoneOffset.UTC).getYear()).isEqualTo(2027);

      assertThat(
              validatorAt(lastSecondOf2026InBc)
                  .validateUploadedReportHeader(
                      report(2027, 1, submitter()), millInEffectAndMonthOpen))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.REPORT_YEAR_OUT_OF_RANGE);
      assertThat(
              validatorAt(firstSecondOf2027InBc)
                  .validateUploadedReportHeader(
                      report(2027, 1, submitter()), millInEffectAndMonthOpen))
          .isEmpty();
    }

    @Test
    void acceptsTheCurrentMonthBeforeItEnds() {
      assertThat(validate(report(2026, 12, submitter()))).isEmpty();
      assertThat(millInEffectAndMonthOpen.millLookups)
          .containsExactly(new MillLookup(MILL_NUMBER, LocalDate.of(2026, 12, 31)));
    }

    @Test
    void acceptsALaterMonthOfTheCurrentYear() {
      Instant noon15March2026InBc =
          LocalDateTime.of(2026, 3, 15, 12, 0).atZone(BRITISH_COLUMBIA).toInstant();

      assertThat(
              validatorAt(noon15March2026InBc)
                  .validateUploadedReportHeader(
                      report(2026, 11, submitter()), millInEffectAndMonthOpen))
          .isEmpty();
    }

    @Test
    void refusesAMonthOfNextYear() {
      assertThat(validate(report(2027, 1, submitter())))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.REPORT_YEAR_OUT_OF_RANGE);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 13})
    void refusesMonthsOutside1To12(int reportMonth) {
      assertThat(validate(report(2026, reportMonth, submitter())))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.REPORT_MONTH_INVALID,
                  "Report month " + reportMonth + " must be between 1 and 12."));
    }

    @Test
    void looksNothingUpForAnInvalidPeriod() {
      validate(report(2010, 13, submitter()));

      assertThat(millInEffectAndMonthOpen.millLookups).isEmpty();
      assertThat(millInEffectAndMonthOpen.approvalLookups).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
      "2016, 2, 2016-02-29",
      "2020, 2, 2020-02-29",
      "2023, 2, 2023-02-28",
      "2024, 2, 2024-02-29",
      "2025, 2, 2025-02-28",
      "2025, 4, 2025-04-30",
      "2025, 12, 2025-12-31"
    })
    void looksUpTheMillOnTheLastDayOfTheReportMonth(
        int reportYear, int reportMonth, LocalDate expectedLastDay) {
      assertThat(validate(report(reportYear, reportMonth, submitter()))).isEmpty();

      assertThat(millInEffectAndMonthOpen.millLookups)
          .containsExactly(new MillLookup(MILL_NUMBER, expectedLastDay));
    }
  }

  @Nested
  class Mill {

    @Test
    void refusesAMillWithNoVersionInEffect() {
      RecordingHeaderFacts noMill = new RecordingHeaderFacts(new MillForReportMonth.NoneInEffect());

      assertThat(validator.validateUploadedReportHeader(report(2026, 10, submitter()), noMill))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.MILL_NOT_IN_EFFECT,
                  SUBMITTER_ELEMENT_LINE,
                  "Mill number 9990 is not active for the report period 10/2026."));
      assertThat(noMill.approvalLookups).isEmpty();
    }

    @Test
    void refusesAMillNumberWithSeveralVersionsInEffect() {
      RecordingHeaderFacts severalMills =
          new RecordingHeaderFacts(new MillForReportMonth.SeveralInEffect());

      assertThat(
              validator.validateUploadedReportHeader(report(2026, 10, submitter()), severalMills))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.MILL_IN_EFFECT_MORE_THAN_ONCE,
                  "Mill number 9990 has more than one mill record active for the report period"
                      + " 10/2026. Please contact the ministry to correct the mill records."));
      assertThat(severalMills.approvalLookups).isEmpty();
    }

    @Test
    void refusesAMillTheSubmitterMayNotReportFor() {
      RecordingHeaderFacts notAvailable =
          new RecordingHeaderFacts(new MillForReportMonth.NotAvailableToSubmitter());

      assertThat(
              validator.validateUploadedReportHeader(report(2026, 10, submitter()), notAvailable))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.MILL_NOT_AVAILABLE,
                  "Mill number 9990 is not available for your account."));
      assertThat(notAvailable.approvalLookups).isEmpty();
    }

    @Test
    void anUnresolvedMillDoesNotHideOtherProblems() {
      RecordingHeaderFacts noMill = new RecordingHeaderFacts(new MillForReportMonth.NoneInEffect());

      assertThat(
              validator.validateUploadedReportHeader(
                  report(2026, 10, submitter(null, null, null, null)), noMill))
          .extracting(MillReportFinding::code)
          .containsExactly(
              MillReportHeaderValidator.MILL_NOT_IN_EFFECT,
              MillReportHeaderValidator.CONTACT_PHONE_REQUIRED);
    }
  }

  @Nested
  class ApprovedMonth {

    private final RecordingHeaderFacts approvedMonth =
        new RecordingHeaderFacts(new MillForReportMonth.InEffect(MILL_ID, false), true);

    @Test
    void refusesAnUploadForAnApprovedMonth() {
      assertThat(
              validator.validateUploadedReportHeader(report(2026, 10, submitter()), approvedMonth))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.REPORT_MONTH_ALREADY_APPROVED,
                  REPORT_ELEMENT_LINE,
                  APPROVED_MONTH_MESSAGE));
      assertThat(approvedMonth.approvalLookups)
          .containsExactly(new ApprovalLookup(MILL_ID, YearMonth.of(2026, 10)));
    }

    @Test
    void anApprovedMonthIsTheOnlyFinding() {
      SubmittedMillReport emptyReportWithoutAPhone =
          new SubmittedMillReport(
              REPORT_ELEMENT_LINE,
              2026,
              10,
              null,
              List.of(),
              List.of(),
              submitter(null, null, "not-an-email", null));

      assertThat(validator.validateUploadedReportHeader(emptyReportWithoutAPhone, approvedMonth))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.REPORT_MONTH_ALREADY_APPROVED);
    }
  }

  @Nested
  class MonthReportedUnderAnotherMillRecord {

    private final RecordingHeaderFacts reportedUnderAnotherVersion =
        new RecordingHeaderFacts(new MillForReportMonth.InEffect(MILL_ID, true), false);

    @Test
    void refusesAMonthAlreadyReportedUnderAnotherVersionOfTheMillNumber() {
      assertThat(
              validator.validateUploadedReportHeader(
                  report(2026, 10, submitter()), reportedUnderAnotherVersion))
          .extracting(
              MillReportFinding::kind,
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportFinding.Kind.BLOCKING_ERROR,
                  MillReportHeaderValidator.REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD,
                  REPORT_ELEMENT_LINE,
                  "A report for 10/2026 is already recorded under another mill record of mill"
                      + " number "
                      + MILL_NUMBER
                      + ". Please contact the ministry to correct the mill records before you"
                      + " submit for this month."));
    }

    @Test
    void isTheOnlyFindingBecauseNothingInTheFileCanBeAcceptedForThatMonth() {
      SubmittedMillReport emptyReportWithoutAPhone =
          new SubmittedMillReport(
              REPORT_ELEMENT_LINE,
              2026,
              10,
              null,
              List.of(),
              List.of(),
              submitter(null, null, "not-an-email", null));

      assertThat(
              validator.validateUploadedReportHeader(
                  emptyReportWithoutAPhone, reportedUnderAnotherVersion))
          .extracting(MillReportFinding::code)
          .containsExactly(
              MillReportHeaderValidator.REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD);
    }

    @Test
    void anApprovedMonthKeepsItsOwnMessage() {
      RecordingHeaderFacts approvedAndReportedUnderAnotherVersion =
          new RecordingHeaderFacts(new MillForReportMonth.InEffect(MILL_ID, true), true);

      assertThat(
              validator.validateUploadedReportHeader(
                  report(2026, 10, submitter()), approvedAndReportedUnderAnotherVersion))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.REPORT_MONTH_ALREADY_APPROVED);
    }
  }

  /** A lookup that cannot answer must fail the request, never reject the file. */
  @Nested
  class FailedLookup {

    private final DataAccessResourceFailureException databaseUnavailable =
        new DataAccessResourceFailureException("database unavailable");

    @Test
    void aFailedMillLookupPropagates() {
      MillReportHeaderFacts millLookupFails =
          new MillReportHeaderFacts() {
            @Override
            public MillForReportMonth findMillForReportMonth(
                int millNumber, LocalDate reportMonthLastDay) {
              throw databaseUnavailable;
            }

            @Override
            public boolean isReportMonthApproved(long millId, YearMonth reportMonth) {
              throw new AssertionError("approval must not be asked without a mill");
            }
          };

      assertThatThrownBy(
              () ->
                  validator.validateUploadedReportHeader(
                      report(2026, 10, submitter()), millLookupFails))
          .isSameAs(databaseUnavailable);
    }

    @Test
    void aFailedApprovalLookupPropagates() {
      MillReportHeaderFacts approvalLookupFails =
          new MillReportHeaderFacts() {
            @Override
            public MillForReportMonth findMillForReportMonth(
                int millNumber, LocalDate reportMonthLastDay) {
              return new MillForReportMonth.InEffect(MILL_ID, false);
            }

            @Override
            public boolean isReportMonthApproved(long millId, YearMonth reportMonth) {
              throw databaseUnavailable;
            }
          };

      assertThatThrownBy(
              () ->
                  validator.validateUploadedReportHeader(
                      report(2026, 10, submitter()), approvalLookupFails))
          .isSameAs(databaseUnavailable);
    }

    @Test
    void aMissingMillAnswerIsASystemFailure() {
      RecordingHeaderFacts noAnswer = new RecordingHeaderFacts(null);

      assertThatThrownBy(
              () -> validator.validateUploadedReportHeader(report(2026, 10, submitter()), noAnswer))
          .isInstanceOf(NullPointerException.class);
    }
  }

  @Nested
  class ContactPhone {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   "})
    void isRequired(String contactPhone) {
      assertThat(validate(report(2026, 10, submitter(contactPhone, null))))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_PHONE_REQUIRED,
                  SUBMITTER_ELEMENT_LINE,
                  "Contact phone is required."));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "2505550123",
          "(250)5550123",
          "(250) 555-0123",
          "250 555.0123",
          "250555-0123",
          "25055501231234"
        })
    void acceptsTenDigitsWithOptionalPunctuation(String contactPhone) {
      assertThat(validate(report(2026, 10, submitter(contactPhone, null)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "250555012",
          "250-555-0123",
          "+12505550123",
          "2505550123x12",
          "250555012312345",
          "(2505550123",
          "250)5550123",
          "phone"
        })
    void refusesOtherFormats(String contactPhone) {
      assertThat(validate(report(2026, 10, submitter(contactPhone, null))))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_PHONE_INVALID,
                  "Contact phone must be a 10-digit telephone number starting with the area"
                      + " code, such as 6045542233. Put an extension in contactPhoneExtension."));
    }

    /** Stored together, 12 and 34 would read as extension 1234. */
    @Test
    void refusesAnExtensionGivenTwice() {
      assertThat(validate(report(2026, 10, submitter("250555012312", "34"))))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_PHONE_INVALID);
    }

    @Test
    void anExtensionCannotCompleteAShortPhone() {
      assertThat(validate(report(2026, 10, submitter("250555012", "3"))))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_PHONE_INVALID);
    }

    @ParameterizedTest
    @CsvSource({
      "0, 25055501230",
      "7, 25055501237",
      "12, 250555012312",
      "123, 2505550123123",
      "1234, 25055501231234",
      "9999, 25055501239999"
    })
    void acceptsExtensionsOfOneToFourDigitsAndStoresThemAfterThePhone(
        String contactPhoneExtension, String expectedStoredPhone) {
      SubmittedMillReportSubmitter submitter = submitter("2505550123", contactPhoneExtension);

      assertThat(validate(report(2026, 10, submitter))).isEmpty();
      assertThat(MillReportHeaderValidator.contactPhoneNumberAsStored(submitter))
          .isEqualTo(expectedStoredPhone);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-1", "1 2", "123A", "１２"})
    void refusesExtensionsThatAreNotAsciiDigits(String extension) {
      assertThat(validate(report(2026, 10, submitter("2505550123", extension))))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_PHONE_INVALID);
    }

    @Test
    void refusesAPhoneAndExtensionThatDoNotFitTheStoredField() {
      SubmittedMillReportSubmitter submitter = submitter("(250) 555-0123", "1234");

      assertThat(validate(report(2026, 10, submitter)))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_PHONE_TOO_LONG,
                  "Contact phone and extension are too long to store together: they take 18"
                      + " characters and the limit is 14."));
    }

    @Test
    void storesThePhoneAloneWithoutAnExtension() {
      assertThat(MillReportHeaderValidator.contactPhoneNumberAsStored(submitter("2505550123", null)))
          .isEqualTo("2505550123");
      assertThat(MillReportHeaderValidator.contactPhoneNumberAsStored(submitter(null, "12")))
          .isNull();
    }
  }

  @Nested
  class ContactEmail {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void isOptional(String contactEmail) {
      assertThat(validate(report(2026, 10, submitterWithEmail(contactEmail)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "x1.submitter@example.com",
          "first_last-name@mill.example.ca",
          "name@bc-mill.ca",
          "name@mail.north-bc-mill.ca"
        })
    void acceptsWellFormedAddresses(String contactEmail) {
      assertThat(validate(report(2026, 10, submitterWithEmail(contactEmail)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "not-an-email",
          "name@",
          "name@example",
          "name @example.com",
          "name+tag@example.com",
          "name@-mill.ca",
          "name@mill-.ca"
        })
    void refusesMalformedAddresses(String contactEmail) {
      assertThat(validate(report(2026, 10, submitterWithEmail(contactEmail))))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_EMAIL_INVALID,
                  "Contact email must be a valid email address, such as name@example.com."));
    }

    @Test
    void acceptsAnAddressThatFillsTheStoredField() {
      String hundredCharacters = "a".repeat(88) + "@example.com";

      assertThat(hundredCharacters).hasSize(100);
      assertThat(validate(report(2026, 10, submitterWithEmail(hundredCharacters)))).isEmpty();
    }

    @Test
    void refusesAnAddressTheSchemaAllowsButTheStoredFieldDoesNot() {
      String hundredAndOneCharacters = "a".repeat(89) + "@example.com";

      assertThat(validate(report(2026, 10, submitterWithEmail(hundredAndOneCharacters))))
          .extracting(MillReportFinding::code, MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_EMAIL_TOO_LONG,
                  "Contact email is too long to store: it takes 101 bytes and the limit is 100."
                      + " Letters with accents and other characters outside plain English take 2"
                      + " to 4 bytes each."));
    }

    @Test
    void refusesABlankValueTooLongToStore() {
      String thirtyFourWideSpaces = "\u2003".repeat(34);

      assertThat(validate(report(2026, 10, submitterWithEmail(thirtyFourWideSpaces))))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_EMAIL_TOO_LONG);
    }

    @Test
    void reportsOneProblemPerAddress() {
      String longAndMalformed = "a".repeat(120);

      assertThat(validate(report(2026, 10, submitterWithEmail(longAndMalformed))))
          .extracting(MillReportFinding::code)
          .containsExactly(MillReportHeaderValidator.CONTACT_EMAIL_INVALID);
    }
  }

  @Nested
  class ContactName {

    @ParameterizedTest
    @NullAndEmptySource
    void isOptional(String contactName) {
      assertThat(validate(report(2026, 10, submitterWithName(contactName)))).isEmpty();
    }

    @Test
    void acceptsANameThatFillsTheStoredField() {
      assertThat(validate(report(2026, 10, submitterWithName("a".repeat(50))))).isEmpty();
      assertThat(validate(report(2026, 10, submitterWithName("é".repeat(25))))).isEmpty();
    }

    @Test
    void refusesAccentedNamesTheSchemaAllowsButTheStoredFieldDoesNot() {
      String fiftyCharactersOneAccented = "é" + "a".repeat(49);

      assertThat(validate(report(2026, 10, submitterWithName(fiftyCharactersOneAccented))))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.CONTACT_NAME_TOO_LONG,
                  SUBMITTER_ELEMENT_LINE,
                  "Contact name is too long to store: it takes 51 bytes and the limit is 50."
                      + " Letters with accents and other characters outside plain English take 2"
                      + " to 4 bytes each."));
    }
  }

  @Nested
  class ReportComment {

    @Test
    void acceptsACommentThatFillsTheStoredField() {
      assertThat(validate(reportWithComment(null))).isEmpty();
      assertThat(validate(reportWithComment("a".repeat(4000)))).isEmpty();
    }

    @Test
    void refusesAnAccentedCommentTheSchemaAllowsButTheStoredFieldDoesNot() {
      String fourThousandCharactersOneAccented = "a".repeat(3999) + "é";

      assertThat(validate(reportWithComment(fourThousandCharactersOneAccented)))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.REPORT_COMMENT_TOO_LONG,
                  REPORT_ELEMENT_LINE,
                  "Report comment is too long to store: it takes 4,001 bytes and the limit is"
                      + " 4,000. Letters with accents and other characters outside plain English"
                      + " take 2 to 4 bytes each."));
    }
  }

  @Nested
  class DetailLines {

    @Test
    void refusesAnEmptyReport() {
      assertThat(validate(reportWithLines(List.of(), List.of())))
          .extracting(
              MillReportFinding::code,
              MillReportFinding::xmlLineNumber,
              MillReportFinding::message)
          .containsExactly(
              tuple(
                  MillReportHeaderValidator.NO_DETAIL_LINES,
                  REPORT_ELEMENT_LINE,
                  "The report has no lumber or chip lines. A report needs at least one line."));
    }

    @Test
    void acceptsLumberOnlyOrChipsOnly() {
      assertThat(validate(reportWithLines(List.of(LUMBER_LINE), List.of()))).isEmpty();
      assertThat(validate(reportWithLines(List.of(), List.of(CHIP_LINE)))).isEmpty();
    }
  }

  private List<MillReportFinding> validate(SubmittedMillReport report) {
    return validator.validateUploadedReportHeader(report, millInEffectAndMonthOpen);
  }

  private static MillReportHeaderValidator validatorAt(Instant processingInstant) {
    return new MillReportHeaderValidator(Clock.fixed(processingInstant, ZoneOffset.UTC));
  }

  private static SubmittedMillReport report(
      int reportYear, int reportMonth, SubmittedMillReportSubmitter submitter) {
    return new SubmittedMillReport(
        REPORT_ELEMENT_LINE,
        reportYear,
        reportMonth,
        "X3 synthetic header test",
        List.of(LUMBER_LINE),
        List.of(),
        submitter);
  }

  private static SubmittedMillReport reportWithComment(String reportComment) {
    return new SubmittedMillReport(
        REPORT_ELEMENT_LINE, 2026, 10, reportComment, List.of(LUMBER_LINE), List.of(), submitter());
  }

  private static SubmittedMillReport reportWithLines(
      List<SubmittedLumberLine> lumberLines, List<SubmittedChipLine> chipLines) {
    return new SubmittedMillReport(
        REPORT_ELEMENT_LINE, 2026, 10, null, lumberLines, chipLines, submitter());
  }

  private static SubmittedMillReportSubmitter submitter() {
    return submitter("2505550123", null);
  }

  private static SubmittedMillReportSubmitter submitter(
      String contactPhone, String contactPhoneExtension) {
    return submitter(
        contactPhone, contactPhoneExtension, "x3.submitter@example.com", "X3 Synthetic Submitter");
  }

  private static SubmittedMillReportSubmitter submitterWithEmail(String contactEmail) {
    return submitter("2505550123", null, contactEmail, "X3 Synthetic Submitter");
  }

  private static SubmittedMillReportSubmitter submitterWithName(String contactName) {
    return submitter("2505550123", null, "x3.submitter@example.com", contactName);
  }

  private static SubmittedMillReportSubmitter submitter(
      String contactPhone, String contactPhoneExtension, String contactEmail, String contactName) {
    return new SubmittedMillReportSubmitter(
        SUBMITTER_ELEMENT_LINE,
        MILL_NUMBER,
        contactName,
        contactEmail,
        contactPhone,
        contactPhoneExtension);
  }

  record MillLookup(int millNumber, LocalDate reportMonthLastDay) {}

  record ApprovalLookup(long millId, YearMonth reportMonth) {}

  /** Gives fixed answers, as stored data would, and records each question asked. */
  static final class RecordingHeaderFacts implements MillReportHeaderFacts {

    private final MillForReportMonth millForReportMonth;
    private final boolean reportMonthApproved;
    final List<MillLookup> millLookups = new ArrayList<>();
    final List<ApprovalLookup> approvalLookups = new ArrayList<>();

    RecordingHeaderFacts(MillForReportMonth millForReportMonth) {
      this(millForReportMonth, false);
    }

    RecordingHeaderFacts(MillForReportMonth millForReportMonth, boolean reportMonthApproved) {
      this.millForReportMonth = millForReportMonth;
      this.reportMonthApproved = reportMonthApproved;
    }

    @Override
    public MillForReportMonth findMillForReportMonth(int millNumber, LocalDate reportMonthLastDay) {
      millLookups.add(new MillLookup(millNumber, reportMonthLastDay));
      return millForReportMonth;
    }

    @Override
    public boolean isReportMonthApproved(long millId, YearMonth reportMonth) {
      approvalLookups.add(new ApprovalLookup(millId, reportMonth));
      return reportMonthApproved;
    }
  }
}
