/** How a submission reached ISP: through ESF, with a tracking number, or entered by staff. */
export type SubmissionSource = 'ELECTRONIC' | 'MANUAL'

/** GET /api/isp-inbox. A rejected submission detached from its report has no report or mill. */
export type InboxSubmission = {
  /** The ISP submission number. */
  millReportSubmissionId: number
  /** The report (mill and month) number. */
  millReportId: number | null
  /** The ESF tracking number; null for staff entry. */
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
