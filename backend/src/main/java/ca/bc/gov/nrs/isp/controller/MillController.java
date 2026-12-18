package ca.bc.gov.nrs.isp.controller;

import static ca.bc.gov.nrs.isp.controller.OracleServices.require;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.MillUpdate;
import ca.bc.gov.nrs.isp.dto.NewMill;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.security.IspUser;
import ca.bc.gov.nrs.isp.service.MillService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mill names maintenance: list mills, add a mill number or a version of one, edit or delete a
 * version by its ID, and export mills.
 */
@RestController
@RequestMapping("/mills")
public class MillController {

  private static final MediaType TEXT_CSV = MediaType.parseMediaType("text/csv");

  private final ObjectProvider<MillService> millService;

  public MillController(ObjectProvider<MillService> millService) {
    this.millService = millService;
  }

  @GetMapping
  public List<Mill> getMills() {
    return require(millService).getMills();
  }

  /** Adds a mill number that has no versions yet. */
  @PostMapping
  public ResponseEntity<Mill> createMill(
      @Valid @RequestBody NewMill newMill, JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(require(millService).createMill(newMill, auditUserId));
  }

  /** Adds a version of an existing mill number, for example for its owner from a given date. */
  @PostMapping("/{millNumber}/versions")
  public ResponseEntity<Mill> addMillVersion(
      @PathVariable long millNumber,
      @Valid @RequestBody NewMill newMill,
      JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    if (newMill.millNumber() != millNumber) {
      throw new ValidationConstraintViolationException(
          "The mill number in the request body ("
              + newMill.millNumber()
              + ") does not match the one in the path ("
              + millNumber
              + ").");
    }
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(require(millService).addMillVersion(newMill, auditUserId));
  }

  /** Edits the mill version with this ID, if it is still at the revision the user read. */
  @PutMapping("/{millId}")
  public Mill updateMill(
      @PathVariable long millId,
      @Valid @RequestBody MillUpdate update,
      JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    return require(millService).updateMill(millId, update, auditUserId);
  }

  /** Deletes the mill version with this ID, if it is still at the revision the user read. */
  @DeleteMapping("/{millId}")
  public ResponseEntity<Void> deleteMill(
      @PathVariable long millId,
      @RequestParam int revisionCount,
      JwtAuthenticationToken authentication) {
    String auditUserId = IspUser.from(authentication).requiredAuditUserId();
    return require(millService).deleteMill(millId, revisionCount, auditUserId)
        ? ResponseEntity.noContent().build()
        : ResponseEntity.notFound().build();
  }

  @GetMapping("/export/csv")
  public ResponseEntity<byte[]> exportMillsAsCsv() {
    return attachment(require(millService).exportMillsAsCsv(), "mills.csv", TEXT_CSV);
  }

  @GetMapping("/export/pdf")
  public ResponseEntity<byte[]> exportMillsAsPdf() {
    return attachment(
        require(millService).exportMillsAsPdf(), "mills.pdf", MediaType.APPLICATION_PDF);
  }

  private static ResponseEntity<byte[]> attachment(
      byte[] body, String filename, MediaType mediaType) {
    return ResponseEntity.ok()
        .contentType(mediaType)
        .header(
            "Content-Disposition",
            ContentDisposition.attachment().filename(filename).build().toString())
        .body(body);
  }
}
