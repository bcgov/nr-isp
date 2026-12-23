import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/service/api-service'
import { getOidcUser } from '@/service/oidc-service'
import {
  exportSubmissionList,
  getStatusCodes,
  getSubmissionListPage,
  type SubmissionListFilters,
} from '@/service/submission-list-service'

vi.mock('@/service/oidc-service', () => ({
  getOidcUser: vi.fn(),
  isSessionEnded: vi.fn(),
}))

const fetchMock = vi.fn<typeof fetch>()

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })

const filters: SubmissionListFilters = {
  millIds: ['50', '150'],
  sellPriceZoneCodes: [],
  statusCode: 'REJ',
  submissionId: '777004',
  fromReportMonth: '2024-01',
  toReportMonth: '',
}

const requestedUrl = (call = 0): URL =>
  new URL(String(fetchMock.mock.calls[call][0]), 'http://localhost')

describe('submission-list-service', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock)
    vi.mocked(getOidcUser).mockResolvedValue({ access_token: 'token-1' } as never)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    vi.resetAllMocks()
  })

  it('sends only the filters that are set, under the inbox status name', async () => {
    const page = { content: [], page: 2, size: 25, totalElements: 0, totalPages: 0 }
    fetchMock.mockResolvedValueOnce(json(page))

    await expect(
      getSubmissionListPage('inbox', filters, { field: 'millNumber', direction: 'DESC' }, 2, 25),
    ).resolves.toEqual(page)

    const url = requestedUrl()
    expect(url.pathname).toBe('/api/isp-inbox')
    expect(url.searchParams.getAll('millIds')).toEqual(['50', '150'])
    expect(url.searchParams.has('sellPriceZoneCodes')).toBe(false)
    expect(url.searchParams.get('submissionStatusCode')).toBe('REJ')
    expect(url.searchParams.get('submissionId')).toBe('777004')
    expect(url.searchParams.get('fromReportMonth')).toBe('2024-01')
    expect(url.searchParams.has('toReportMonth')).toBe(false)
    expect(url.searchParams.get('sort')).toBe('millNumber,desc')
    expect(url.searchParams.get('page')).toBe('2')
    expect(url.searchParams.get('size')).toBe('25')
  })

  it('sends the search the report status and never a tracking number', async () => {
    fetchMock.mockResolvedValueOnce(json({ content: [] }))

    await getSubmissionListPage('search', filters, null, 0, 100)

    const url = requestedUrl()
    expect(url.pathname).toBe('/api/isp-search')
    expect(url.searchParams.get('millReportStatusCode')).toBe('REJ')
    expect(url.searchParams.has('submissionStatusCode')).toBe(false)
    expect(url.searchParams.has('submissionId')).toBe(false)
    expect(url.searchParams.has('sort')).toBe(false)
  })

  it('passes on the message the API refuses filters with', async () => {
    fetchMock.mockResolvedValueOnce(
      new Response('Filter by mill or by zone, not both.', {
        status: 400,
        headers: { 'Content-Type': 'text/plain;charset=UTF-8' },
      }),
    )

    const failure = getSubmissionListPage('search', filters, null, 0, 100)

    await expect(failure).rejects.toBeInstanceOf(ApiError)
    await expect(failure).rejects.toThrow('Filter by mill or by zone, not both.')
  })

  it('exports with the same filters and sort, and reads each list’s status codes', async () => {
    vi.stubGlobal(
      'URL',
      Object.assign(URL, { createObjectURL: vi.fn(() => 'blob:list'), revokeObjectURL: vi.fn() }),
    )
    vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})
    fetchMock.mockResolvedValueOnce(new Response('csv'))
    fetchMock.mockResolvedValueOnce(json([{ code: 'APP', description: 'Approved' }]))

    await exportSubmissionList('search', 'csv', filters, { field: 'reportMonth', direction: 'ASC' })
    await expect(getStatusCodes('search')).resolves.toEqual([
      { code: 'APP', description: 'Approved' },
    ])

    const exportUrl = requestedUrl(0)
    expect(exportUrl.pathname).toBe('/api/isp-search/export/csv')
    expect(exportUrl.searchParams.getAll('millIds')).toEqual(['50', '150'])
    expect(exportUrl.searchParams.get('sort')).toBe('reportMonth,asc')
    expect(exportUrl.searchParams.has('page')).toBe(false)
    expect(requestedUrl(1).pathname).toBe('/api/mill-report-status-codes')
  })
})
