import type { Page } from '@playwright/test'
import { MockSso, staffApprover } from './support/mock-sso'
import { MockSubmissionLists } from './support/mock-submission-lists'
import { expect, test } from './support/test'

const INBOX = {
  path: '/isp-inbox',
  heading: 'ISP Inbox',
  statusLabel: 'Submission status',
  statusParameter: 'submissionStatusCode',
  statusOption: 'INB - Inbox',
  statusCode: 'INB',
  tag: 'Inbox',
  matchingCount: 130,
}

const SEARCH = {
  path: '/isp-search',
  heading: 'ISP Search',
  statusLabel: 'Report status',
  statusParameter: 'millReportStatusCode',
  statusOption: 'APP - Approved',
  statusCode: 'APP',
  tag: 'Approved',
  matchingCount: 33,
}

const openList = async (
  page: Page,
  { path, heading }: typeof INBOX,
  { listFailure = null }: Partial<Pick<MockSubmissionLists, 'listFailure'>> = {},
) => {
  await MockSso.install(page, staffApprover)
  const lists = await MockSubmissionLists.install(page)
  lists.listFailure = listFailure
  await page.goto(path)
  await page.getByRole('button', { name: 'Log in with IDIR', exact: true }).click()
  await expect(page.getByRole('heading', { level: 1, name: heading })).toBeVisible()
  return lists
}

const results = (page: Page, { heading }: typeof INBOX) =>
  page.getByRole('region', { name: `${heading} results` })
const dataRows = (page: Page) => page.locator('tbody').getByRole('row')
const searchButton = (page: Page) => page.getByRole('button', { name: 'Search', exact: true })
const clearButton = (page: Page) => page.getByRole('button', { name: 'Clear filters' })
const columnHeader = (page: Page, name: string) =>
  page.getByRole('columnheader').filter({ has: page.getByText(name, { exact: true }) })

const chooseOption = async (page: Page, field: string, option: string) => {
  await page.getByRole('combobox', { name: field }).click()
  await page.getByRole('option', { name: option, exact: true }).click()
}

const searchFromMonth = async (page: Page, month: string, year: string) => {
  const from = page.getByRole('group', { name: 'Report month from' })
  await from.getByRole('combobox', { name: 'Month' }).click()
  await from.getByRole('option', { name: month, exact: true }).click()
  await from.getByRole('textbox', { name: 'Year' }).fill(year)
  await searchButton(page).click()
}

const lastOf = <T>(items: T[]): T => items[items.length - 1]

test.describe('staff lists with a mocked API', () => {
  for (const list of [INBOX, SEARCH]) {
    test.describe(list.heading, () => {
      test('filters by status, then clears', async ({ page }) => {
        const lists = await openList(page, list)
        await clearButton(page).click()
        await expect(page.getByText('Your search results will appear here.')).toBeVisible()

        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()

        await expect(results(page, list)).toContainText(`${list.matchingCount} results found`)
        expect(lastOf(lists.listRequests).get(list.statusParameter)).toBe(list.statusCode)
        await expect(dataRows(page).first()).toContainText(list.tag)

        await clearButton(page).click()
        await expect(page.getByText('Your search results will appear here.')).toBeVisible()
        await expect(page.getByText(/results found/)).toHaveCount(0)
        await expect(page.getByRole('combobox', { name: list.statusLabel })).toContainText('All')
      })

      test('filters by mills, shown as tags that can be removed', async ({ page }) => {
        const lists = await openList(page, list)
        await clearButton(page).click()
        await page.getByRole('combobox', { name: 'Mill' }).fill('zeta')
        await page.getByRole('option', { name: '900 - Zeta Lumber' }).click()
        await page.getByRole('combobox', { name: 'Mill' }).fill('alpha')
        await page.getByRole('option', { name: '1001 - Alpha Sawmill' }).click()
        await page.keyboard.press('Escape')
        const tags = page.locator('.multiselect-tags-inline .cds--tag')
        await expect(tags).toHaveCount(2)

        await tags.filter({ hasText: '1001 - Alpha Sawmill' }).getByRole('button').click()
        await searchButton(page).click()

        await expect(results(page, list)).toContainText('43 results found')
        expect(lastOf(lists.listRequests).getAll('millIds')).toEqual(['150'])
      })

      test('sorts from the keyboard and keeps focus on the header', async ({ page }) => {
        const lists = await openList(page, list)
        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()
        await expect(dataRows(page).first()).toBeVisible()
        const millHeader = columnHeader(page, 'Mill')
        const sortByMill = millHeader.getByRole('button')

        await sortByMill.focus()
        await page.keyboard.press('Enter')
        await expect(millHeader).toHaveAttribute('aria-sort', 'ascending')
        await expect(dataRows(page).first()).toContainText('900 - Zeta Lumber')
        await expect(sortByMill).toBeFocused()

        await page.keyboard.press('Enter')
        await expect(millHeader).toHaveAttribute('aria-sort', 'descending')
        await expect(dataRows(page).first()).toContainText('1002 - Beta Mills (Interior) Ltd.')
        expect(lastOf(lists.listRequests).get('sort')).toBe('millNumber,desc')

        await page.keyboard.press('Enter')
        await expect(millHeader).toHaveAttribute('aria-sort', 'none')
      })

      test('pages through results and changes the page size', async ({ page }) => {
        const lists = await openList(page, list)
        await clearButton(page).click()
        await searchFromMonth(page, 'January', '2014')
        await expect(page.getByText('1 – 100 of 130 submissions')).toBeVisible()
        await expect(dataRows(page)).toHaveCount(100)

        await page.getByRole('button', { name: 'Next page' }).click()
        await expect(page.getByText('101 – 130 of 130 submissions')).toBeVisible()
        await expect(dataRows(page)).toHaveCount(30)
        expect(lastOf(lists.listRequests).get('page')).toBe('1')

        await page.getByRole('combobox', { name: 'Submissions per page:' }).selectOption('25')
        await expect(page.getByText('1 – 25 of 130 submissions')).toBeVisible()
        await expect(dataRows(page)).toHaveCount(25)
      })

      test('exports the filtered, sorted list from the keyboard', async ({ page }) => {
        const lists = await openList(page, list)
        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()
        await columnHeader(page, 'Contact name').getByRole('button').click()
        await expect(columnHeader(page, 'Contact name')).toHaveAttribute('aria-sort', 'ascending')
        await expect(dataRows(page).first()).toBeVisible()

        const exportTable = page.getByRole('button', { name: 'Export table' })
        await exportTable.focus()
        await page.keyboard.press('Enter')
        await expect(page.getByRole('menuitem', { name: 'Export as CSV' })).toBeFocused()
        await page.keyboard.press('Escape')
        await expect(exportTable).toBeFocused()
        await page.keyboard.press('Enter')
        await expect(page.getByRole('menuitem', { name: 'Export as CSV' })).toBeFocused()
        const downloadStarted = page.waitForEvent('download')
        await page.keyboard.press('Enter')

        expect((await downloadStarted).suggestedFilename()).toBe(
          `isp-${list.path.replace('/isp-', '')}.csv`,
        )
        const [request] = lists.exportRequests
        expect(request.pathname).toBe(`/api${list.path}/export/csv`)
        expect(request.searchParams.get(list.statusParameter)).toBe(list.statusCode)
        expect(request.searchParams.get('sort')).toBe('contactName,asc')
        await expect(page.getByText(`${list.heading} exported to CSV`)).toBeVisible()
      })

      test('says when nothing matches', async ({ page }) => {
        await openList(page, list)
        await clearButton(page).click()
        await searchFromMonth(page, 'January', '2030')

        await expect(results(page, list)).toContainText('0 results found')
        await expect(page.getByText('Try adjusting your search criteria.')).toBeVisible()
        await expect(page.getByRole('button', { name: 'Export table' })).toHaveCount(0)
      })

      test('explains a failed search, moves focus to the message and recovers', async ({
        page,
      }) => {
        const lists = await openList(page, list)
        await clearButton(page).click()
        await chooseOption(page, list.statusLabel, list.statusOption)
        lists.listFailure = { status: 500 }
        await searchButton(page).click()

        const failure = page.getByText('The list could not be loaded. (HTTP 500)')
        await expect(failure).toBeVisible()
        await expect(page.locator('.isp-page-notifications')).toBeFocused()
        await expect(page.getByText('Something went wrong')).toBeVisible()
        await expect(page.getByText(/results found/)).toHaveCount(0)

        lists.listFailure = null
        await searchButton(page).click()
        await expect(results(page, list)).toContainText(`${list.matchingCount} results found`)
        await expect(failure).toHaveCount(0)
      })

      test('shows the same search after a visit to a sales summary', async ({ page }) => {
        await openList(page, list)
        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()
        await columnHeader(page, 'Mill').getByRole('button').click()
        await expect(dataRows(page).first()).toContainText('900 - Zeta Lumber')

        await page
          .getByRole('link', { name: /^Details of submission/ })
          .first()
          .click()
        await expect(page).toHaveURL(/\/sales-summary\/\d+$/)
        await page.goBack()

        await expect(page.getByRole('combobox', { name: list.statusLabel })).toContainText(
          list.statusOption,
        )
        await expect(columnHeader(page, 'Mill')).toHaveAttribute('aria-sort', 'ascending')
        await expect(dataRows(page).first()).toContainText('900 - Zeta Lumber')
      })

      test('keeps the headers and count while the next rows load', async ({ page }) => {
        const lists = await openList(page, list)
        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()
        await expect(dataRows(page).first()).toBeVisible()
        lists.holdListRequests = true

        await columnHeader(page, 'Mill').getByRole('button').click()

        await expect(page.getByRole('table')).toHaveAttribute('aria-busy', 'true')
        await expect(dataRows(page)).toHaveCount(0)
        await expect(page.getByText(`${list.matchingCount} results found`)).toBeVisible()
        const exportTable = page.getByRole('button', { name: 'Export table' })
        await expect(exportTable).toHaveCount(0)
        await lists.releaseHeldRequests()
        await expect(dataRows(page).first()).toContainText('900 - Zeta Lumber')
        await expect(exportTable).toBeVisible()
      })

      test('moves to the first filter to correct', async ({ page }) => {
        const lists = await openList(page, list)
        // The Inbox searches as it opens, so that request has to be in before they are counted.
        if (list === INBOX) await expect(dataRows(page).first()).toBeVisible()
        const requestsOnOpening = lists.listRequests.length
        const from = page.getByRole('group', { name: 'Report month from' })
        await from.getByRole('textbox', { name: 'Year' }).fill('2024')
        await searchButton(page).click()

        await expect(from.getByText('Select a month for the entered year.')).toBeVisible()
        await expect(from.getByRole('combobox', { name: 'Month' })).toBeFocused()
        expect(lists.listRequests).toHaveLength(requestsOnOpening)
      })

      test('fits a phone, with the link to each submission in view', async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 })
        await openList(page, list)
        // The side navigation covers a narrow page while it is open.
        const closeMenu = page.getByRole('button', { name: 'Close menu' })
        if (await closeMenu.isVisible()) await closeMenu.click()
        await chooseOption(page, list.statusLabel, list.statusOption)
        await searchButton(page).click()

        const details = page.getByRole('link', { name: /^Details of submission/ }).first()
        await expect(details).toBeVisible()
        const { rightEdge, pageWidth, contentWidth } = await details.evaluate((link) => ({
          rightEdge: link.getBoundingClientRect().right,
          pageWidth: document.documentElement.clientWidth,
          contentWidth: document.documentElement.scrollWidth,
        }))
        expect(rightEdge).toBeLessThanOrEqual(pageWidth)
        expect(contentWidth).toBe(pageWidth)
      })
    })
  }

  test('the Inbox opens on submissions waiting for staff and shows where each came from', async ({
    page,
  }) => {
    const lists = await openList(page, INBOX)
    await expect(results(page, INBOX)).toContainText('130 results found')
    expect(lists.listRequests[0].get('submissionStatusCode')).toBe('INB')
    await expect(dataRows(page).nth(0)).toContainText('ESF')
    await expect(dataRows(page).nth(1)).toContainText('Direct upload')
    await expect(dataRows(page).nth(2)).toContainText('Staff entry')
  })

  test('the Inbox stays at the top of the page when it fails to load on opening', async ({
    page,
  }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await openList(page, INBOX, { listFailure: { status: 500 } })

    await expect(page.getByText('The list could not be loaded. (HTTP 500)')).toBeAttached()
    await expect(page.getByRole('heading', { level: 1, name: INBOX.heading })).toBeInViewport()
    await expect(page.locator('.isp-page-notifications')).not.toBeFocused()
  })

  test('the Inbox finds a rejection detached from its report by tracking number', async ({
    page,
  }) => {
    await openList(page, INBOX)
    await chooseOption(page, 'Submission status', 'REJ - Rejected')
    await page.getByRole('textbox', { name: 'Tracking No.' }).fill('779000')
    await page.keyboard.press('Enter')

    await expect(results(page, INBOX)).toContainText('1 result found')
    await expect(dataRows(page).getByRole('cell')).toHaveText([
      '99000',
      '—',
      '779000',
      'ESF',
      '—',
      '—',
      'Rejected',
      '—',
      'Ash Example',
      '—',
      '—',
      'Details',
    ])
  })

  test('a column sorted at the far right of a scrolled list stays in view', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 })
    await openList(page, SEARCH)
    await chooseOption(page, SEARCH.statusLabel, SEARCH.statusOption)
    await searchButton(page).click()
    await dataRows(page).first().hover()
    await page.mouse.wheel(5000, 0)
    const modifiedBy = columnHeader(page, 'Modified by')
    // The Sales summary column stays at the right edge, and the others scroll under it.
    const pixelsUnderSalesSummary = () =>
      modifiedBy.evaluate(
        (header) =>
          header.getBoundingClientRect().right -
          header.parentElement!.lastElementChild!.getBoundingClientRect().left,
      )
    await expect.poll(pixelsUnderSalesSummary).toBeLessThanOrEqual(1)

    await modifiedBy.getByRole('button').click()

    await expect(modifiedBy).toHaveAttribute('aria-sort', 'ascending')
    await expect(dataRows(page).first()).toBeVisible()
    expect(await pixelsUnderSalesSummary()).toBeLessThanOrEqual(1)
  })

  test('Search asks for a filter before it sends anything', async ({ page }) => {
    const lists = await openList(page, SEARCH)
    await searchButton(page).click()

    await expect(page.getByText('Choose at least one filter: mill, zone, status')).toBeVisible()
    expect(lists.listRequests).toHaveLength(0)
  })
})
