package ca.bc.gov.nrs.isp.dto;

/**
 * How a mill report submission reached ISP. ESF gives every electronic submission a tracking
 * number in {@code SUBMISSION_ID}; staff entry has none.
 */
public enum SubmissionSource {
  ELECTRONIC,
  MANUAL;

  public static SubmissionSource fromEsfSubmissionId(Long submissionId) {
    return submissionId == null ? MANUAL : ELECTRONIC;
  }
}
