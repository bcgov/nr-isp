import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import type { ReactNode } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { approver, authValue, renderWithProviders } from '@/__tests__/test-utils'
import type { MillModel } from '@/interfaces/Mill'
import MillsPage from '@/pages/Mills'
import { ApiError } from '@/service/api-service'
import {
  addMillVersion,
  createMill,
  deleteMill,
  exportMills,
  getIspSellPriceZoneCodes,
  getMills,
  updateMill,
} from '@/service/mills-service'
import { toIsoLocalDate } from '@/utils/dateFormatter'
import { GENERAL_FAILURE_MESSAGE } from '@/utils/notificationMessages'

vi.mock('@/service/mills-service', () => ({
  getMills: vi.fn(),
  getIspSellPriceZoneCodes: vi.fn(),
  createMill: vi.fn(),
  addMillVersion: vi.fn(),
  updateMill: vi.fn(),
  deleteMill: vi.fn(),
  exportMills: vi.fn(),
}))

// Simplified stand-ins for the shared select widgets so tests can interact through plain buttons
// instead of driving Carbon's floating menus.
vi.mock('@/components/common/Dropdown/Dropdown', () => ({
  default: ({
    id,
    titleText,
    items,
    itemToString,
    invalidText,
    onChange,
  }: {
    id: string
    titleText: ReactNode
    items: unknown[]
    itemToString: (item: unknown) => string
    invalidText?: string
    onChange: (e: { selectedItem: unknown }) => void
  }) => (
    <div data-testid={id}>
      <span data-testid={`${id}-label`}>{titleText}</span>
      {items.map((item) => (
        <button
          key={itemToString(item)}
          type="button"
          onClick={() => onChange({ selectedItem: item })}
        >
          {itemToString(item)}
        </button>
      ))}
      {invalidText}
    </div>
  ),
}))

vi.mock('@/components/common/MultiSelectWithTags/MultiSelectWithTags', () => ({
  default: ({
    id,
    items,
    selectedIds,
    onChange,
  }: {
    id: string
    items: { id: string; name: string }[]
    selectedIds: string[]
    onChange: (ids: string[]) => void
  }) => (
    <div data-testid={id}>
      {items.map((item) => (
        <button
          key={item.id}
          type="button"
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
    </div>
  ),
}))

const millA: MillModel = {
  millId: 1,
  millNumber: 100,
  millName: 'Alpha Mill',
  ispSellPriceZoneCode: 'Z1',
  clientNumber: 'C100',
  clientLocnCode: '01',
  comments: 'first',
  effectiveDate: '2020-01-01',
  expiryDate: '9999-12-31',
  updateTimestamp: '2024-01-05T10:20:30-08:00',
  updateUserid: 'USERA',
  revisionCount: 1,
}

const millB: MillModel = {
  millId: 2,
  millNumber: 200,
  millName: 'Beta Mill',
  ispSellPriceZoneCode: 'Z2',
  clientNumber: 'C200',
  clientLocnCode: '02',
  comments: null,
  effectiveDate: '2030-01-01',
  expiryDate: '9999-12-31',
  updateTimestamp: '2023-11-14T22:13:20-08:00',
  updateUserid: 'USERB',
  revisionCount: 1,
}

const zones = [
  {
    ispSellPriceZoneCode: 'Z2',
    description: 'Zone Two',
    effectiveDate: '',
    expiryDate: '',
    updateTimestamp: '',
  },
  {
    ispSellPriceZoneCode: 'Z1',
    description: 'Zone One',
    effectiveDate: '',
    expiryDate: '',
    updateTimestamp: '',
  },
]

const admin = authValue({
  status: 'signed-in',
  user: { ...approver, roles: ['ISP_ADMIN'] },
  hasAnyRole: true,
  isAdmin: true,
})

const renderPage = async (auth = admin) => {
  renderWithProviders(<MillsPage />, { auth, path: '/mills' })
  await waitFor(() => expect(getMills).toHaveBeenCalled())
  // wait until the mill options built from the loaded data appear
  await within(screen.getByTestId('mill-number-select')).findByText('100')
}

const table = () => screen.getByRole('table')

const searchAll = async () => {
  fireEvent.click(screen.getByRole('button', { name: 'Search' }))
  await within(table()).findByText('Alpha Mill')
}

const rowFor = (text: string): HTMLElement => {
  const row = within(table()).getByText(text).closest('tr')
  if (!row) throw new Error(`row for ${text} not found`)
  return row
}

const panel = (name: string) => screen.getByRole('complementary', { name })

const field = (name: string) => screen.getByRole<HTMLInputElement>('textbox', { name })

const type = (name: string, value: string) => fireEvent.change(field(name), { target: { value } })

const typeDate = (name: string, value: string) => {
  type(name, value)
  fireEvent.blur(field(name))
}

const zoneField = () => screen.getByTestId('mill-ispSellPriceZoneCode')

const chooseZone = (name: string) => fireEvent.click(within(zoneField()).getByText(name))

const save = () => fireEvent.click(screen.getByRole('button', { name: 'Save mill' }))

const openAddPanel = () => fireEvent.click(screen.getByRole('button', { name: 'Add mill' }))

const fillNewMill = (overrides: Partial<Record<string, string>> = {}) => {
  const values = {
    millNumber: '300',
    millName: 'Gamma Mill',
    zone: 'Z1 - Zone One',
    clientNumber: 'C300',
    clientLocnCode: '03',
    comments: 'new mill',
    effectiveDate: '2024-05-01',
    expiryDate: '',
    ...overrides,
  }
  type('Mill number', values.millNumber)
  type('Mill name', values.millName)
  if (values.zone) chooseZone(values.zone)
  type('Client number', values.clientNumber)
  type('Client location', values.clientLocnCode)
  type('Comments', values.comments)
  typeDate('Effective date', values.effectiveDate)
  if (values.expiryDate) typeDate('Expiry date', values.expiryDate)
}

const openEditPanel = (millName: string) => {
  const editButton = within(rowFor(millName)).getByRole('button', { name: /^Edit/ })
  // A click moves focus in a browser, but not here.
  editButton.focus()
  fireEvent.click(editButton)
}

/** The message in the panel or dialog that says why the API refused an action. */
const findRefusal = async (title: string): Promise<HTMLElement> => {
  const refusal = (await screen.findByText(title)).closest<HTMLElement>('[role="alert"]')
  if (!refusal) throw new Error(`"${title}" is not announced`)
  return refusal
}

const openDeleteDialog = (millName: string) =>
  fireEvent.click(within(rowFor(millName)).getByRole('button', { name: /^Delete/ }))

const confirmDelete = () =>
  fireEvent.click(
    within(screen.getByRole('dialog', { name: /delete this mill/ })).getByRole('button', {
      name: 'Delete',
    }),
  )

const exportAs = (formatName: string) => {
  fireEvent.click(screen.getByRole('button', { name: 'Export table' }))
  fireEvent.click(screen.getByRole('menuitem', { name: `Export as ${formatName}` }))
}

const pageMessages = () => document.querySelector('.isp-page-notifications') as HTMLElement

const expectSuccess = async (title: string) => {
  const message = await within(pageMessages()).findByText(title)
  expect(message.closest('[role="status"]')).toHaveClass('cds--inline-notification--success')
}

const expectReloadWarning = () =>
  expect(within(pageMessages()).getByText('Mill list not reloaded')).toBeInTheDocument()

const changedElsewhere: MillModel = { ...millA, millName: 'Changed Elsewhere', revisionCount: 2 }

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(getMills).mockResolvedValue([millA, millB])
  vi.mocked(getIspSellPriceZoneCodes).mockResolvedValue(zones)
  vi.mocked(createMill).mockResolvedValue({ ...millA, millId: 3, millNumber: 300 })
  vi.mocked(addMillVersion).mockResolvedValue({ ...millA, millId: 4 })
  vi.mocked(updateMill).mockResolvedValue(millA)
  vi.mocked(deleteMill).mockResolvedValue(undefined)
  vi.mocked(exportMills).mockResolvedValue(undefined)
})

describe('MillsPage', () => {
  it('loads mills and zones and waits for a search', async () => {
    await renderPage()

    expect(screen.getByRole('heading', { level: 1, name: 'Mill Table' })).toBeInTheDocument()
    expect(getIspSellPriceZoneCodes).toHaveBeenCalled()
    expect(screen.getByText('Your search results will appear here.')).toBeInTheDocument()
    expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument()
    // zones are offered by description
    const zoneButtons = within(screen.getByTestId('zone-select')).getAllByRole('button')
    expect(zoneButtons.map((button) => button.textContent)).toEqual([
      'Z1 - Zone One',
      'Z2 - Zone Two',
    ])
  })

  it('reports a failed load', async () => {
    vi.mocked(getMills).mockRejectedValue(new Error('nope'))
    renderWithProviders(<MillsPage />, { auth: admin })

    expect(await screen.findByText('Unable to load mills')).toBeInTheDocument()
    expect(screen.getByText(/could not be loaded/)).toBeInTheDocument()
    expect(screen.getByText('Your search results will appear here.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add mill' })).toBeDisabled()
  })

  it('prevents adding a mill when the zone lookup failed', async () => {
    vi.mocked(getIspSellPriceZoneCodes).mockRejectedValue(new Error('no zones'))
    renderWithProviders(<MillsPage />, { auth: admin })
    await screen.findByText('Unable to load mills')
    expect(screen.getByRole('button', { name: 'Add mill' })).toBeDisabled()
  })

  it('shows every mill by name after searching without filters', async () => {
    await renderPage()
    await searchAll()

    const names = within(table())
      .getAllByRole('row')
      .slice(1)
      .map((row) => row.querySelectorAll('td')[1]?.textContent)
    expect(names).toEqual(['Alpha Mill', 'Beta Mill'])
    // dates are shown in the medium format, the update timestamp by its date
    expect(within(table()).getByText('Jan 1, 2020')).toBeInTheDocument()
    expect(within(table()).getByText('Nov 14, 2023')).toBeInTheDocument()
  })

  it('shows the matching mills once they load when Search is pressed before then', async () => {
    let finishLoading: (mills: MillModel[]) => void = () => {}
    vi.mocked(getMills).mockReturnValue(
      new Promise((resolve) => {
        finishLoading = resolve
      }),
    )
    renderWithProviders(<MillsPage />, { auth: admin })
    expect(screen.getByRole('button', { name: 'Add mill' })).toBeDisabled()
    fireEvent.click(within(screen.getByTestId('active-filter-select')).getByText('Active'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(screen.queryByText('No results found')).not.toBeInTheDocument()

    await act(async () => finishLoading([millA, millB]))
    expect(await within(table()).findByText('Alpha Mill')).toBeInTheDocument()
    expect(within(table()).queryByText('Beta Mill')).not.toBeInTheDocument()
    expect(screen.getByText('1 result found')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add mill' })).toBeEnabled()
  })

  it('does not say that nothing matches when the mills could not be loaded', async () => {
    vi.mocked(getMills).mockRejectedValue(new Error('nope'))
    renderWithProviders(<MillsPage />, { auth: admin })
    await screen.findByText('Unable to load mills')
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(screen.getByText('Something went wrong')).toBeInTheDocument()
    expect(screen.queryByText('No results found')).not.toBeInTheDocument()
    expect(screen.queryByText(/results? found/)).not.toBeInTheDocument()
  })

  it('filters by mill number, name and zone', async () => {
    await renderPage()
    fireEvent.click(within(screen.getByTestId('mill-number-select')).getByText('100'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await within(table()).findByText('Alpha Mill')
    expect(within(table()).queryByText('Beta Mill')).not.toBeInTheDocument()

    // name and zone filters that only match Beta leave nothing
    fireEvent.click(within(screen.getByTestId('mill-name-select')).getByText('Beta Mill'))
    fireEvent.click(within(screen.getByTestId('zone-select')).getByText('Z2 - Zone Two'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    expect(await screen.findByText('No results found')).toBeInTheDocument()
  })

  it('filters by active and inactive status', async () => {
    await renderPage()
    fireEvent.click(within(screen.getByTestId('active-filter-select')).getByText('Active'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await within(table()).findByText('Alpha Mill')
    expect(within(table()).queryByText('Beta Mill')).not.toBeInTheDocument()

    fireEvent.click(within(screen.getByTestId('active-filter-select')).getByText('Inactive'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))
    await within(table()).findByText('Beta Mill')
    expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument()
  })

  it('counts a mill as active through its expiry date', async () => {
    const today = toIsoLocalDate(new Date())
    vi.mocked(getMills).mockResolvedValue([{ ...millA, expiryDate: today }, millB])
    await renderPage()
    fireEvent.click(within(screen.getByTestId('active-filter-select')).getByText('Active'))
    fireEvent.click(screen.getByRole('button', { name: 'Search' }))

    expect(await within(table()).findByText('Alpha Mill')).toBeInTheDocument()
  })

  it('clears the filters and the results', async () => {
    await renderPage()
    await searchAll()

    fireEvent.click(screen.getByRole('button', { name: 'Clear filters' }))

    expect(await screen.findByText('Your search results will appear here.')).toBeInTheDocument()
    expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument()
  })

  it('adds a mill with an open expiry date', async () => {
    await renderPage()
    openAddPanel()
    expect(within(panel('Add mill')).getByText('Required fields')).toBeInTheDocument()
    fillNewMill()
    save()

    await expectSuccess('Mill 300 added')
    expect(createMill).toHaveBeenCalledExactlyOnceWith({
      millNumber: 300,
      millName: 'Gamma Mill',
      ispSellPriceZoneCode: 'Z1',
      clientNumber: 'C300',
      clientLocnCode: '03',
      effectiveDate: '2024-05-01',
      expiryDate: '9999-12-31',
      comments: 'new mill',
    })
    expect(addMillVersion).not.toHaveBeenCalled()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
  })

  it('names every empty required field and goes to the first', async () => {
    await renderPage()
    openAddPanel()
    save()

    for (const name of [
      'Mill number',
      'Mill name',
      'Client number',
      'Client location',
      'Effective date',
      'Comments',
    ]) {
      expect(field(name)).toBeRequired()
      expect(field(name)).toBeInvalid()
      expect(
        screen.getByText(`${name} ${name === 'Comments' ? 'are' : 'is'} required.`),
      ).toBeInTheDocument()
    }
    expect(field('Expiry date')).not.toBeRequired()
    expect(field('Expiry date')).toBeValid()
    expect(field('Mill number')).toHaveFocus()
    expect(createMill).not.toHaveBeenCalled()
  })

  it('adds a mill only once it has a zone, which is marked as required', async () => {
    await renderPage()
    openAddPanel()
    expect(screen.getByTestId('mill-ispSellPriceZoneCode-label').textContent).toBe('*Zone')
    fillNewMill({ zone: '' })
    save()
    expect(zoneField()).toHaveTextContent('Zone is required.')
    expect(createMill).not.toHaveBeenCalled()

    chooseZone('Z2 - Zone Two')
    save()
    await expectSuccess('Mill 300 added')
    expect(createMill).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({ ispSellPriceZoneCode: 'Z2' }),
    )
  })

  it('accepts only digits in the new mill number', async () => {
    await renderPage()
    openAddPanel()

    type('Mill number', '12a3')
    expect(field('Mill number')).toHaveValue('123')
    expect(field('Mill number')).toHaveAttribute('maxlength', '10')
    expect(field('Mill name')).toHaveAttribute('maxlength', '100')
    expect(field('Client location')).toHaveAttribute('maxlength', '2')
    expect(field('Comments')).toHaveAttribute('maxlength', '4000')
  })

  it('shows and pins an added mill while a search is active', async () => {
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockResolvedValue([
      millA,
      millB,
      { ...millA, millId: 3, millNumber: 300, millName: 'Gamma Mill' },
    ])

    openAddPanel()
    fillNewMill()
    save()

    await within(table()).findByText('Gamma Mill')
    await waitFor(() =>
      expect(within(table()).getAllByRole('row')[1]).toHaveTextContent('Gamma Mill'),
    )
    // sorting afterwards unpins the new row
    fireEvent.click(within(table()).getByRole('button', { name: /Mill name/ }))
    await waitFor(() =>
      expect(within(table()).getAllByRole('row')[1]).toHaveTextContent('Alpha Mill'),
    )
  })

  it('lets the API decide whether a mill number exists, so a choice can be corrected', async () => {
    // Someone else added mill 300 after this page loaded.
    vi.mocked(createMill).mockRejectedValue(new ApiError(400, 'Mill number 300 already exists.'))
    await renderPage()
    openAddPanel()
    fillNewMill()
    save()

    const refusal = await findRefusal('Mill not saved')
    expect(refusal).toHaveTextContent('Mill number 300 already exists.')
    expect(field('Mill name')).toHaveValue('Gamma Mill')

    fireEvent.click(screen.getByLabelText('New version of an existing mill number'))
    save()

    await expectSuccess('New version of mill 100 added')
    expect(addMillVersion).toHaveBeenCalledWith(
      expect.objectContaining({ millNumber: 300, millName: 'Gamma Mill' }),
    )
  })

  it('adds a mill with no expiry after the entered one is cleared', async () => {
    await renderPage()
    openAddPanel()
    fillNewMill({ expiryDate: '2035-12-31' })
    typeDate('Expiry date', '')
    save()

    await waitFor(() =>
      expect(createMill).toHaveBeenCalledWith(
        expect.objectContaining({ expiryDate: '9999-12-31' }),
      ),
    )
  })

  it('adds a version of an existing mill number when asked to, keeping its name', async () => {
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockResolvedValue([
      millA,
      millB,
      { ...millA, millId: 4, clientNumber: 'C999', effectiveDate: '2030-01-01' },
    ])
    openAddPanel()
    fireEvent.click(screen.getByLabelText('New version of an existing mill number'))
    fillNewMill({
      millNumber: '100',
      millName: 'Alpha Mill',
      clientNumber: 'C999',
      effectiveDate: '2030-01-01',
      expiryDate: '2035-12-31',
    })
    save()

    await expectSuccess('New version of mill 100 added')
    expect(addMillVersion).toHaveBeenCalledWith(
      expect.objectContaining({
        millNumber: 100,
        millName: 'Alpha Mill',
        clientNumber: 'C999',
        effectiveDate: '2030-01-01',
        expiryDate: '2035-12-31',
      }),
    )
    expect(createMill).not.toHaveBeenCalled()
    // the new version is pinned by its own ID, not by the number it shares
    await waitFor(() => expect(within(table()).getAllByRole('row')[1]).toHaveTextContent('C999'))
  })

  it('refuses a duplicate name and dates out of order beside their fields', async () => {
    await renderPage()
    openAddPanel()
    fillNewMill({
      millName: 'beta mill',
      effectiveDate: '2024-05-01',
      expiryDate: '2024-04-30',
    })
    save()

    expect(field('Mill name')).toHaveAccessibleDescription(
      'A record with this mill name already exists.',
    )
    expect(field('Mill name')).toHaveFocus()
    expect(field('Effective date')).toBeInvalid()
    expect(screen.getByText('Effective date cannot be after expiry date.')).toBeInTheDocument()
    expect(createMill).not.toHaveBeenCalled()
  })

  it('hides technical text when saving fails, and keeps what was entered', async () => {
    vi.mocked(createMill).mockRejectedValue(new ApiError(500, 'Failed to save mill. (HTTP 500)'))
    await renderPage()
    openAddPanel()
    fillNewMill()
    save()

    expect(await findRefusal('Mill not saved')).toHaveTextContent(GENERAL_FAILURE_MESSAGE)
    expect(screen.queryByText(/HTTP 500/)).not.toBeInTheDocument()
    expect(field('Mill name')).toHaveValue('Gamma Mill')

    // the next attempt replaces the message
    vi.mocked(createMill).mockResolvedValue({ ...millA, millId: 3, millNumber: 300 })
    save()
    await expectSuccess('Mill 300 added')
    expect(screen.queryByText(GENERAL_FAILURE_MESSAGE)).not.toBeInTheDocument()
  })

  it('closes the panel when the mill was added but the mills cannot be reloaded', async () => {
    await renderPage()
    vi.mocked(getMills).mockRejectedValue(new Error('Failed to load mills. (HTTP 503)'))
    openAddPanel()
    fillNewMill()
    save()

    await expectSuccess('Mill 300 added')
    expectReloadWarning()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    expect(createMill).toHaveBeenCalledTimes(1)
  })

  it('edits a mill and gives focus back to its row', async () => {
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')

    expect(panel('Edit mill 100')).toBeInTheDocument()
    expect(field('Mill number')).toHaveAttribute('readonly')
    expect(field('Mill name')).toHaveFocus()
    expect(field('Comments')).toBeRequired()
    type('Mill name', 'Zed Mill')
    type('Comments', 'updated comment')
    chooseZone('Z2 - Zone Two')
    save()

    await expectSuccess('Mill 100 saved')
    expect(updateMill).toHaveBeenCalledExactlyOnceWith(1, {
      millName: 'Zed Mill',
      ispSellPriceZoneCode: 'Z2',
      clientNumber: 'C100',
      clientLocnCode: '01',
      comments: 'updated comment',
      effectiveDate: '2020-01-01',
      expiryDate: '9999-12-31',
      revisionCount: 1,
    })
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    await waitFor(() =>
      expect(within(rowFor('Alpha Mill')).getByRole('button', { name: /^Edit/ })).toHaveFocus(),
    )
  })

  it('keeps a saved edit at its new revision when the mills cannot be reloaded', async () => {
    vi.mocked(updateMill).mockResolvedValue({ ...millA, millName: 'Zed Mill', revisionCount: 2 })
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    vi.mocked(getMills).mockRejectedValue(new Error('Failed to load mills. (HTTP 503)'))
    type('Mill name', 'Zed Mill')
    save()

    await within(table()).findByText('Zed Mill')
    await expectSuccess('Mill 100 saved')
    expectReloadWarning()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()

    // The next edit sends the revision the save returned, so it is not refused as stale.
    openEditPanel('Zed Mill')
    save()
    await waitFor(() =>
      expect(updateMill).toHaveBeenLastCalledWith(1, expect.objectContaining({ revisionCount: 2 })),
    )
  })

  it('keeps the results of the last search after a save, whatever the filters say since', async () => {
    await renderPage()
    await searchAll()
    fireEvent.click(within(screen.getByTestId('mill-name-select')).getByText('Beta Mill'))
    openEditPanel('Alpha Mill')
    save()

    await expectSuccess('Mill 100 saved')
    expect(within(table()).getByText('Alpha Mill')).toBeInTheDocument()
    expect(screen.getByText('2 results found')).toBeInTheDocument()
  })

  it('lists a mill without comments, and asks for some when it is edited', async () => {
    await renderPage()
    await searchAll()
    expect(rowFor('Beta Mill')).toBeInTheDocument()
    openEditPanel('Beta Mill')
    type('Comments', '  ')
    save()
    expect(screen.getByText('Comments are required.')).toBeInTheDocument()
    expect(field('Comments')).toHaveFocus()
    expect(updateMill).not.toHaveBeenCalled()

    type('Comments', 'Reviewed')
    save()
    await waitFor(() =>
      expect(updateMill).toHaveBeenCalledWith(2, expect.objectContaining({ comments: 'Reviewed' })),
    )
  })

  it('lists a mill without a zone, and makes the user choose one when it is edited', async () => {
    vi.mocked(getMills).mockResolvedValue([{ ...millA, ispSellPriceZoneCode: null }, millB])
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    save()
    expect(zoneField()).toHaveTextContent('Zone is required.')
    expect(updateMill).not.toHaveBeenCalled()

    chooseZone('Z2 - Zone Two')
    save()
    await waitFor(() =>
      expect(updateMill).toHaveBeenCalledExactlyOnceWith(
        1,
        expect.objectContaining({ ispSellPriceZoneCode: 'Z2' }),
      ),
    )
  })

  it('refuses to empty a date or to take the name of another mill', async () => {
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    type('Mill name', 'Beta Mill')
    typeDate('Expiry date', '')
    save()

    expect(screen.getByText('A record with this mill name already exists.')).toBeInTheDocument()
    expect(screen.getByText('Expiry date is required.')).toBeInTheDocument()
    expect(updateMill).not.toHaveBeenCalled()
    expect(field('Mill name')).toHaveValue('Beta Mill')
  })

  it('refuses an edit whose effective date is after its expiry date', async () => {
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    typeDate('Effective date', '2030-05-01')
    typeDate('Expiry date', '2020-01-01')
    save()

    expect(screen.getByText('Effective date cannot be after expiry date.')).toBeInTheDocument()
    expect(field('Effective date')).toHaveFocus()
    expect(updateMill).not.toHaveBeenCalled()
  })

  it('tells the user to refresh a mill someone else changed, then edits its current values', async () => {
    vi.mocked(updateMill).mockRejectedValueOnce(
      new ApiError(409, 'Mill 100 was changed by BJONES after you opened it.'),
    )
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    vi.mocked(getMills).mockResolvedValue([changedElsewhere, millB])
    type('Mill name', 'My Edit')
    save()

    const refusal = await findRefusal('This mill was updated')
    expect(refusal).toHaveTextContent('Mill 100 was changed by BJONES after you opened it.')
    expect(refusal).toHaveTextContent(/Refresh to load the latest version/)
    // what was entered stays in view to copy from, and the table shows the current values
    expect(field('Mill name')).toHaveValue('My Edit')
    expect(await within(table()).findByText('Changed Elsewhere')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Save mill' })).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))
    expect(field('Mill name')).toHaveValue('Changed Elsewhere')
    expect(field('Mill name')).toHaveFocus()
    expect(screen.queryByText('This mill was updated')).not.toBeInTheDocument()

    type('Mill name', 'My Edit')
    save()
    await waitFor(() =>
      expect(updateMill).toHaveBeenLastCalledWith(
        1,
        expect.objectContaining({ millName: 'My Edit', revisionCount: 2 }),
      ),
    )
  })

  it('closes the edit of a mill someone else deleted, and says why', async () => {
    vi.mocked(updateMill).mockRejectedValue(
      new ApiError(409, 'The mill you edited (ID 1) no longer exists.'),
    )
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    vi.mocked(getMills).mockResolvedValue([millB])
    save()

    expect(await screen.findByText('Unable to save mill')).toBeInTheDocument()
    expect(screen.getByText('The mill you edited (ID 1) no longer exists.')).toBeInTheDocument()
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    await waitFor(() => expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument())
    expect(document.querySelector('.isp-page-notifications')).toHaveFocus()
  })

  it('keeps the edit open when a refused edit cannot reload the mills', async () => {
    vi.mocked(updateMill).mockRejectedValue(new ApiError(409, 'Mill 100 was changed.'))
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    vi.mocked(getMills).mockRejectedValue(new Error('offline'))
    save()

    expect(await findRefusal('Mill not saved')).toHaveTextContent('Mill 100 was changed.')
    expect(screen.getByRole('button', { name: 'Save mill' })).toBeInTheDocument()
  })

  it('keeps a success on the page until it is dismissed or another action starts', async () => {
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    save()
    await expectSuccess('Mill 100 saved')
    openAddPanel()
    expect(screen.queryByText('Mill 100 saved')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    openEditPanel('Alpha Mill')
    save()
    await expectSuccess('Mill 100 saved')
    fireEvent.click(screen.getByRole('button', { name: 'close notification' }))
    expect(screen.queryByText('Mill 100 saved')).not.toBeInTheDocument()
  })

  it('asks before closing an editor with changes, and not without', async () => {
    await renderPage()
    await searchAll()
    openEditPanel('Alpha Mill')
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()

    openEditPanel('Alpha Mill')
    type('Mill name', 'Half typed')
    fireEvent.click(within(panel('Edit mill 100')).getByRole('button', { name: 'Close' }))
    const prompt = screen.getByRole('dialog', { name: 'Discard changes?' })
    fireEvent.click(within(prompt).getByRole('button', { name: 'Keep editing' }))
    expect(field('Mill name')).toHaveValue('Half typed')

    fireEvent.keyDown(field('Mill name'), { key: 'Escape' })
    fireEvent.click(screen.getByRole('button', { name: 'Discard changes' }))
    expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
    expect(updateMill).not.toHaveBeenCalled()
    // the next edit starts from the saved values
    openEditPanel('Alpha Mill')
    expect(field('Mill name')).toHaveValue('Alpha Mill')
  })

  it('counts the choice of a new version as a change', async () => {
    await renderPage()
    openAddPanel()
    fireEvent.click(screen.getByLabelText('New version of an existing mill number'))
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))

    expect(screen.getByRole('dialog', { name: 'Discard changes?' })).toBeInTheDocument()
  })

  it('names the mill before deleting it, and cancelling leaves it alone', async () => {
    await renderPage()
    await searchAll()
    openDeleteDialog('Alpha Mill')

    const dialog = screen.getByRole('dialog', {
      name: 'Are you sure you want to delete this mill?',
    })
    expect(dialog).toHaveTextContent('Mill 100 (Alpha Mill), in effect from Jan 1, 2020')
    expect(dialog).toHaveTextContent('This action cannot be undone.')
    fireEvent.click(within(dialog).getByRole('button', { name: 'Cancel' }))

    expect(screen.queryByRole('dialog', { name: /delete this mill/ })).not.toBeInTheDocument()
    expect(deleteMill).not.toHaveBeenCalled()
    expect(within(table()).getByText('Alpha Mill')).toBeInTheDocument()
  })

  it('deletes a mill after confirmation', async () => {
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockResolvedValue([millB])
    openDeleteDialog('Alpha Mill')
    confirmDelete()

    await expectSuccess('Mill 100 deleted')
    expect(deleteMill).toHaveBeenCalledExactlyOnceWith(1, 1)
    expect(screen.queryByRole('dialog', { name: /delete this mill/ })).not.toBeInTheDocument()
    await waitFor(() => expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument())
  })

  it('reports a delete as done when the mills cannot be reloaded', async () => {
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockRejectedValue(new Error('Failed to load mills. (HTTP 503)'))
    openDeleteDialog('Alpha Mill')
    confirmDelete()

    await expectSuccess('Mill 100 deleted')
    expectReloadWarning()
    await waitFor(() => expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument())
    expect(screen.queryByText('Unable to delete mill')).not.toBeInTheDocument()
  })

  it('drops a mill that someone else already deleted, and says so', async () => {
    vi.mocked(deleteMill).mockRejectedValue(new ApiError(404, 'Failed to delete mill. (HTTP 404)'))
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockResolvedValue([millB])
    openDeleteDialog('Alpha Mill')
    confirmDelete()

    expect(await screen.findByText('Mill 100 already deleted')).toBeInTheDocument()
    await waitFor(() => expect(within(table()).queryByText('Alpha Mill')).not.toBeInTheDocument())
    expect(screen.queryByText('Mill 100 deleted')).not.toBeInTheDocument()
    expect(screen.queryByText('Unable to delete mill')).not.toBeInTheDocument()
    expect(within(table()).getByText('Beta Mill')).toBeInTheDocument()
  })

  it.each([
    [
      'a mill with reports',
      new ApiError(400, 'ORA-02292: integrity constraint (THE.MREP_MILL_FK) violated'),
      'This mill has sales summary reports, so it cannot be deleted.',
    ],
    ['a server error', new ApiError(500, 'Failed (HTTP 500)'), GENERAL_FAILURE_MESSAGE],
  ])('keeps the dialog open with the reason for %s', async (_case, error, message) => {
    vi.mocked(deleteMill).mockRejectedValue(error)
    await renderPage()
    await searchAll()
    openDeleteDialog('Alpha Mill')
    confirmDelete()

    const refusal = await findRefusal('Mill not deleted')
    expect(refusal).toHaveTextContent(message)
    expect(screen.getByRole('dialog', { name: /delete this mill/ })).toContainElement(refusal)
  })

  it('shows the current values when the mill changed before the delete', async () => {
    vi.mocked(deleteMill).mockRejectedValue(
      new ApiError(409, 'Mill 100 was changed by BJONES after you opened it.'),
    )
    await renderPage()
    await searchAll()
    vi.mocked(getMills).mockResolvedValue([changedElsewhere, millB])
    openDeleteDialog('Alpha Mill')
    confirmDelete()

    expect(
      await screen.findByText('Mill 100 was changed by BJONES after you opened it.'),
    ).toBeInTheDocument()
    expect(screen.getByText('Unable to delete mill')).toBeInTheDocument()
    expect(await within(table()).findByText('Changed Elsewhere')).toBeInTheDocument()
    expect(screen.queryByRole('dialog', { name: /delete this mill/ })).not.toBeInTheDocument()
    expect(screen.queryByText('Mill 100 deleted')).not.toBeInTheDocument()
  })

  it('exports the table', async () => {
    await renderPage()
    await searchAll()

    exportAs('CSV')
    await expectSuccess('Mill table exported to CSV')
    expect(exportMills).toHaveBeenCalledWith('csv')
  })

  it('reports a failed export until it is dismissed or the user moves on', async () => {
    vi.mocked(exportMills).mockRejectedValue(new Error('boom'))
    await renderPage()
    await searchAll()

    exportAs('PDF')
    expect(await screen.findByText('Failed to export the mill table as PDF.')).toBeInTheDocument()
    expect(screen.getByText('Unable to export')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'close notification' }))
    expect(screen.queryByText('Unable to export')).not.toBeInTheDocument()

    exportAs('PDF')
    await screen.findByText('Unable to export')
    openAddPanel()
    expect(screen.queryByText('Unable to export')).not.toBeInTheDocument()
  })

  it('offers no changes to approvers', async () => {
    await renderPage(
      authValue({ status: 'signed-in', user: approver, hasAnyRole: true, isAdmin: false }),
    )

    expect(screen.queryByRole('button', { name: 'Add mill' })).not.toBeInTheDocument()
    await searchAll()
    expect(
      within(table()).queryByRole('button', { name: /^(Edit|Delete)/ }),
    ).not.toBeInTheDocument()
  })
})
