import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { approver, authValue, renderWithProviders } from '@/__tests__/test-utils'
import type { InboxSubmission, ResultPage, SearchSubmission } from '@/interfaces/SubmissionList'
import InboxPage from '@/pages/Inbox'
import SearchPage from '@/pages/Search'
import { formatReportMonth } from '@/pages/SubmissionList/SubmissionListPage'
import { ApiError } from '@/service/api-service'
import { getIspSellPriceZoneCodes, getMills } from '@/service/mills-service'
import {
  exportSubmissionList,
  getStatusCodes,
  getSubmissionListPage,
  type SubmissionListFilters,
} from '@/service/submission-list-service'

vi.mock('@/service/mills-service', () => ({
  getMills: vi.fn(),
  getIspSellPriceZoneCodes: vi.fn(),
}))

vi.mock('@/service/submission-list-service', () => ({
  getSubmissionListPage: vi.fn(),
  exportSubmissionList: vi.fn(),
  getStatusCodes: vi.fn(),
}))

const notifySuccess = vi.fn()
vi.mock('@/context/notification/useNotifications', () => ({
  useNotifications: () => ({
    toasts: [],
    notifySuccess,
    notifyError: vi.fn(),
    notifyWarning: vi.fn(),
    notifyInfo: vi.fn(),
    dismissToast: vi.fn(),
  }),
}))

// Plain buttons in place of Carbon's floating menus, as in the Mills tests.
vi.mock('@/components/common/Dropdown/Dropdown', () => ({
  default: ({
    id,
    items,
    itemToString,
    onChange,
    invalidText,
  }: {
    id: string
    items: unknown[]
    itemToString: (item: unknown) => string
    onChange: (e: { selectedItem: unknown }) => void
    invalidText?: string
  }) => (
    <div data-testid={id}>
      {items.map((item) => (
        <button
          key={itemToString(item)}
          type="button"
          onClick={() => onChange({ selectedItem: item })}
        >
          {itemToString(item)}
        </button>
      ))}
      {invalidText && <p>{invalidText}</p>}
    </div>
  ),
}))

vi.mock('@/components/common/MultiSelectWithTags/MultiSelectWithTags', () => ({
  default: ({
    id,
    items,
    selectedIds,
    onChange,
    invalidText,
  }: {
    id: string
    items: { id: string; name: string }[]
    selectedIds: string[]
    onChange: (ids: string[]) => void
    invalidText?: string
  }) => (
    <div data-testid={id}>
      {items.map((item) => (
        <button
          key={item.id}
          type="button"
          aria-pressed={selectedIds.includes(item.id)}
          onClick={() =>
            onChange(
              selectedIds.includes(item.id)
                ? selectedIds.filter((x) => x !== item.id)
                : [...selectedIds, item.id],
            )
          }
        >
          {item.name}
        </button>
      ))}
      {invalidText && <p>{invalidText}</p>}
    </div>
  ),
}))

const signedIn = authValue({ status: 'signed-in', user: approver, hasAnyRole: true })

const NO_FILTERS: SubmissionListFilters = {
  millIds: [],
  sellPriceZoneCodes: [],
  statusCode: '',
  submissionId: '',
  fromReportMonth: '',
  toReportMonth: '',
}

const flagged: InboxSubmission = {
  millReportSubmissionId: 5000,
  millReportId: 1000,
  submissionId: 777001,
  submissionSource: 'ESF',
  submissionStatusCode: 'INB',
  reportMonth: '2024-03',
  millNumber: 1001,
  millName: 'Alpha Sawmill',
  ispSellPriceZoneCode: '01',
  contactName: 'Pat Example',
  contactPhoneNumber: '2505550100',
  flagMessages: ['Total volume does not match the lines', 'Grade 1', 'Grade 1'],
}

const detached: InboxSubmission = {
  millReportSubmissionId: 5200,
  millReportId: null,
  submissionId: 777004,
  submissionSource: 'ESF',
  submissionStatusCode: 'REJ',
  reportMonth: null,
  millNumber: null,
  millName: null,
  ispSellPriceZoneCode: null,
  contactName: 'Ash Example',
  contactPhoneNumber: null,
  flagMessages: [],
}

const directUpload: InboxSubmission = {
  ...flagged,
  millReportSubmissionId: 5300,
  millReportId: 1250,
  submissionId: 5000000,
  submissionSource: 'DIRECT_UPLOAD',
  flagMessages: [],
}

const manual: SearchSubmission = {
  millReportSubmissionId: 5050,
  millReportId: 1050,
  submissionId: null,
  submissionSource: 'STAFF_ENTRY',
  millReportStatusCode: 'APP',
  reportMonth: '2024-04',
  millNumber: 1001,
  millName: 'Alpha Sawmill',
  ispSellPriceZoneCode: '01',
  contactName: 'Sam Example',
  contactPhoneNumber: null,
  millReportUpdateUserid: 'IDIR\\APPROVERB',
}

const pageOf = <T,>(content: T[], totalElements = content.length): ResultPage<T> => ({
  content,
  page: 0,
  size: 100,
  totalElements,
  totalPages: Math.ceil(totalElements / 100),
})

const table = () => screen.getByRole('table')

const rowFor = (text: string): HTMLElement => {
  const row = within(table()).getByText(text).closest('tr')
  if (!row) throw new Error(`row for ${text} not found`)
  return row
}

const choose = (testId: string, label: string) =>
  fireEvent.click(within(screen.getByTestId(testId)).getByRole('button', { name: label }))

const type = (id: string, value: string) =>
  fireEvent.change(document.getElementById(id) as HTMLInputElement, { target: { value } })

const search = () => fireEvent.click(screen.getByRole('button', { name: 'Search' }))

const renderInbox = async () => {
  renderWithProviders(<InboxPage />, { auth: signedIn, path: '/isp-inbox' })
  await within(screen.getByTestId('inbox-mill-select')).findByText('1001 - Alpha Sawmill')
}

const renderSearch = async () => {
  renderWithProviders(<SearchPage />, { auth: signedIn, path: '/isp-search' })
  await within(screen.getByTestId('search-mill-select')).findByText('1001 - Alpha Sawmill')
}

describe('Inbox and Search', () => {
  beforeEach(() => {
    window.sessionStorage.clear()
    vi.mocked(getMills).mockResolvedValue([
      {
        millId: 50,
        millNumber: 1001,
        millName: 'Alpha Sawmill',
        effectiveDate: '2020-01-01',
        expiryDate: '2099-12-31',
        revisionCount: 1,
      },
      {
        millId: 80,
        millNumber: 1001,
        millName: 'Alpha Sawmill',
        effectiveDate: '2100-01-01',
        expiryDate: '9999-12-31',
        revisionCount: 1,
      },
      {
        millId: 75,
        millNumber: 1001,
        millName: 'Alpha Sawmill',
        expiryDate: '2019-12-31',
        revisionCount: 1,
      },
    ])
    vi.mocked(getIspSellPriceZoneCodes).mockResolvedValue([
      {
        ispSellPriceZoneCode: '01',
        description: 'Zone One',
        effectiveDate: '',
        expiryDate: '',
        updateTimestamp: '',
      },
    ])
    vi.mocked(getStatusCodes).mockImplementation(async (kind) =>
      kind === 'inbox'
        ? [{ code: 'INB', description: 'Inbox' }]
        : [{ code: 'APP', description: 'Approved' }],
    )
    vi.mocked(exportSubmissionList).mockResolvedValue()
  })

  afterEach(() => {
    vi.resetAllMocks()
  })

  it('formats report months as a short month and year', () => {
    expect(formatReportMonth('2024-03')).toBe('Mar 2024')
    expect(formatReportMonth('1999-12')).toBe('Dec 1999')
    expect(formatReportMonth(null)).toBe('')
  })

  it('opens the inbox on submissions in the Inbox status', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([flagged, directUpload, detached]))

    await renderInbox()

    expect(getSubmissionListPage).toHaveBeenCalledWith(
      'inbox',
      { ...NO_FILTERS, statusCode: 'INB' },
      null,
      0,
      100,
    )
    const row = within(await screen.findByRole('table'))
      .getByText('5000')
      .closest('tr')!
    const cells = within(row)
      .getAllByRole('cell')
      .map((cell) => cell.textContent)
    expect(cells).toEqual([
      '5000',
      '1000',
      '777001',
      'ESF',
      '01',
      '1001 - Alpha Sawmill',
      'Inbox',
      'Mar 2024',
      'Pat Example',
      '2505550100',
      'Total volume does not match the lines\nGrade 1\nGrade 1',
      'Details',
    ])
    expect(within(row).getByRole('link', { name: 'Details of submission 5000' })).toHaveAttribute(
      'href',
      '/sales-summary/5000',
    )
    // A rejection detached from its report keeps its numbers but has no report, month or mill. Its
    // status has no description here, so the code is shown.
    expect(
      within(rowFor('5200'))
        .getAllByRole('cell')
        .map((cell) => cell.textContent),
    ).toEqual([
      '5200',
      '—',
      '777004',
      'ESF',
      '—',
      '—',
      'REJ',
      '—',
      'Ash Example',
      '—',
      '—',
      'Details',
    ])
    // A second report for the same mill and month is its own row, labelled by its source.
    expect(within(rowFor('5300')).getByText('Direct upload')).toBeInTheDocument()
    expect(within(rowFor('5300')).getByText('5000000')).toBeInTheDocument()
    expect(screen.getByText('1001 - Alpha Sawmill (expired 2019-12-31)')).toBeInTheDocument()
  })

  it('searches the inbox by tracking number and month range', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([]))
    await renderInbox()
    await screen.findByText('No results found')

    choose('inbox-status-select', 'All')
    type('inbox-tracking-number', '777a004')
    choose('inbox-from-month', 'January')
    type('inbox-from-year', '2024')
    choose('inbox-to-month', 'March')
    type('inbox-to-year', '2024')
    search()

    await waitFor(() =>
      expect(getSubmissionListPage).toHaveBeenLastCalledWith(
        'inbox',
        {
          ...NO_FILTERS,
          submissionId: '777004',
          fromReportMonth: '2024-01',
          toReportMonth: '2024-03',
        },
        null,
        0,
        100,
      ),
    )
  })

  it('distinguishes a future mill version with the same name and filters by its ID', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([]))
    await renderSearch()
    choose('search-mill-select', '1001 - Alpha Sawmill (effective 2100-01-01)')
    search()
    await screen.findByText('No results found')
    expect(getSubmissionListPage).toHaveBeenCalledWith(
      'search',
      { ...NO_FILTERS, millIds: ['80'] },
      null,
      0,
      100,
    )
  })

  it('withholds exports until the new results arrive', async () => {
    let finishSearch: (page: ResultPage<InboxSubmission>) => void = () => {}
    vi.mocked(getSubmissionListPage)
      .mockResolvedValueOnce(pageOf([flagged]))
      .mockReturnValueOnce(
        new Promise((resolve) => {
          finishSearch = resolve
        }),
      )
    await renderInbox()
    await screen.findByRole('button', { name: 'Export table' })

    type('inbox-tracking-number', '5000000')
    search()
    expect(screen.queryByRole('button', { name: /Export/ })).not.toBeInTheDocument()

    finishSearch(pageOf([directUpload]))
    await within(table()).findByText('5300')
    expect(screen.getByRole('button', { name: 'Export table' })).toBeInTheDocument()
  })

  it('offers the CSV alternative if a PDF cannot be generated', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([flagged]))
    vi.mocked(exportSubmissionList).mockRejectedValueOnce(new ApiError(400, 'Unsupported text'))
    await renderInbox()
    fireEvent.click(await screen.findByRole('button', { name: 'Export table' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Export as PDF' }))
    expect(await screen.findByText(/Try exporting as CSV/)).toBeInTheDocument()
  })

  it('waits for a search and checks the filters before sending them', async () => {
    await renderSearch()

    expect(screen.getByText('No search performed')).toBeInTheDocument()
    search()
    expect(
      await screen.findByText(
        'Choose at least one filter: mill, zone, status, or a From or To month.',
      ),
    ).toBeInTheDocument()

    choose('search-mill-select', '1001 - Alpha Sawmill')
    choose('search-zone-select', '01 - Zone One')
    choose('search-from-month', 'May')
    type('search-to-year', '1989')
    search()

    expect(screen.getByText('Filter by mill or by zone, not both.')).toBeInTheDocument()
    expect(screen.getByText('Enter a year for the selected month.')).toBeInTheDocument()
    expect(screen.getByText('Enter a four-digit year from 1990.')).toBeInTheDocument()

    choose('search-zone-select', '01 - Zone One')
    type('search-from-year', '2024')
    choose('search-to-month', 'April')
    type('search-to-year', '2024')
    search()

    expect(screen.getByText('The To month cannot be before the From month.')).toBeInTheDocument()
    expect(getSubmissionListPage).not.toHaveBeenCalled()
  })

  it('shows report status and the last editor, sorts on the server and exports', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([manual]))
    await renderSearch()

    choose('search-status-select', 'APP - Approved')
    search()

    const row = await screen.findByText('IDIR\\APPROVERB')
    expect(within(row.closest('tr')!).getByText('Staff entry')).toBeInTheDocument()
    expect(within(row.closest('tr')!).getByText('Apr 2024')).toBeInTheDocument()

    fireEvent.click(within(table()).getByRole('button', { name: /^Mill/ }))
    await waitFor(() =>
      expect(getSubmissionListPage).toHaveBeenLastCalledWith(
        'search',
        { ...NO_FILTERS, statusCode: 'APP' },
        { field: 'millNumber', direction: 'ASC' },
        0,
        100,
      ),
    )

    fireEvent.click(await screen.findByRole('button', { name: 'Export table' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Export as CSV' }))
    await waitFor(() =>
      expect(exportSubmissionList).toHaveBeenCalledWith(
        'search',
        'csv',
        { ...NO_FILTERS, statusCode: 'APP' },
        { field: 'millNumber', direction: 'ASC' },
      ),
    )
    expect(notifySuccess).toHaveBeenCalledWith('ISP Search exported to CSV')
  })

  it('restores the filters, sort and page after a visit to a sales summary', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([manual], 150))
    const { unmount } = renderWithProviders(<SearchPage />, {
      auth: signedIn,
      path: '/isp-search',
    })
    await within(screen.getByTestId('search-mill-select')).findByText('1001 - Alpha Sawmill')
    choose('search-from-month', 'February')
    type('search-from-year', '2023')
    search()
    await screen.findByText('IDIR\\APPROVERB')
    fireEvent.click(within(table()).getByRole('button', { name: /^Contact name/ }))
    await waitFor(() => expect(getSubmissionListPage).toHaveBeenCalledTimes(2))
    expect(screen.getByText('1 – 100 of 150 submissions')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Next page' }))
    await waitFor(() => expect(getSubmissionListPage).toHaveBeenCalledTimes(3))
    unmount()
    vi.mocked(getSubmissionListPage).mockClear()

    await renderSearch()

    expect(getSubmissionListPage).toHaveBeenCalledOnce()
    expect(getSubmissionListPage).toHaveBeenCalledWith(
      'search',
      { ...NO_FILTERS, fromReportMonth: '2023-02' },
      { field: 'contactName', direction: 'ASC' },
      1,
      100,
    )
    expect(document.getElementById('search-from-year')).toHaveValue('2023')
  })

  it('moves to the last page when a restored page no longer has rows', async () => {
    window.sessionStorage.setItem(
      'isp-inbox-list',
      JSON.stringify({
        filters: { ...NO_FILTERS, statusCode: 'INB' },
        sort: null,
        page: 4,
        pageSize: 100,
      }),
    )
    vi.mocked(getSubmissionListPage)
      .mockResolvedValueOnce({ ...pageOf([], 120), page: 3 })
      .mockResolvedValueOnce({ ...pageOf([flagged], 120), page: 1 })

    await renderInbox()

    await within(await screen.findByRole('table')).findByText('5000')
    expect(vi.mocked(getSubmissionListPage).mock.calls.map((call) => call[3])).toEqual([3, 1])
  })

  it('clears the filters, the rows and the saved search', async () => {
    vi.mocked(getSubmissionListPage).mockResolvedValue(pageOf([flagged]))
    await renderInbox()
    await within(table()).findByText('5000')
    expect(screen.getByText('1 result found')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Clear filters' }))

    expect(screen.getByText('No search performed')).toBeInTheDocument()
    expect(screen.queryByText(/results? found$/)).not.toBeInTheDocument()
    expect(window.sessionStorage.getItem('isp-inbox-list')).toBeNull()
  })

  it('shows the message the API refuses a search with', async () => {
    vi.mocked(getSubmissionListPage).mockRejectedValue(
      new ApiError(400, 'Report months cannot be earlier than 1990.'),
    )

    await renderInbox()

    expect(
      await screen.findByText('Report months cannot be earlier than 1990.'),
    ).toBeInTheDocument()
    expect(screen.getByText('Search failed')).toBeInTheDocument()
    expect(screen.getByText('Something went wrong')).toBeInTheDocument()
    expect(screen.queryByText(/results? found/)).not.toBeInTheDocument()

    // Closing the message does not make the failed search look like an empty one.
    fireEvent.click(screen.getByRole('button', { name: 'close notification' }))
    expect(screen.queryByText('Search failed')).not.toBeInTheDocument()
    expect(screen.getByText('Something went wrong')).toBeInTheDocument()
  })

  it('moves to the message of a failed search, but not when the page opens on a failure', async () => {
    vi.mocked(getSubmissionListPage).mockRejectedValue(new Error('The list could not be loaded.'))
    await renderInbox()
    expect(await screen.findByText('Search failed')).toBeInTheDocument()
    const notifications = document.querySelector('.isp-page-notifications')
    expect(notifications).not.toHaveFocus()

    search()

    await waitFor(() => expect(notifications).toHaveFocus())
  })

  it('leaves the focus alone when the page opens past the last page and that page fails', async () => {
    window.sessionStorage.setItem(
      'isp-inbox-list',
      JSON.stringify({ filters: NO_FILTERS, sort: null, page: 4, pageSize: 100 }),
    )
    vi.mocked(getSubmissionListPage)
      .mockResolvedValueOnce({ ...pageOf([], 120), page: 3 })
      .mockRejectedValue(new Error('The list could not be loaded.'))
    await renderInbox()

    expect(await screen.findByText('Search failed')).toBeInTheDocument()
    const notifications = document.querySelector('.isp-page-notifications')
    expect(notifications).not.toHaveFocus()

    fireEvent.click(within(table()).getByRole('button', { name: /^Mill/ }))

    await waitFor(() => expect(notifications).toHaveFocus())
  })

  it('removes the last failure as soon as another search starts', async () => {
    vi.mocked(getSubmissionListPage)
      .mockRejectedValueOnce(new Error('The list could not be loaded. (HTTP 500)'))
      .mockReturnValueOnce(new Promise(() => {}))
    await renderInbox()
    await screen.findByText('Search failed')

    search()

    expect(screen.queryByText('Search failed')).not.toBeInTheDocument()
    expect(screen.queryByText('Something went wrong')).not.toBeInTheDocument()
    expect(screen.getByText('Loading results…')).toBeInTheDocument()
  })

  it('shows placeholder rows while a sorted list loads, with the headers and count in place', async () => {
    let answer: (page: ResultPage<InboxSubmission>) => void = () => {}
    vi.mocked(getSubmissionListPage)
      .mockResolvedValueOnce(pageOf([flagged], 130))
      .mockReturnValueOnce(
        new Promise((resolve) => {
          answer = resolve as typeof answer
        }),
      )
    await renderInbox()
    await within(table()).findByText('5000')
    const sortByMill = within(table()).getByRole('button', { name: /^Mill/ })
    sortByMill.focus()

    fireEvent.click(sortByMill)

    expect(table()).toHaveAttribute('aria-busy', 'true')
    expect(within(table()).queryByText('5000')).not.toBeInTheDocument()
    expect(screen.getByText('130 results found')).toBeInTheDocument()
    expect(sortByMill).toHaveFocus()

    answer(pageOf([directUpload], 130))

    expect(await within(table()).findByText('5300')).toBeInTheDocument()
    expect(table()).not.toHaveAttribute('aria-busy')
    expect(sortByMill).toHaveFocus()
    expect(sortByMill.closest('th')).toHaveAttribute('aria-sort', 'ascending')
  })

  it('moves to the first field to correct and drops each message once it is corrected', async () => {
    await renderSearch()
    choose('search-from-month', 'May')
    type('search-to-year', '1989')

    search()

    expect(document.getElementById('search-from-year')).toHaveFocus()
    type('search-from-year', '2024')
    expect(screen.queryByText('Enter a year for the selected month.')).not.toBeInTheDocument()
    expect(screen.getByText('Enter a four-digit year from 1990.')).toBeInTheDocument()
  })

  it('drops the request for a filter as soon as one is chosen', async () => {
    await renderSearch()
    search()
    expect(await screen.findByText('Choose a filter')).toBeInTheDocument()

    choose('search-status-select', 'APP - Approved')

    expect(screen.queryByText('Choose a filter')).not.toBeInTheDocument()
  })
})
