package ca.bc.gov.nrs.isp.millreportvalidation;

import java.util.Objects;

/**
 * One problem the business rules found in a mill report that parsed. The header, lumber and chip
 * rules all report in this form, so the submitter sees every problem in one list and staff see
 * flags the same way whichever rule raised them.
 *
 * A finding concerns either the whole report, such as its period or contact details, or one
 * detail line. Messages are written for the submitter and may quote values from their file, so
 * they belong in the response to the submitter and never in logs.
 *
 * A finding always means the report itself needs attention. A rule that cannot get the facts it
 * needs, for example because the database is unavailable, throws instead, so a system failure is
 * never shown to the submitter as a problem with their file.
 *
 * @param kind whether the problem stops the report from being accepted
 * @param code stable identifier for callers to branch on, in upper snake case. A review flag's
 *     code is the {@code MESSAGE_NAME} of its {@code ISP_MILL_REPORT_MESSAGE} row, so the flag can
 *     be stored against its detail.
 * @param message what is wrong, in words the submitter can act on
 * @param xmlLineNumber line in the uploaded file that the problem points at, or null when the
 *     report was not uploaded as a file
 * @param submittedDetail the detail line the problem belongs to, or null when it concerns the
 *     whole report
 */
public record MillReportFinding(
    Kind kind,
    String code,
    String message,
    Integer xmlLineNumber,
    SubmittedDetail submittedDetail) {

  public MillReportFinding {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(message, "message");
    if (xmlLineNumber != null && xmlLineNumber < 1) {
      throw new IllegalArgumentException("XML line numbers start at 1: " + xmlLineNumber);
    }
  }

  public enum Kind {
    /** The report cannot be accepted until the submitter corrects it. */
    BLOCKING_ERROR,
    /**
     * The report can be accepted; ministry staff review the flagged line before approving the
     * report.
     */
    REVIEW_FLAG
  }

  public enum DetailType {
    LUMBER,
    CHIP
  }

  /**
   * Identifies one detail line by its type and its position among the details of that type, in
   * file order. Line numbers alone cannot do this, because a file written on a single line puts
   * every detail on the same line.
   *
   * @param detailType whether it is a lumber or a chip detail
   * @param positionInFile 1 for the first detail of its type in the file, or among the stored lines
   *     of a report that is not checked from a file
   */
  public record SubmittedDetail(DetailType detailType, int positionInFile) {

    public SubmittedDetail {
      Objects.requireNonNull(detailType, "detailType");
      if (positionInFile < 1) {
        throw new IllegalArgumentException("Detail positions start at 1: " + positionInFile);
      }
    }
  }

  /** A blocking problem with the report as a whole, such as its period or contact details. */
  public static MillReportFinding reportError(Integer xmlLineNumber, String code, String message) {
    return new MillReportFinding(Kind.BLOCKING_ERROR, code, message, xmlLineNumber, null);
  }

  /** A blocking problem with one detail line. */
  public static MillReportFinding detailError(
      SubmittedDetail submittedDetail, Integer xmlLineNumber, String code, String message) {
    return new MillReportFinding(
        Kind.BLOCKING_ERROR,
        code,
        message,
        xmlLineNumber,
        Objects.requireNonNull(submittedDetail, "submittedDetail"));
  }

  /** A detail line that is accepted but needs staff review before the report is approved. */
  public static MillReportFinding detailFlag(
      SubmittedDetail submittedDetail, Integer xmlLineNumber, String code, String message) {
    return new MillReportFinding(
        Kind.REVIEW_FLAG,
        code,
        message,
        xmlLineNumber,
        Objects.requireNonNull(submittedDetail, "submittedDetail"));
  }

  public boolean isBlockingError() {
    return kind == Kind.BLOCKING_ERROR;
  }
}
