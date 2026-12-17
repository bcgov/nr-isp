import type { ResultPage, StatusCode } from '@/interfaces/SubmissionList'
import {
  ApiError,
  apiDownload,
  apiFetch,
  apiGetJson,
  readErrorMessage,
} from '@/service/api-service'

/** The staff Inbox lists submissions by submission status; Search lists reports by report status. */
export type SubmissionListKind = 'inbox' | 'search'

/** A list's filters as the page holds them. Empty values are not sent. */
export type SubmissionListFilters = {
  millIds: string[]
  sellPriceZoneCodes: string[]
  statusCode: string
  /** Inbox only: an exact tracking number, from ESF or a direct upload. */
  submissionId: string
  /** YYYY-MM */
  fromReportMonth: string
  /** YYYY-MM */
  toReportMonth: string
}

export type SubmissionListSort = {
  field: string
  direction: 'ASC' | 'DESC'
}

const LIST_PATH: Record<SubmissionListKind, string> = {
  inbox: '/isp-inbox',
  search: '/isp-search',
}

const STATUS_PARAMETER: Record<SubmissionListKind, string> = {
  inbox: 'submissionStatusCode',
  search: 'millReportStatusCode',
}

const STATUS_CODES_PATH: Record<SubmissionListKind, string> = {
  inbox: '/isp-submission-status-codes',
  search: '/mill-report-status-codes',
}

const toQueryParameters = (
  kind: SubmissionListKind,
  filters: SubmissionListFilters,
  sort: SubmissionListSort | null,
): URLSearchParams => {
  const parameters = new URLSearchParams()
  filters.millIds.forEach((millId) => parameters.append('millIds', millId))
  filters.sellPriceZoneCodes.forEach((zone) => parameters.append('sellPriceZoneCodes', zone))
  if (filters.statusCode) parameters.set(STATUS_PARAMETER[kind], filters.statusCode)
  if (kind === 'inbox' && filters.submissionId) {
    parameters.set('submissionId', filters.submissionId)
  }
  if (filters.fromReportMonth) parameters.set('fromReportMonth', filters.fromReportMonth)
  if (filters.toReportMonth) parameters.set('toReportMonth', filters.toReportMonth)
  if (sort) parameters.set('sort', `${sort.field},${sort.direction.toLowerCase()}`)
  return parameters
}

/**
 * One page of the Inbox or Search.
 *
 * @param page zero-based
 * @throws ApiError with the server's message when it refuses the filters
 */
export const getSubmissionListPage = async <T>(
  kind: SubmissionListKind,
  filters: SubmissionListFilters,
  sort: SubmissionListSort | null,
  page: number,
  size: number,
): Promise<ResultPage<T>> => {
  const parameters = toQueryParameters(kind, filters, sort)
  parameters.set('page', String(page))
  parameters.set('size', String(size))
  const response = await apiFetch(`${LIST_PATH[kind]}?${parameters}`)
  if (!response.ok) {
    throw new ApiError(
      response.status,
      await readErrorMessage(response, 'The list could not be loaded.'),
    )
  }
  return (await response.json()) as ResultPage<T>
}

/** Downloads every row matching the filters, in the list's current order. */
export const exportSubmissionList = (
  kind: SubmissionListKind,
  format: 'csv' | 'pdf',
  filters: SubmissionListFilters,
  sort: SubmissionListSort | null,
): Promise<void> =>
  apiDownload(
    `${LIST_PATH[kind]}/export/${format}?${toQueryParameters(kind, filters, sort)}`,
    `isp-${kind}.${format}`,
  )

export const getStatusCodes = (kind: SubmissionListKind): Promise<StatusCode[]> =>
  apiGetJson<StatusCode[]>(STATUS_CODES_PATH[kind])
