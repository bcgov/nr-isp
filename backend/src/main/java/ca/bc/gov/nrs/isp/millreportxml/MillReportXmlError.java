package ca.bc.gov.nrs.isp.millreportxml;

/**
 * One reason an uploaded file is not a readable mill report. Messages may quote values from the
 * file, so they belong in the response to the submitter and never in logs.
 *
 * @param code the kind of problem, stable for callers to branch on
 * @param xmlLineNumber line in the uploaded file, or null when the problem has no position. A
 *     problem with an element is reported where its start or end tag finishes.
 * @param xmlColumnNumber column on that line, or null with the line. Files written on a single
 *     line can only be located by column.
 * @param message what is wrong, in words the submitter can act on
 */
public record MillReportXmlError(
    Code code, Integer xmlLineNumber, Integer xmlColumnNumber, String message) {

  public enum Code {
    /** The file is over the configured size limit; nothing was parsed. */
    FILE_TOO_LARGE,
    /**
     * Not well-formed XML: broken markup, bytes that do not match the declared encoding, or a
     * DOCTYPE, which is refused so no DTD or entity is ever processed.
     */
    NOT_WELL_FORMED,
    /** The root element is neither {@code esf:ESFSubmission} nor {@code isp:ISPSubmission}. */
    UNSUPPORTED_ROOT_ELEMENT,
    /** The root is {@code isp:ISPSubmission} and files without the ESF wrapper are not accepted. */
    BARE_PAYLOAD_NOT_ACCEPTED,
    /** The ESF wrapper holds no element in {@code esf:submissionContent}. */
    MISSING_PAYLOAD,
    /** The ESF wrapper holds something other than {@code isp:ISPSubmission}. */
    UNSUPPORTED_PAYLOAD,
    /** The ESF wrapper holds more than one element in {@code esf:submissionContent}. */
    MULTIPLE_PAYLOADS,
    /** The file breaks the schema: an element is missing, misplaced or has an invalid value. */
    SCHEMA_VIOLATION,
    /** Schema checking stopped early; the errors before this one are the first found. */
    TOO_MANY_ERRORS
  }
}
