package ca.bc.gov.nrs.isp.millreportvalidation;

import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReportSubmitter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Rules for the parts of a mill report that concern the whole report: its month, the mill it is
 * for, the contact details, the comment and that it has at least one line. Lumber and chip lines
 * have rules of their own.
 *
 * Preview and submission of an upload run every rule here. {@code MillReportDecisionService} checks
 * a stored report before approval and shares only the year and month rule. Staff entry has no entry
 * point yet. The rules apply differently to each:
 *
 * Rule                              Upload   Staff save   Staff submit   Staff approval
 * Report year and month             yes      yes          yes            yes
 * Mill in effect at month end       yes      yes          yes            yes
 * Contact phone and email format    yes      no           no             no
 * Month not already approved        yes      no           no             no
 * At least one line                 yes      no           yes            no
 * Approver did not last update it   no       no           no             yes
 *
 * Findings follow the file: the report element (period, comment, lines) before the submitter
 * element (mill, contact). Messages may quote the submitter's values, so never log them.
 */
@Component
public class MillReportHeaderValidator {

  public static final String REPORT_YEAR_OUT_OF_RANGE = "REPORT_YEAR_OUT_OF_RANGE";
  public static final String REPORT_MONTH_INVALID = "REPORT_MONTH_INVALID";
  public static final String REPORT_MONTH_ALREADY_APPROVED = "REPORT_MONTH_ALREADY_APPROVED";
  public static final String REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD =
      "REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD";
  public static final String REPORT_COMMENT_TOO_LONG = "REPORT_COMMENT_TOO_LONG";
  public static final String NO_DETAIL_LINES = "NO_DETAIL_LINES";
  public static final String MILL_NOT_IN_EFFECT = "MILL_NOT_IN_EFFECT";
  public static final String MILL_IN_EFFECT_MORE_THAN_ONCE = "MILL_IN_EFFECT_MORE_THAN_ONCE";
  public static final String MILL_NOT_AVAILABLE = "MILL_NOT_AVAILABLE";
  public static final String CONTACT_PHONE_REQUIRED = "CONTACT_PHONE_REQUIRED";
  public static final String CONTACT_PHONE_INVALID = "CONTACT_PHONE_INVALID";
  public static final String CONTACT_PHONE_TOO_LONG = "CONTACT_PHONE_TOO_LONG";
  public static final String CONTACT_EMAIL_INVALID = "CONTACT_EMAIL_INVALID";
  public static final String CONTACT_EMAIL_TOO_LONG = "CONTACT_EMAIL_TOO_LONG";
  public static final String CONTACT_NAME_TOO_LONG = "CONTACT_NAME_TOO_LONG";

  /** Reports are dated by the B.C. calendar, so the year turns over at midnight Pacific time. */
  static final ZoneId BRITISH_COLUMBIA = ZoneId.of("America/Vancouver");

  static final int FIRST_REPORT_YEAR = 2011;

  /*
   * Sizes of the MILL_REPORT_SUBMISSION columns, in bytes. The schema allows longer values, so
   * they are checked here rather than left to fail on insert. Text is counted in UTF-8, which
   * takes at least as many bytes as the database character sets ISP could use, except that Oracle's
   * older UTF8 stores an emoji in 6 bytes rather than 4. An insert that does not fit fails; nothing
   * is cut short.
   */
  static final int CONTACT_NAME_MAX_BYTES = 50;
  static final int CONTACT_PHONE_NUMBER_MAX_BYTES = 14;
  static final int CONTACT_EMAIL_ADDRESS_MAX_BYTES = 100;
  static final int COMMENTS_MAX_BYTES = 4000;

  /**
   * Ten digits starting with the area code, optionally punctuated, then up to four more digits for
   * an extension written into the phone itself, which is the pattern's one group. {@code \d} matches
   * ASCII digits only, so a value that matches has as many bytes as characters.
   */
  private static final Pattern CONTACT_PHONE_PATTERN =
      Pattern.compile("^(?:\\(\\d{3}\\)|\\d{3}) ?\\d{3}[ .-]?\\d{4} ?(\\d{0,4})$");

  /** A hyphen may appear inside a part of the domain, as in {@code bc-mill.ca}, not at its ends. */
  private static final Pattern CONTACT_EMAIL_PATTERN =
      Pattern.compile(
          "^[_A-Za-z0-9-]+(\\.[_A-Za-z0-9-]+)*"
              + "@[A-Za-z0-9]+(-+[A-Za-z0-9]+)*(\\.[A-Za-z0-9]+(-+[A-Za-z0-9]+)*)*"
              + "(\\.[A-Za-z]{2,})$");

  private static final String REPORT_MONTH_ALREADY_APPROVED_MESSAGE =
      "An approved Sales Summary for this mill and this month already exists. If you need to"
          + " re-submit for this month, please contact the ministry.";

  private final Clock clock;

  public MillReportHeaderValidator() {
    this(Clock.systemUTC());
  }

  MillReportHeaderValidator(Clock clock) {
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  /**
   * Checks the header of an uploaded report.
   *
   * The mill is looked up only for a valid month, and the month's approval only once a single
   * mill is in effect. An approved month is the only finding returned when it applies: nothing in
   * the file can be accepted for that month, so other problems would only distract. The same holds
   * when another version of the mill number already has a report for the month: a second report
   * for one mill and month needs ministry staff, whatever the file holds.
   *
   * @param report the report as parsed from the file
   * @param facts answers about stored mills and reports; anything it throws propagates unchanged
   * @return the problems found, all blocking and none tied to a detail line; empty when the
   *     header is acceptable
   */
  public List<MillReportFinding> validateUploadedReportHeader(
      SubmittedMillReport report, MillReportHeaderFacts facts) {
    Objects.requireNonNull(report, "report");
    Objects.requireNonNull(facts, "facts");
    SubmittedMillReportSubmitter submitter = report.submitter();
    List<MillReportFinding> reportElementFindings = new ArrayList<>();
    List<MillReportFinding> submitterElementFindings = new ArrayList<>();

    YearMonth reportMonth = validReportMonthOrNull(report, reportElementFindings);
    checkStoredLength(
        report.reportComment(),
        COMMENTS_MAX_BYTES,
        report.millReportXmlLineNumber(),
        REPORT_COMMENT_TOO_LONG,
        "Report comment",
        reportElementFindings);
    if (report.lumberLines().isEmpty() && report.chipLines().isEmpty()) {
      reportElementFindings.add(
          MillReportFinding.reportError(
              report.millReportXmlLineNumber(),
              NO_DETAIL_LINES,
              "The report has no lumber or chip lines. A report needs at least one line."));
    }

    if (reportMonth != null) {
      MillForReportMonth millForReportMonth =
          facts.findMillForReportMonth(submitter.millNumber(), reportMonth.atEndOfMonth());
      switch (millForReportMonth) {
        case MillForReportMonth.InEffect(long millId, boolean anotherVersionHasReportForMonth) -> {
          if (facts.isReportMonthApproved(millId, reportMonth)) {
            return List.of(
                MillReportFinding.reportError(
                    report.millReportXmlLineNumber(),
                    REPORT_MONTH_ALREADY_APPROVED,
                    REPORT_MONTH_ALREADY_APPROVED_MESSAGE));
          }
          if (anotherVersionHasReportForMonth) {
            return List.of(
                MillReportFinding.reportError(
                    report.millReportXmlLineNumber(),
                    REPORT_MONTH_REPORTED_UNDER_ANOTHER_MILL_RECORD,
                    clientMessage(
                        "A report for %d/%d is already recorded under another mill record of"
                            + " mill number %d. Please contact the ministry to correct the mill"
                            + " records before you submit for this month.",
                        reportMonth.getMonthValue(),
                        reportMonth.getYear(),
                        submitter.millNumber())));
          }
        }
        case MillForReportMonth.NoneInEffect() ->
            submitterElementFindings.add(
                MillReportFinding.reportError(
                    submitter.submitterXmlLineNumber(),
                    MILL_NOT_IN_EFFECT,
                    clientMessage(
                        "Mill number %d is not active for the report period %d/%d.",
                        submitter.millNumber(),
                        reportMonth.getMonthValue(),
                        reportMonth.getYear())));
        case MillForReportMonth.SeveralInEffect() ->
            submitterElementFindings.add(
                MillReportFinding.reportError(
                    submitter.submitterXmlLineNumber(),
                    MILL_IN_EFFECT_MORE_THAN_ONCE,
                    clientMessage(
                        "Mill number %d has more than one mill record active for the report"
                            + " period %d/%d. Please contact the ministry to correct the mill"
                            + " records.",
                        submitter.millNumber(),
                        reportMonth.getMonthValue(),
                        reportMonth.getYear())));
        case MillForReportMonth.NotAvailableToSubmitter() ->
            submitterElementFindings.add(
                MillReportFinding.reportError(
                    submitter.submitterXmlLineNumber(),
                    MILL_NOT_AVAILABLE,
                    clientMessage(
                        "Mill number %d is not available for your account.",
                        submitter.millNumber())));
      }
    }

    checkContactPhone(submitter, submitterElementFindings);
    checkContactEmail(submitter, submitterElementFindings);
    checkStoredLength(
        submitter.contactName(),
        CONTACT_NAME_MAX_BYTES,
        submitter.submitterXmlLineNumber(),
        CONTACT_NAME_TOO_LONG,
        "Contact name",
        submitterElementFindings);

    List<MillReportFinding> findings = new ArrayList<>(reportElementFindings);
    findings.addAll(submitterElementFindings);
    return List.copyOf(findings);
  }

  /**
   * The contact phone number as it is stored: the phone followed directly by the extension's
   * digits. The column holds 14 characters, a 10-digit number and a 4-digit extension with no room
   * for a separator, and the rows already in it use this layout.
   *
   * @return the stored value, or the phone as submitted (possibly null) when there is no extension
   */
  public static String contactPhoneNumberAsStored(SubmittedMillReportSubmitter submitter) {
    String contactPhoneExtension = submitter.contactPhoneExtension();
    if (submitter.contactPhone() == null || contactPhoneExtension == null) {
      return submitter.contactPhone();
    }
    return submitter.contactPhone() + contactPhoneExtension;
  }

  private YearMonth validReportMonthOrNull(
      SubmittedMillReport report, List<MillReportFinding> findings) {
    List<MillReportFinding> periodFindings =
        validateReportPeriod(
            report.reportYear(), report.reportMonth(), report.millReportXmlLineNumber());
    findings.addAll(periodFindings);
    return periodFindings.isEmpty()
        ? YearMonth.of(report.reportYear(), report.reportMonth())
        : null;
  }

  /**
   * Checks the year and month a report is for.
   *
   * @param xmlLineNumber where the file gives them, or null for a report that is already stored
   * @return the problems found, all blocking; empty when they make a month ISP takes reports for
   */
  public List<MillReportFinding> validateReportPeriod(
      int reportYear, int reportMonth, Integer xmlLineNumber) {
    List<MillReportFinding> findings = new ArrayList<>();
    int currentYearInBritishColumbia =
        LocalDate.ofInstant(clock.instant(), BRITISH_COLUMBIA).getYear();
    if (reportYear < FIRST_REPORT_YEAR || reportYear > currentYearInBritishColumbia) {
      findings.add(
          MillReportFinding.reportError(
              xmlLineNumber,
              REPORT_YEAR_OUT_OF_RANGE,
              clientMessage(
                  "Report year %d must be between %d and %d.",
                  reportYear,
                  FIRST_REPORT_YEAR,
                  currentYearInBritishColumbia)));
    }
    if (reportMonth < 1 || reportMonth > 12) {
      findings.add(
          MillReportFinding.reportError(
              xmlLineNumber,
              REPORT_MONTH_INVALID,
              clientMessage("Report month %d must be between 1 and 12.", reportMonth)));
    }
    return findings;
  }

  /**
   * The phone is checked on its own, not joined to the extension, so a short phone cannot be made
   * to look valid by the extension's digits. The schema limits the extension's numeric value
   * to 9999, but leading zeros still count towards the stored length.
   */
  private static void checkContactPhone(
      SubmittedMillReportSubmitter submitter, List<MillReportFinding> findings) {
    String contactPhone = submitter.contactPhone();
    if (contactPhone == null || contactPhone.isBlank()) {
      findings.add(
          MillReportFinding.reportError(
              submitter.submitterXmlLineNumber(),
              CONTACT_PHONE_REQUIRED,
              "Contact phone is required."));
      return;
    }
    String extension = submitter.contactPhoneExtension();
    Matcher phone = CONTACT_PHONE_PATTERN.matcher(contactPhone);
    if (!phone.matches() || (!phone.group(1).isEmpty() && extension != null)) {
      findings.add(
          MillReportFinding.reportError(
              submitter.submitterXmlLineNumber(),
              CONTACT_PHONE_INVALID,
              "Contact phone must be a 10-digit telephone number starting with the area code,"
                  + " such as 6045542233. Put an extension in contactPhoneExtension."));
    } else if (extension != null && !extension.matches("[0-9]+")) {
      findings.add(
          MillReportFinding.reportError(
              submitter.submitterXmlLineNumber(),
              CONTACT_PHONE_INVALID,
              "Contact phone extension must contain one to four digits."));
    } else {
      String contactPhoneNumberAsStored = contactPhoneNumberAsStored(submitter);
      if (contactPhoneNumberAsStored.length() > CONTACT_PHONE_NUMBER_MAX_BYTES) {
        findings.add(
            MillReportFinding.reportError(
                submitter.submitterXmlLineNumber(),
                CONTACT_PHONE_TOO_LONG,
                clientMessage(
                    "Contact phone and extension are too long to store together: they take %d"
                        + " characters and the limit is %d.",
                    contactPhoneNumberAsStored.length(),
                    CONTACT_PHONE_NUMBER_MAX_BYTES)));
      }
    }
  }

  /** Email is optional, so a blank one is accepted, provided it fits where it is stored. */
  private static void checkContactEmail(
      SubmittedMillReportSubmitter submitter, List<MillReportFinding> findings) {
    String contactEmail = submitter.contactEmail();
    if (contactEmail == null) {
      return;
    }
    if (!contactEmail.isBlank() && !CONTACT_EMAIL_PATTERN.matcher(contactEmail).matches()) {
      findings.add(
          MillReportFinding.reportError(
              submitter.submitterXmlLineNumber(),
              CONTACT_EMAIL_INVALID,
              "Contact email must be a valid email address, such as name@example.com."));
      return;
    }
    checkStoredLength(
        contactEmail,
        CONTACT_EMAIL_ADDRESS_MAX_BYTES,
        submitter.submitterXmlLineNumber(),
        CONTACT_EMAIL_TOO_LONG,
        "Contact email",
        findings);
  }

  private static void checkStoredLength(
      String submittedText,
      int columnMaxBytes,
      int xmlLineNumber,
      String code,
      String fieldDescription,
      List<MillReportFinding> findings) {
    if (submittedText == null) {
      return;
    }
    int utf8ByteCount = submittedText.getBytes(StandardCharsets.UTF_8).length;
    if (utf8ByteCount > columnMaxBytes) {
      findings.add(
          MillReportFinding.reportError(
              xmlLineNumber,
              code,
              clientMessage(
                  "%s is too long to store: it takes %,d bytes and the limit is %,d. Letters with"
                      + " accents and other characters outside plain English take 2 to 4 bytes"
                      + " each.",
                  fieldDescription,
                  utf8ByteCount,
                  columnMaxBytes)));
    }
  }

  /** Formats numbers the same way whatever the server's locale. */
  private static String clientMessage(String template, Object... values) {
    return String.format(Locale.ROOT, template, values);
  }
}
