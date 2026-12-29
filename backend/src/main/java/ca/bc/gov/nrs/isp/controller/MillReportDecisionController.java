package ca.bc.gov.nrs.isp.controller;

import static ca.bc.gov.nrs.isp.controller.OracleServices.require;

import ca.bc.gov.nrs.isp.dto.SubmissionApproval;
import ca.bc.gov.nrs.isp.dto.SubmissionRejection;
import ca.bc.gov.nrs.isp.security.IspUser;
import ca.bc.gov.nrs.isp.service.MillReportDecisionService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff decisions on a mill report submission. Each is its own operation, so a caller asks for an
 * approval or a rejection and can never set a status directly.
 */
@RestController
@RequestMapping("/mill-report-submissions/{millReportSubmissionId}")
public class MillReportDecisionController {

  private final ObjectProvider<MillReportDecisionService> millReportDecisionService;

  public MillReportDecisionController(
      ObjectProvider<MillReportDecisionService> millReportDecisionService) {
    this.millReportDecisionService = millReportDecisionService;
  }

  /** Approves the submission's report, if it is still at the revision the user read. */
  @PostMapping("/approve")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void approveSubmission(
      @PathVariable long millReportSubmissionId,
      @Valid @RequestBody SubmissionApproval approval,
      JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    require(millReportDecisionService)
        .approveSubmission(millReportSubmissionId, approval.revisionCount(), auditUserId);
  }

  /**
   * Rejects the submission and deletes its report, if it is still at the revision the user read.
   */
  @PostMapping("/reject")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void rejectSubmission(
      @PathVariable long millReportSubmissionId,
      @Valid @RequestBody SubmissionRejection rejection,
      JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    require(millReportDecisionService)
        .rejectSubmission(
            millReportSubmissionId, rejection.revisionCount(), rejection.reason(), auditUserId);
  }
}
