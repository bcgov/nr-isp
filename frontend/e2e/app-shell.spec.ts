import type { Locator, Page } from '@playwright/test'
import { clientSubmitter, MockSso, staffApprover, type Persona } from './support/mock-sso'
import { expect, test } from './support/test'

const PHONE = { width: 390, height: 844 }
const TABLET = { width: 820, height: 1000 }

const logIn = async (page: Page, provider: 'IDIR' | 'Business BCeID', path = '/') => {
  await page.goto(path)
  await page.getByRole('button', { name: `Log in with ${provider}`, exact: true }).click()
  await expect(page.getByRole('banner')).toBeVisible()
}

const logInAs = async (page: Page, persona: Persona, path?: string) => {
  await MockSso.install(page, persona)
  await logIn(page, persona === clientSubmitter ? 'Business BCeID' : 'IDIR', path)
}

const sideNavigation = (page: Page) => page.getByRole('navigation', { name: 'Side navigation' })
const profileButton = (page: Page) => page.getByRole('button', { name: 'My profile' })
const profilePanel = (page: Page) => page.getByRole('region', { name: 'My profile' })

const boxOf = async (locator: Locator) => {
  const box = await locator.boundingBox()
  if (!box) throw new Error('The element is not on the page')
  return box
}

const expectBeside = async (page: Page) => {
  const navigation = await boxOf(sideNavigation(page))
  const content = await boxOf(page.getByRole('main'))
  expect(content.x).toBeGreaterThanOrEqual(navigation.x + navigation.width)
}

/** WCAG contrast between an element's text and the header behind it. */
const contrastWithHeader = (text: Locator) =>
  text.evaluate((element) => {
    const luminance = (color: string) => {
      const [red, green, blue] = (color.match(/[\d.]+/g) ?? []).slice(0, 3).map((channel) => {
        const value = Number(channel) / 255
        return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4
      })
      return 0.2126 * red + 0.7152 * green + 0.0722 * blue
    }
    const header = element.closest('header') as HTMLElement
    const [lighter, darker] = [
      luminance(getComputedStyle(element).color),
      luminance(getComputedStyle(header).backgroundColor),
    ].sort((first, second) => second - first)
    return (lighter + 0.05) / (darker + 0.05)
  })

test.describe('app shell', () => {
  test('staff see who they are in the profile panel', async ({ page }) => {
    await logInAs(page, staffApprover)
    await expect(profilePanel(page)).toHaveCount(0)

    await profileButton(page).click()

    const panel = profilePanel(page)
    await expect(panel.getByText('Smith, Jane')).toBeVisible()
    await expect(panel.getByText('Role: Approver')).toBeVisible()
    await expect(panel.getByText('Logged in with IDIR as JSMITH')).toBeVisible()
  })

  test('logging out from the profile panel ends the session at SSO and in other tabs', async ({
    context,
  }) => {
    const sso = await MockSso.install(context, staffApprover)
    const tab = await context.newPage()
    const otherTab = await context.newPage()
    await logIn(tab, 'IDIR')
    await logIn(otherTab, 'IDIR')

    await profileButton(tab).click()
    await profilePanel(tab).getByRole('button', { name: 'Log out' }).click()

    for (const signedOutTab of [tab, otherTab]) {
      await expect(
        signedOutTab.getByRole('button', { name: 'Log in with IDIR', exact: true }),
      ).toBeVisible()
      await expect(signedOutTab.getByText('Smith, Jane')).toHaveCount(0)
    }
    expect(sso.siteMinderLogoffUrls).toHaveLength(1)
    expect(sso.keycloakLogoutUrls).toHaveLength(1)
  })

  test('a submitter has a profile panel and no staff pages, on a wide screen and a phone', async ({
    page,
  }) => {
    await logInAs(page, clientSubmitter)

    for (const viewport of [{ width: 1280, height: 720 }, PHONE]) {
      await page.setViewportSize(viewport)
      for (const staffLink of ['Search', 'Inbox', 'Sales summary', 'Mill names']) {
        await expect(page.getByRole('link', { name: staffLink })).toHaveCount(0)
      }

      await profileButton(page).click()
      const panel = profilePanel(page)
      await expect(panel.getByText('Clerk, One')).toBeVisible()
      await expect(panel.getByText('Role: Submitter')).toBeVisible()
      await expect(panel.getByText('Logged in with Business BCeID as CLERK1')).toBeVisible()
      await panel.getByRole('button', { name: 'Close profile' }).click()
      await expect(panel).toHaveCount(0)
    }
  })

  test('the profile panel works from the keyboard', async ({ page }) => {
    await logInAs(page, staffApprover)
    await profileButton(page).focus()
    await page.keyboard.press('Enter')
    const panel = profilePanel(page)
    await expect(panel).toBeVisible()

    for (const control of [
      panel.getByRole('button', { name: 'Close profile' }),
      panel.getByRole('switch', { name: 'Dark theme' }),
      panel.getByRole('button', { name: 'Log out' }),
    ]) {
      await page.keyboard.press('Tab')
      await expect(control).toBeFocused()
    }
    await page.keyboard.press('Escape')
    await expect(panel).toHaveCount(0)
    await expect(profileButton(page)).toBeFocused()

    // Tabbing past the last control leaves the panel rather than reaching the page dimmed behind it.
    await page.keyboard.press('Enter')
    await panel.getByRole('button', { name: 'Log out' }).focus()
    await page.keyboard.press('Tab')
    await expect(panel).toHaveCount(0)
    await expect(sideNavigation(page).getByRole('link', { name: 'Search' })).toBeFocused()
  })

  test('the theme switch changes the theme, and the next visit keeps it', async ({ page }) => {
    await logInAs(page, staffApprover)
    const userName = page.getByRole('banner').getByText('Smith, Jane')
    expect(await contrastWithHeader(userName)).toBeGreaterThan(4.5)

    await profileButton(page).click()
    await profilePanel(page).getByText('Dark theme').click()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'g100')

    await page.reload()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'g100')
    expect(await contrastWithHeader(userName)).toBeGreaterThan(4.5)

    await profileButton(page).click()
    await expect(profilePanel(page).getByRole('switch', { name: 'Dark theme' })).toBeChecked()
    await profilePanel(page).getByText('Dark theme').click()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'white')
  })

  test('on a wide screen the menu sits beside the page and stays closed once closed', async ({
    page,
  }) => {
    await logInAs(page, staffApprover)
    await expect(sideNavigation(page)).toBeVisible()
    await expectBeside(page)

    await page.getByRole('button', { name: 'Close menu' }).click()
    await expect(sideNavigation(page)).toHaveCount(0)
    expect((await boxOf(page.getByRole('main'))).x).toBe(0)

    await page.reload()
    await expect(page.getByRole('button', { name: 'Open menu' })).toBeVisible()
    await expect(sideNavigation(page)).toHaveCount(0)
  })

  test('the keyboard reaches the whole header before the menu and the page', async ({ page }) => {
    await logInAs(page, staffApprover)
    await page.getByRole('button', { name: 'Close menu' }).focus()

    for (const control of [
      page.getByRole('link', { name: /Interior Selling Price Application/ }),
      page.getByRole('button', { name: 'Log out' }),
      profileButton(page),
      sideNavigation(page).getByRole('link', { name: 'Search' }),
    ]) {
      await page.keyboard.press('Tab')
      await expect(control).toBeFocused()
    }
  })

  test('on a phone the menu starts closed and opens above the page', async ({ page }) => {
    await page.setViewportSize(PHONE)
    await logInAs(page, staffApprover, '/r13-report')
    await expect(page.getByRole('heading', { level: 1, name: 'R13 - Ad hoc' })).toBeVisible()
    await expect(sideNavigation(page)).toHaveCount(0)

    await page.getByRole('button', { name: 'Open menu' }).click()
    const navigation = await boxOf(sideNavigation(page))
    const content = await boxOf(page.getByRole('main'))
    expect(content.y).toBeGreaterThanOrEqual(navigation.y + navigation.height)
    const pageWidth = await page.evaluate(() => document.documentElement.scrollWidth)
    expect(pageWidth).toBe(PHONE.width)

    // A page that requests nothing, so no message of its own takes the focus.
    await sideNavigation(page).getByRole('link', { name: 'Sales summary', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Sales summary' })).toBeInViewport()
    await expect(sideNavigation(page)).toHaveCount(0)
    await expect(page.getByRole('main')).toBeFocused()
  })

  test('on a phone the menu opens in view from further down a page', async ({ page }) => {
    await page.setViewportSize(PHONE)
    await logInAs(page, staffApprover)
    await page.getByRole('main').evaluate((content) => (content.style.minHeight = '3000px'))
    await page.mouse.wheel(0, 1500)
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(1000)

    await page.getByRole('button', { name: 'Open menu' }).click()
    await expect(sideNavigation(page).getByRole('link', { name: 'Search' })).toBeInViewport()

    await sideNavigation(page).getByRole('link', { name: 'Search' }).focus()
    await page.keyboard.press('Escape')
    await expect(sideNavigation(page)).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Open menu' })).toBeFocused()
  })

  test('on a tablet the menu starts closed and opens beside the page', async ({ page }) => {
    await page.setViewportSize(TABLET)
    await logInAs(page, staffApprover)
    await expect(sideNavigation(page)).toHaveCount(0)
    await page.getByRole('main').evaluate((content) => (content.style.minHeight = '3000px'))
    await page.mouse.wheel(0, 500)
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(500)

    await page.getByRole('button', { name: 'Open menu' }).click()

    await expect(sideNavigation(page).getByRole('link', { name: 'Search' })).toBeInViewport()
    await expectBeside(page)
    // The page keeps its place, because the menu did not move it.
    expect(await page.evaluate(() => window.scrollY)).toBe(500)
  })

  test('the browser tab is named after the page', async ({ page }) => {
    await page.goto('/')
    await expect(page).toHaveTitle('Log in - ISP')
    await logInAs(page, staffApprover)
    await expect(page).toHaveTitle('Home - ISP')

    await sideNavigation(page).getByRole('link', { name: 'Inbox' }).click()
    await expect(page).toHaveTitle('Inbox - ISP')
    await page.goBack()
    await expect(page).toHaveTitle('Home - ISP')
  })
})
