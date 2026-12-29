package ca.bc.gov.nrs.isp.exception;

/**
 * A mill report cannot be approved because of what it contains. {@code ApiExceptionHandler} returns
 * the message as a 400 like any other business rule, but never logs it, because it describes the
 * mill's sales.
 */
public class MillReportProblemsException extends ValidationConstraintViolationException {

  public MillReportProblemsException(String message) {
    super(message);
  }
}
