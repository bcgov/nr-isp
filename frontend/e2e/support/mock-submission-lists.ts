import type { Page, Route } from '@playwright/test'
import type { InboxSubmission, SearchSubmission } from '../../src/interfaces/SubmissionList'

/**
 * A stand-in for the staff list endpoints that filters by status, sorts and pages as the API does,
 * so a browser test sees the rows its own clicks ask for. Every mill, person and number is made up.
 */

type ListRow = InboxSubmission & SearchSubmission

const MILLS = [
  { millId: 50, millNumber: 1001, millName: 'Alpha Sawmill', zone: '01' },
  { millId: 100, millNumber: 1002, millName: 'Beta Mills (Interior) Ltd.', zone: '02' },
  { millId: 150, millNumber: 900, millName: 'Zeta Lumber', zone: '01' },
]

const ZONES = [
  { ispSellPriceZoneCode: '01', description: 'Northern Interior' },
  { ispSellPriceZoneCode: '02', description: 'Southern Interior' },
]

const SUBMISSION_STATUSES = [
  { code: 'COM', description: 'Complete' },
  { code: 'INB', description: 'Inbox' },
  { code: 'LOB', description: 'Lobby' },
  { code: 'REJ', description: 'Rejected' },
]

const REPORT_STATUSES = [
  { code: 'APP', description: 'Approved' },
  { code: 'DFT', description: 'Draft' },
  { code: 'PRO', description: 'Processing' },
  { code: 'UAP', description: 'Unapproved' },
]

const CONTACTS = ['Pat Example', 'Lee Example', 'Kim Example', 'Sam Example']
const FLAG_MESSAGES = [
  [
    'Total volume does not match the lines',
    'Grade 1 share above range',
    'Grade 1 share above range',
  ],
  [],
  ['Chip price out of range'],
  [],
]
const REPORT_STATUS_ORDER = ['PRO', 'APP', 'UAP', 'DFT']

/** 130 submissions waiting in the Inbox, more than one page of 100, and one detached rejection. */
export const SUBMISSIONS: ListRow[] = [
  ...Array.from({ length: 130 }, (_, index): ListRow => {
    const mill = MILLS[index % MILLS.length]
    const source = (['ESF', 'DIRECT_UPLOAD', 'STAFF_ENTRY'] as const)[index % 3]
    return {
      millReportSubmissionId: 5000 + index * 50,
      millReportId: 1000 + index * 50,
      submissionId:
        source === 'ESF' ? 777001 + index : source === 'DIRECT_UPLOAD' ? 5000000 + index : null,
      submissionSource: source,
      submissionStatusCode: 'INB',
      millReportStatusCode: REPORT_STATUS_ORDER[index % REPORT_STATUS_ORDER.length],
      reportMonth: `${2024 - Math.floor(index / 12)}-${String(12 - (index % 12)).padStart(2, '0')}`,
      millNumber: mill.millNumber,
      millName: mill.millName,
      ispSellPriceZoneCode: mill.zone,
      contactName: CONTACTS[index % CONTACTS.length],
      contactPhoneNumber: `25055501${String(index % 100).padStart(2, '0')}`,
      flagMessages: FLAG_MESSAGES[index % FLAG_MESSAGES.length],
      millReportUpdateUserid: index % 2 === 0 ? 'IDIR\\CLERKA' : 'BCEID\\MILLC',
    }
  }),
  {
    millReportSubmissionId: 99000,
    millReportId: null,
    submissionId: 779000,
    submissionSource: 'ESF',
    submissionStatusCode: 'REJ',
    reportMonth: null,
    millNumber: null,
    millName: null,
    ispSellPriceZoneCode: null,
    contactName: 'Ash Example',
    contactPhoneNumber: null,
    flagMessages: [],
  } as unknown as ListRow,
]

const byField =
  (field: string, descending: boolean) =>
  (a: ListRow, b: ListRow): number => {
    const left = a[field as keyof ListRow]
    const right = b[field as keyof ListRow]
    // Empty values come last in both directions.
    if (left === null || right === null) return Number(left === null) - Number(right === null)
    const order = String(left).localeCompare(String(right), undefined, { numeric: true })
    return descending ? -order : order
  }

export class MockSubmissionLists {
  /** The query string of each list request, in order. */
  readonly listRequests: URLSearchParams[] = []
  /** The path and query string of each export request, in order. */
  readonly exportRequests: URL[] = []
  /**
   * Set to fail list requests. The API sends a message, as plain text, only where the request is at
   * fault.
   */
  listFailure: { status: number; message?: string } | null = null
  /** Set to hold list requests until `releaseHeldRequests` is called. */
  holdListRequests = false

  private heldRequests: (() => Promise<void>)[] = []

  static async install(page: Page): Promise<MockSubmissionLists> {
    const lists = new MockSubmissionLists()
    const answers: Record<string, (route: Route, url: URL) => Promise<void>> = {
      '/api/mills': (route) =>
        route.fulfill({
          json: MILLS.map(({ millId, millNumber, millName }) => ({
            millId,
            millNumber,
            millName,
            expiryDate: '9999-12-31',
            revisionCount: 1,
          })),
        }),
      '/api/isp-sell-price-zone-codes': (route) => route.fulfill({ json: ZONES }),
      '/api/isp-submission-status-codes': (route) => route.fulfill({ json: SUBMISSION_STATUSES }),
      '/api/mill-report-status-codes': (route) => route.fulfill({ json: REPORT_STATUSES }),
      '/api/isp-inbox': (route, url) => lists.list(route, url, 'submissionStatusCode'),
      '/api/isp-search': (route, url) => lists.list(route, url, 'millReportStatusCode'),
    }
    await page.route(
      (url) => url.pathname in answers,
      (route) => {
        const url = new URL(route.request().url())
        return answers[url.pathname](route, url)
      },
    )
    await page.route(
      (url) => /^\/api\/isp-(inbox|search)\/export\/(csv|pdf)$/.test(url.pathname),
      (route) => {
        lists.exportRequests.push(new URL(route.request().url()))
        return route.fulfill({ contentType: 'application/octet-stream', body: 'mock export' })
      },
    )
    return lists
  }

  async releaseHeldRequests(): Promise<void> {
    this.holdListRequests = false
    const requests = this.heldRequests
    this.heldRequests = []
    await Promise.all(requests.map((answer) => answer()))
  }

  private async list(
    route: Route,
    url: URL,
    statusField: 'submissionStatusCode' | 'millReportStatusCode',
  ): Promise<void> {
    const query = url.searchParams
    this.listRequests.push(query)
    const answer = () => this.answer(route, query, statusField)
    if (this.holdListRequests) this.heldRequests.push(answer)
    else await answer()
  }

  private answer(
    route: Route,
    query: URLSearchParams,
    statusField: 'submissionStatusCode' | 'millReportStatusCode',
  ): Promise<void> {
    if (this.listFailure) {
      const { status, message } = this.listFailure
      return message
        ? route.fulfill({ status, contentType: 'text/plain', body: message })
        : route.fulfill({ status, json: { status, error: 'Internal Server Error' } })
    }
    const status = query.get(statusField)
    const mills = query.getAll('millIds').map(Number)
    const zones = query.getAll('sellPriceZoneCodes')
    const fromReportMonth = query.get('fromReportMonth') ?? ''
    const toReportMonth = query.get('toReportMonth')
    const trackingNumber = query.get('submissionId')
    const matching = SUBMISSIONS.filter(
      (row) =>
        (statusField === 'submissionStatusCode' || row.millReportId !== null) &&
        (!status || row[statusField] === status) &&
        (mills.length === 0 ||
          MILLS.some((m) => mills.includes(m.millId) && m.millNumber === row.millNumber)) &&
        (zones.length === 0 || zones.includes(row.ispSellPriceZoneCode ?? '')) &&
        (!fromReportMonth || (row.reportMonth ?? '') >= fromReportMonth) &&
        (!toReportMonth || (row.reportMonth !== null && row.reportMonth <= toReportMonth)) &&
        (!trackingNumber || String(row.submissionId) === trackingNumber),
    )
    const [sortField, direction] = query.get('sort')?.split(',') ?? []
    if (sortField) matching.sort(byField(sortField, direction === 'desc'))
    const page = Number(query.get('page'))
    const size = Number(query.get('size'))
    return route.fulfill({
      json: {
        content: matching.slice(page * size, (page + 1) * size),
        page,
        size,
        totalElements: matching.length,
        totalPages: Math.ceil(matching.length / size),
      },
    })
  }
}
