package ca.bc.gov.nrs.isp.exception;

/**
 * Nothing matches a report's filters. {@code ApiExceptionHandler} returns the message as a 404, so
 * the page can say so instead of downloading an empty file.
 */
public class NoReportRowsException extends RuntimeException {

  public NoReportRowsException(String message) {
    super(message);
  }
}
