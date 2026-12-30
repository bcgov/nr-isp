package ca.bc.gov.nrs.isp.controller;

import ca.bc.gov.nrs.isp.exception.MillReportProblemsException;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * Turns rejected input into a 400, an edit of a record that changed since it was read into a 409,
 * and an upload over the file limit into a 413, each with a plain-text message the page can show
 * as-is. Other failures keep Spring Boot's JSON error body, which never includes the exception
 * message.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  private final MillReportXmlProperties millReportXmlProperties;

  public ApiExceptionHandler(MillReportXmlProperties millReportXmlProperties) {
    this.millReportXmlProperties = millReportXmlProperties;
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<String> invalidArgument(MethodArgumentNotValidException exception) {
    String message =
        exception.getBindingResult().getFieldErrors().stream()
            .map(error -> error.getField() + ": " + error.getDefaultMessage())
            .sorted()
            .collect(Collectors.joining("; "));
    log.warn("Validation failed: {}", message);
    return badRequest(message);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<String> unreadableBody(HttpMessageNotReadableException exception) {
    log.warn("Unreadable request body: {}", exception.getMessage());
    return badRequest("Invalid request body: the submitted data could not be parsed.");
  }

  @ExceptionHandler(ValidationConstraintViolationException.class)
  public ResponseEntity<String> businessRule(ValidationConstraintViolationException exception) {
    log.warn("Validation constraint violation: {}", exception.getMessage());
    return badRequest(exception.getMessage());
  }

  /** The message describes the mill's sales, so it goes to the user and not to the log. */
  @ExceptionHandler(MillReportProblemsException.class)
  public ResponseEntity<String> millReportProblems(MillReportProblemsException exception) {
    log.warn("Approval refused: the mill report has errors or open flags");
    return badRequest(exception.getMessage());
  }

  @ExceptionHandler(StaleRevisionException.class)
  public ResponseEntity<String> staleRevision(StaleRevisionException exception) {
    log.warn("Stale edit refused: {}", exception.getMessage());
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .contentType(MediaType.TEXT_PLAIN)
        .body(exception.getMessage());
  }

  /**
   * A database constraint refused the change, for example deleting a mill that has reports. The
   * Oracle message names the constraint that refused it.
   */
  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<String> dataIntegrity(DataIntegrityViolationException exception) {
    String message = NestedExceptionUtils.getMostSpecificCause(exception).getMessage();
    log.warn("Data integrity violation: {}", message);
    return badRequest(message == null ? "Data integrity violation." : message.strip());
  }

  /**
   * The server stopped reading an upload at the mill report file limit, so the file's size is not
   * known; the message names the limit the parser states for a file it is given.
   */
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<String> uploadTooLarge(MaxUploadSizeExceededException exception) {
    log.warn("Upload refused: over the mill report file limit");
    return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
        .contentType(MediaType.TEXT_PLAIN)
        .body(
            String.format(
                Locale.ROOT,
                "The file is too large; a mill report file may be at most %,d bytes.",
                millReportXmlProperties.maxFileSize().toBytes()));
  }

  /**
   * A multipart body the server could not take apart, such as one cut off in transit. Uploads are
   * held in memory, so the server's storage is never the reason. The logged cause describes the
   * transfer and never quotes the file.
   */
  @ExceptionHandler(MultipartException.class)
  public ResponseEntity<String> unreadableUpload(MultipartException exception) {
    log.warn(
        "Unreadable upload: {}", NestedExceptionUtils.getMostSpecificCause(exception).getMessage());
    return badRequest("The upload could not be read. Choose the file and try again.");
  }

  private static ResponseEntity<String> badRequest(String message) {
    return ResponseEntity.badRequest().contentType(MediaType.TEXT_PLAIN).body(message);
  }
}
