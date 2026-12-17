/**
 * How a submission reached ISP: through ESF, uploaded directly in ISP, or entered by staff. Staff
 * decide each submission in the application it came through.
 */
export type SubmissionSource = 'ESF' | 'DIRECT_UPLOAD' | 'STAFF_ENTRY'

/** GET /api/isp-inbox. A rejected submission detached from its report has no report or mill. */
export type InboxSubmission = {
  /** The ISP submission number. */
  millReportSubmissionId: number
  /** The report (mill and month) number. */
  millReportId: number | null
  /** The tracking number from ESF or a direct upload; null for staff entry. */
  submissionId: number | null
  submissionSource: SubmissionSource
  submissionStatusCode: string
  /** YYYY-MM */
  reportMonth: string | null
  millNumber: number | null
  millName: string | null
  ispSellPriceZoneCode: string | null
  contactName: string | null
  contactPhoneNumber: string | null
  flagMessages: string[]
}

/** GET /api/isp-search */
export type SearchSubmission = {
  millReportSubmissionId: number
  millReportId: number
  submissionId: number | null
  submissionSource: SubmissionSource
  millReportStatusCode: string
  /** YYYY-MM */
  reportMonth: string
  millNumber: number
  millName: string
  ispSellPriceZoneCode: string | null
  contactName: string | null
  contactPhoneNumber: string | null
  /** Who last changed the report. */
  millReportUpdateUserid: string
}

export type ResultPage<T> = {
  content: T[]
  /** Zero-based. */
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** GET /api/isp-submission-status-codes and /api/mill-report-status-codes */
export type StatusCode = {
  code: string
  description: string
}
