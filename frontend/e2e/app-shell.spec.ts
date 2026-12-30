import type { Locator, Page } from '@playwright/test'
import { chooseFromMenu } from './regression/menu'
import { clientSubmitter, MockSso, staffApprover, type Persona } from './support/mock-sso'
import { MockSubmissionLists } from './support/mock-submission-lists'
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
const themeSwitch = (page: Page) => page.getByRole('switch', { name: 'Dark theme' })
const profileButton = (page: Page) => page.getByRole('button', { name: 'My profile' })
const profilePanel = (page: Page) => page.getByRole('region', { name: 'My profile' })

const boxOf = async (locator: Locator) => {
  const box = await locator.boundingBox()
  if (!box) throw new Error('The element is not on the page')
  return box
}

const OPEN_MENU_WIDTH = 256
const CLOSED_MENU_WIDTH = 48

/** The menu has this width once it has finished opening or closing, and the page starts beside it. */
const expectBeside = async (page: Page, menuWidth: number) => {
  await expect.poll(async () => (await boxOf(sideNavigation(page))).width).toBe(menuWidth)
  await expect.poll(async () => (await boxOf(page.getByRole('main'))).x).toBe(menuWidth)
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
    await expect(panel.getByText('IDIR: JSMITH')).toBeVisible()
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
      await expect(panel.getByText('BCeID: CLERK1')).toBeVisible()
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
    const systemName = page.getByRole('banner').getByText('Interior Selling Price Application')
    expect(await contrastWithHeader(systemName)).toBeGreaterThan(4.5)
    await expect(themeSwitch(page)).not.toBeChecked()

    await themeSwitch(page).click()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'g100')

    await page.reload()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'g100')
    await expect(themeSwitch(page)).toBeChecked()
    expect(await contrastWithHeader(systemName)).toBeGreaterThan(4.5)

    await themeSwitch(page).click()
    await expect(page.locator('html')).toHaveAttribute('data-carbon-theme', 'white')
  })

  test('the keyboard focus shows on the theme switch', async ({ page }) => {
    await logInAs(page, staffApprover)
    await page.getByRole('link', { name: /Interior Selling Price Application/ }).focus()
    await page.keyboard.press('Tab')
    await expect(themeSwitch(page)).toBeFocused()

    // The switch is nearly as white as its focus ring, which shows only on the blue around it.
    const ringOffset = await themeSwitch(page).evaluate((element) =>
      parseFloat(getComputedStyle(element).outlineOffset),
    )
    expect(ringOffset).toBeGreaterThan(0)
  })

  test('on a wide screen the menu closes to a rail of icons and stays closed', async ({ page }) => {
    await logInAs(page, staffApprover)
    await expectBeside(page, OPEN_MENU_WIDTH)

    await page.getByRole('button', { name: 'Close menu' }).click()
    await expectBeside(page, CLOSED_MENU_WIDTH)

    await page.reload()
    await expect(page.getByRole('button', { name: 'Open menu' })).toBeVisible()
    await expectBeside(page, CLOSED_MENU_WIDTH)

    const inbox = sideNavigation(page).getByRole('link', { name: 'Inbox' })
    await inbox.hover()
    await expect(page.getByRole('tooltip', { name: 'Inbox' })).toBeInViewport({ ratio: 1 })
    await inbox.click()
    await expect(page.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()
    await expectBeside(page, CLOSED_MENU_WIDTH)
  })

  test('a group in the rail opens the menu to show its pages', async ({ page }) => {
    await logInAs(page, staffApprover, '/r13-report')
    await page.getByRole('button', { name: 'Close menu' }).click()
    const reports = sideNavigation(page).getByRole('button', { name: 'Reports' })
    await expect(reports).toHaveAttribute('aria-current', 'true')
    await expect(sideNavigation(page).getByRole('link', { name: 'R13 - Ad hoc' })).toBeHidden()

    await reports.focus()
    await expect(reports).toHaveAccessibleDescription('Reports: R13 - Ad hoc')

    await reports.click()

    await expectBeside(page, OPEN_MENU_WIDTH)
    await expect(sideNavigation(page).getByRole('link', { name: 'R13 - Ad hoc' })).toHaveAttribute(
      'aria-current',
      'page',
    )
  })

  test('the keyboard reaches the whole header before the menu and the page', async ({ page }) => {
    await logInAs(page, staffApprover)
    await page.getByRole('button', { name: 'Close menu' }).focus()

    for (const control of [
      page.getByRole('link', { name: /Interior Selling Price Application/ }),
      themeSwitch(page),
      profileButton(page),
      sideNavigation(page).getByRole('link', { name: 'Search' }),
    ]) {
      await page.keyboard.press('Tab')
      await expect(control).toBeFocused()
    }
  })

  test('on a phone the menu starts as a rail and opens over the page', async ({ page }) => {
    await page.setViewportSize(PHONE)
    await logInAs(page, staffApprover, '/r13-report')
    await expect(page.getByRole('heading', { level: 1, name: 'R13 - Ad hoc' })).toBeVisible()
    await expectBeside(page, CLOSED_MENU_WIDTH)

    await page.getByRole('button', { name: 'Open menu' }).click()
    await expect.poll(async () => (await boxOf(sideNavigation(page))).width).toBe(OPEN_MENU_WIDTH)
    // The page keeps its place under the menu.
    expect((await boxOf(page.getByRole('main'))).x).toBe(CLOSED_MENU_WIDTH)
    const pageWidth = await page.evaluate(() => document.documentElement.scrollWidth)
    expect(pageWidth).toBe(PHONE.width)

    // A click beside the open menu closes it rather than using the page.
    await page.mouse.click(PHONE.width - 20, 400)
    await expectBeside(page, CLOSED_MENU_WIDTH)

    await page.getByRole('button', { name: 'Open menu' }).click()
    // A page that requests nothing, so no message of its own takes the focus.
    await chooseFromMenu(sideNavigation(page), 'R10 - Mill table audit')
    await expect(
      page.getByRole('heading', { level: 1, name: 'R10 - Mill table audit' }),
    ).toBeInViewport()
    await expectBeside(page, CLOSED_MENU_WIDTH)
    await expect(page.getByRole('main')).toBeFocused()
  })

  test('on a phone, tabbing past the open menu closes it and reaches the page', async ({
    page,
  }) => {
    await page.setViewportSize(PHONE)
    await MockSubmissionLists.install(page)
    await logInAs(page, staffApprover, '/isp-search')
    await expect(page.getByRole('heading', { level: 1, name: 'ISP Search' })).toBeVisible()
    await page.getByRole('button', { name: 'Open menu' }).click()

    await sideNavigation(page).getByRole('button', { name: 'Reports' }).focus()
    await expect.poll(async () => (await boxOf(sideNavigation(page))).width).toBe(OPEN_MENU_WIDTH)
    await page.keyboard.press('Tab')

    await expect(page.getByRole('main').locator(':focus')).toBeInViewport()
    await expectBeside(page, CLOSED_MENU_WIDTH)
  })

  test('on a phone the menu works from further down a page, which opens the next at its top', async ({
    page,
  }) => {
    await page.setViewportSize(PHONE)
    await logInAs(page, staffApprover)
    await page.getByRole('main').evaluate((content) => (content.style.minHeight = '3000px'))
    await page.mouse.move(200, 400)
    await page.mouse.wheel(0, 1500)
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBeGreaterThan(1000)

    await page.getByRole('button', { name: 'Open menu' }).click()
    await expect(sideNavigation(page).getByRole('link', { name: 'Search' })).toBeInViewport()

    await sideNavigation(page).getByRole('link', { name: 'Search' }).focus()
    await page.keyboard.press('Escape')
    await expectBeside(page, CLOSED_MENU_WIDTH)
    await expect(page.getByRole('button', { name: 'Open menu' })).toBeFocused()

    await sideNavigation(page).getByRole('link', { name: 'Sales summary' }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Sales summary' })).toBeInViewport()
  })

  test('on a tablet the menu opens and closes beside the page', async ({ page }) => {
    await page.setViewportSize(TABLET)
    await logInAs(page, staffApprover)
    await expectBeside(page, OPEN_MENU_WIDTH)

    await page.getByRole('button', { name: 'Close menu' }).click()
    await expectBeside(page, CLOSED_MENU_WIDTH)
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
