import { describe, expect, it } from 'vitest'
import { ApiError } from '@/service/api-service'
import { failureMessageFor, GENERAL_FAILURE_MESSAGE } from '@/utils/notificationMessages'

describe('failureMessageFor', () => {
  it('shows the reason the API gives', () => {
    expect(failureMessageFor(new ApiError(400, 'Mill number 300 already exists.'))).toBe(
      'Mill number 300 already exists.',
    )
  })

  it.each([
    ['a database error', new ApiError(400, 'ORA-00001: unique constraint (THE.X) violated')],
    ['a response without a reason', new ApiError(500, 'Failed to save mill. (HTTP 500)')],
    ['no connection', new TypeError('Failed to fetch')],
    ['anything that is not an error', 'boom'],
  ])('shows a general message for %s', (_case, error) => {
    expect(failureMessageFor(error)).toBe(GENERAL_FAILURE_MESSAGE)
  })
})
