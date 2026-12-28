import { describe, expect, it } from 'vitest'
import { ApiError } from '@/service/api-service'
import { failureMessageFor, GENERAL_FAILURE_MESSAGE } from '@/utils/notificationMessages'

describe('failureMessageFor', () => {
  it.each([400, 409])('shows the business reason for a %i', (status) => {
    const reason = 'Mill number 300 already exists.'
    expect(failureMessageFor(new ApiError(status, reason))).toBe(reason)
  })

  it.each([
    ['a database error', new ApiError(400, 'ORA-00001: unique constraint (THE.X) violated')],
    ['a proxy failure', new ApiError(503, 'upstream connect error')],
    ['a plain-text server error', new ApiError(500, 'internal error')],
    ['a forbidden request', new ApiError(403, 'access denied')],
    ['an unexplained refusal', new ApiError(409, 'Failed to save mill. (HTTP 409)')],
    ['a response without a reason', new ApiError(500, 'Failed to save mill. (HTTP 500)')],
    ['no connection', new TypeError('Failed to fetch')],
    ['anything that is not an error', 'boom'],
  ])('shows a general message for %s', (_case, error) => {
    expect(failureMessageFor(error)).toBe(GENERAL_FAILURE_MESSAGE)
  })
})
