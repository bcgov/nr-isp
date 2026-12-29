package ca.bc.gov.nrs.isp.exception;

/**
 * A report took longer than it may. {@code ApiExceptionHandler} returns the message as a 504, for
 * the page to show as-is.
 */
public class ReportTimeLimitException extends RuntimeException {

  public ReportTimeLimitException(String message, Throwable cause) {
    super(message, cause);
  }
}
