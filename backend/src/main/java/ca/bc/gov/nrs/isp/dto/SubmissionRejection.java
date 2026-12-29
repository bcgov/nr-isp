package ca.bc.gov.nrs.isp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /mill-report-submissions/{millReportSubmissionId}/reject}: the revision count
 * of the submission the user read, and why it is rejected.
 *
 * @param reason written for the mill that submitted the report, not as an internal note
 */
public record SubmissionRejection(@NotNull Integer revisionCount, @NotBlank String reason) {}
