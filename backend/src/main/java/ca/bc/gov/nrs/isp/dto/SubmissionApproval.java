package ca.bc.gov.nrs.isp.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /mill-report-submissions/{millReportSubmissionId}/approve}: the revision
 * count of the submission the user read. It never carries a status; the server decides that.
 */
public record SubmissionApproval(@NotNull Integer revisionCount) {}
