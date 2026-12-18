import type { MillReportPreview } from '@/interfaces/MillReportPreview'
import { ApiError, apiFetch, readErrorMessage } from '@/service/api-service'

/**
 * Checks one mill report file without saving it. Problems with the report itself are part of the
 * preview; this fails only when the API did not look at the file, with an ApiError whose message
 * can be shown to the submitter.
 */
export const previewMillReport = async (
  file: File,
  signal: AbortSignal,
): Promise<MillReportPreview> => {
  const body = new FormData()
  body.append('file', file)
  const response = await apiFetch('/mill-report-submissions/preview', {
    method: 'POST',
    body,
    signal,
  })
  if (!response.ok) {
    const fallback =
      response.status === 403
        ? 'Your account is not allowed to check this file.'
        : 'ISP could not check this file. Try again later.'
    throw new ApiError(response.status, await readErrorMessage(response, fallback))
  }
  return (await response.json()) as MillReportPreview
}
