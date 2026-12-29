import type { MillReportPreview } from '@/interfaces/MillReportPreview'
import { ApiError, apiFetch, readErrorMessage } from '@/service/api-service'

// The refusals the API explains in words meant for the submitter. Text in any other failed answer
// comes from something else on the way, such as a proxy, and is never shown.
const STATUSES_EXPLAINED_BY_API = [400, 413]

// For a refusal without such an explanation. The proxy in front of the API also answers 413, without
// any text, to a request over its own limit.
const REFUSAL_MESSAGES: Partial<Record<number, string>> = {
  403: 'Your account is not allowed to check this file.',
  413: 'This file is too large for ISP to check.',
  503: 'ISP cannot check mill report files right now. Add the file again later.',
}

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
      REFUSAL_MESSAGES[response.status] ??
      'ISP could not check this file. Add the file again later.'
    throw new ApiError(
      response.status,
      STATUSES_EXPLAINED_BY_API.includes(response.status)
        ? await readErrorMessage(response, fallback)
        : `${fallback} (HTTP ${response.status})`,
    )
  }
  return (await response.json()) as MillReportPreview
}
