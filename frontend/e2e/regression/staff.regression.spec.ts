import { expect, test, type BrowserContext, type Page, type Response } from '@playwright/test'
import type { ResultPage, SearchSubmission } from '../../src/interfaces/SubmissionList'
import { NAVIGATION_ITEMS } from '../../src/routes/navigation'
import { guardApiCalls, type ApiCalls } from './api-guard'
import {
  REGRESSION_BASE_URL,
  hasIdirCredentials,
  sideNavigation,
  signInWithIdir,
} from './idir-login'

// Read-only: these tests open pages, list and search, and never change anything on TEST.
// Test names are printed in public CI logs, so they carry no business data.

/** Opens a page the way staff do, from the side navigation. */
const openFromMenu = async (page: Page, label: string): Promise<void> => {
  await sideNavigation(page).getByRole('link', { name: label, exact: true }).click()
  await expect(page).toHaveTitle(`${label} - ISP`)
  await expect(page.getByRole('heading', { level: 1 })).toBeVisible()
  // What the app shows in place of a page that cannot load has a heading too.
  await expect(
    page.getByRole('heading', { level: 1, name: 'This page could not be shown' }),
  ).toHaveCount(0)
}

/** Does something and returns the API's answer to the request it causes. */
const apiResponseTo = async (
  page: Page,
  apiPath: string,
  action: () => Promise<void>,
): Promise<Response> => {
  const [response] = await Promise.all([
    page.waitForResponse((answer) => new URL(answer.url()).pathname === apiPath),
    action(),
  ])
  return response
}

const pressSearch = (page: Page): Promise<void> =>
  page.getByRole('main').getByRole('button', { name: 'Search', exact: true }).click()

test.describe('TEST IDIR staff regression', () => {
  test.skip(!hasIdirCredentials(), 'E2E_IDIR_USER and E2E_IDIR_PASSWORD are not set.')

  let context: BrowserContext | undefined
  let sharedPage: Page
  let apiCalls: ApiCalls

  // One browser session for the file, so the shared account signs in once. Each test signs in if it
  // has to, so a failed sign-in fails its own test and the rest still run.
  const signedInPage = async (): Promise<Page> => {
    await signInWithIdir(sharedPage)
    return sharedPage
  }

  test.beforeAll(async ({ browser }) => {
    context = await browser.newContext({
      // Wide enough for the side navigation to start open.
      viewport: { width: 1280, height: 900 },
      serviceWorkers: 'block',
    })
    apiCalls = await guardApiCalls(context, REGRESSION_BASE_URL)
    sharedPage = await context.newPage()
  })

  // The lists are never cleared, so a call that comes between two tests fails the next one. A failure
  // is not reported twice, because Playwright starts a new worker, with new lists, after it.
  test.afterEach(async () => {
    // A page can render before all its requests are answered. Those answers belong to this test, not
    // the next one.
    await expect
      .poll(() => apiCalls.pending.size, { message: 'ISP API call failed to finish' })
      .toBe(0)
    expect(apiCalls.failures, 'ISP API call failed').toEqual([])
    expect(apiCalls.blockedWrites, 'ISP API write was blocked').toEqual([])
  })

  test.afterAll(async () => {
    await context?.close()
  })

  test('signs in with IDIR as an ISP approver', async () => {
    const page = await signedInPage()

    await page.getByRole('button', { name: 'My profile' }).click()
    await expect(
      page.getByRole('region', { name: 'My profile' }).getByText('Role: Approver', { exact: true }),
      'The regression IDIR must hold ISP_APPROVER and no other role',
    ).toBeVisible()
    await page.keyboard.press('Escape')
  })

  test('opens every page in the staff menu', async () => {
    const page = await signedInPage()

    for (const { label } of NAVIGATION_ITEMS) await openFromMenu(page, label)
  })

  test('lists mills', async () => {
    const page = await signedInPage()
    await openFromMenu(page, 'Mill names')

    // Search filters the mills the page has loaded, so it finds none until they have arrived.
    await expect(async () => {
      await pressSearch(page)
      // The row that says there are no results is a single cell.
      await expect(page.locator('tbody td:nth-child(2)').first()).toBeVisible({ timeout: 1_000 })
    }).toPass({ timeout: 30_000 })
  })

  test('loads the Inbox and searches it', async () => {
    const page = await signedInPage()
    const loaded = await apiResponseTo(page, '/api/isp-inbox', () => openFromMenu(page, 'Inbox'))
    expect(loaded.status()).toBe(200)

    const searched = await apiResponseTo(page, '/api/isp-inbox', () => pressSearch(page))
    expect(searched.status()).toBe(200)
    // Nothing may be waiting for staff, so any count will do.
    await expect(page.getByRole('region', { name: 'ISP Inbox results' })).toContainText(
      /\d results? found/,
    )
  })

  test('searches for approved reports', async () => {
    const page = await signedInPage()
    await openFromMenu(page, 'Search')
    await page.getByRole('combobox', { name: 'Report status' }).click()
    await page.getByRole('option', { name: /^APP - / }).click()

    const searched = await apiResponseTo(page, '/api/isp-search', () => pressSearch(page))
    expect(searched.status()).toBe(200)
    const { content: reports } = (await searched.json()) as ResultPage<SearchSubmission>
    // Fails if the search ignored the chosen status, or found nothing.
    expect([...new Set(reports.map((report) => report.millReportStatusCode))]).toEqual(['APP'])
    await expect(page.getByRole('link', { name: /^Details of submission/ }).first()).toBeVisible()
  })
})
