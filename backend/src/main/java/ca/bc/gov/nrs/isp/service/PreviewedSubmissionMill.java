package ca.bc.gov.nrs.isp.service;

/**
 * The mill version a preview resolved, as the final save expects to find it again. It comes back
 * from the client, so it is only ever compared: it never grants access to a mill.
 */
public record PreviewedSubmissionMill(long millId, String clientNumber, int revisionCount) {}
