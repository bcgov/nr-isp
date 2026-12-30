import { ApiError } from '@/service/api-service'

export const GENERAL_FAILURE_MESSAGE =
  'Something went wrong. Please try again. If the problem persists, contact your administrator.'

/** An Oracle error number, or the status the service adds when the API gave no reason. */
const TECHNICAL_TEXT = /\bORA-\d{5}\b|\bHTTP \d{3}\b/

/**
 * Why a request failed, in words for the user. The API explains the input it refuses in plain
 * language, so that text is shown as it is. Anything else, such as a server error, a database error
 * or no connection, gets a general message.
 */
export const failureMessageFor = (error: unknown): string =>
  error instanceof ApiError &&
  (error.status === 400 || error.status === 409) &&
  !TECHNICAL_TEXT.test(error.message)
    ? error.message
    : GENERAL_FAILURE_MESSAGE
