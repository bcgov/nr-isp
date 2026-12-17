package ca.bc.gov.nrs.isp.dto;

/**
 * How a mill report submission reached ISP, read from its tracking number in
 * {@code SUBMISSION_ID}. ESF and direct uploads in ISP draw from separate number ranges, so staff
 * can tell which application a submission came through and decide it there.
 */
public enum SubmissionSource {
  /** Uploaded through ESF, which numbers submissions far below the direct upload range. */
  ESF,
  /** Uploaded in ISP, numbered from {@code ISP_ELECTRONIC_SUBMISSION_SEQ}. */
  DIRECT_UPLOAD,
  /** Entered by staff, with no tracking number. */
  STAFF_ENTRY;

  /** The direct upload sequence starts here, above every number ESF has issued. */
  public static final long FIRST_DIRECT_UPLOAD_SUBMISSION_ID = 5_000_000L;

  public static SubmissionSource fromSubmissionId(Long submissionId) {
    if (submissionId == null) {
      return STAFF_ENTRY;
    }
    return submissionId >= FIRST_DIRECT_UPLOAD_SUBMISSION_ID ? DIRECT_UPLOAD : ESF;
  }
}
