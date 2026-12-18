package ca.bc.gov.nrs.isp.exception;

/**
 * An edit or delete was refused because the record changed or was deleted after the user read it.
 * {@code ApiExceptionHandler} returns the message as a 409, so the page can show it and reload the
 * current values rather than overwrite a change the user has not seen.
 */
public class StaleRevisionException extends RuntimeException {

  public StaleRevisionException(String message) {
    super(message);
  }
}
