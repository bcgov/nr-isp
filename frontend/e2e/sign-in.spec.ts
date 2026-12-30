import type { Page } from '@playwright/test'
import { bceidWithoutGrant, clientSubmitter, MockSso, staffApprover } from './support/mock-sso'
import { expect, test } from './support/test'

const logIn = (page: Page, provider: 'IDIR' | 'Business BCeID') =>
  page.getByRole('button', { name: `Log in with ${provider}`, exact: true }).click()

const openProfile = (page: Page) => page.getByRole('button', { name: 'My profile' }).click()

const logOut = async (page: Page) => {
  await openProfile(page)
  await page.getByRole('button', { name: 'Log out' }).click()
}

const sideNavigation = (page: Page) => page.getByRole('navigation', { name: 'Side navigation' })

const tabStorage = (page: Page) => page.evaluate(() => JSON.stringify({ ...window.sessionStorage }))

const expectLanding = async (page: Page) => {
  await expect(page.getByRole('button', { name: 'Log in with IDIR', exact: true })).toBeVisible()
  await expect(
    page.getByRole('button', { name: 'Log in with Business BCeID', exact: true }),
  ).toBeVisible()
}

test.describe('sign-in and sign-out with mocked SSO', () => {
  // Also runs against deployed sites, which bring their own SSO settings, security headers and WAF.
  test('IDIR sign-in returns to the page asked for', { tag: '@smoke' }, async ({ page }) => {
    const sso = await MockSso.install(page, staffApprover)

    await page.goto('/sales-summary/42?tab=lumber#lines')
    await logIn(page, 'IDIR')

    await expect(page.getByRole('heading', { level: 1, name: 'Sales summary' })).toBeVisible()
    await expect(page).toHaveURL(/\/sales-summary\/42\?tab=lumber#lines$/)
    await expect(sideNavigation(page)).toBeVisible()
    await openProfile(page)
    await expect(page.getByText('Smith, Jane')).toBeVisible()
    expect(sso.authorizeUrls).toHaveLength(1)
    expect(sso.authorizeUrls[0].searchParams.get('kc_idp_hint')).toMatch(/^(azure)?idir$/)
    expect(sso.authorizeUrls[0].searchParams.get('code_challenge_method')).toBe('S256')
  })

  test('a submitter sees their clients and none of the staff pages or actions', async ({
    page,
  }) => {
    const sso = await MockSso.install(page, clientSubmitter)

    // A staff deep link is kept through sign-in, then refused in favour of the submitter's home.
    await page.goto('/mills')
    await logIn(page, 'Business BCeID')

    await expect(page.getByRole('heading', { level: 1, name: 'Welcome, Clerk, One' })).toBeVisible()
    await expect(page).toHaveURL(/\/$/)
    await expect(page.getByText('00012345')).toBeVisible()
    await expect(page.getByText('00067890')).toBeVisible()
    await expect(sideNavigation(page).getByRole('link')).toHaveText(['Upload mill reports'])
    for (const staffLink of ['Search', 'Inbox', 'Sales summary', 'Mill names', 'R13 - Ad hoc']) {
      await expect(page.getByRole('link', { name: staffLink })).toHaveCount(0)
    }
    expect(sso.authorizeUrls[0].searchParams.get('kc_idp_hint')).toBe('bceidbusiness')

    // Typing a staff address while signed in loads nothing from the staff API either.
    await page.goto('/isp-inbox')
    await expect(page.getByText('00012345')).toBeVisible()
    await expect(page).toHaveURL(/\/$/)
    const apiPaths = sso.apiRequests.map((request) => request.path)
    expect(apiPaths.every((path) => path === '/api/session/me')).toBe(true)
  })

  test('a Business BCeID user without a client grant reaches only the no-access page', async ({
    page,
  }) => {
    await MockSso.install(page, bceidWithoutGrant)

    await page.goto('/')
    await logIn(page, 'Business BCeID')

    await expect(page.getByRole('heading', { level: 1, name: 'No ISP access' })).toBeVisible()
    await expect(page.getByText(/Business BCeID account is not authorized/)).toBeVisible()
    await expect(page.getByText(/logged in as NOGRANT/)).toBeVisible()
    await expect(page.getByRole('navigation')).toHaveCount(0)
    await expect(page.getByRole('link')).toHaveCount(0)
  })

  test('logging out ends SiteMinder and SSO and leaves nothing of the user behind', async ({
    page,
  }) => {
    const sso = await MockSso.install(page, staffApprover)
    await page.goto('/')
    await logIn(page, 'IDIR')
    await expect(page.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeVisible()

    await logOut(page)

    await expectLanding(page)
    await expect(page.getByText('Smith, Jane')).toHaveCount(0)
    await expect(page.getByText("You've been logged out")).toHaveCount(0)
    expect(sso.siteMinderLogoffUrls).toHaveLength(1)
    expect(sso.siteMinderLogoffUrls[0].searchParams.get('retnow')).toBe('1')
    expect(sso.keycloakLogoutUrls).toHaveLength(1)
    const siteMinderReturnUrl = new URL(
      sso.siteMinderLogoffUrls[0].searchParams.get('returl') ?? '',
    )
    expect(siteMinderReturnUrl.href).toBe(sso.keycloakLogoutUrls[0].href)
    expect(sso.keycloakLogoutUrls[0].searchParams.get('id_token_hint')).toBeTruthy()
    expect(await tabStorage(page)).not.toContain(staffApprover.subject)

    // Going back to the signed-in page shows the landing page, not the previous user's screen.
    await page.goBack()
    await expectLanding(page)
    await expect(page.getByText('Smith, Jane')).toHaveCount(0)
  })

  test('logging in as someone else shows only the new user', async ({ page }) => {
    const sso = await MockSso.install(page, staffApprover)
    await page.goto('/')
    await logIn(page, 'IDIR')
    await expect(page.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeVisible()
    await logOut(page)
    await expectLanding(page)

    sso.nextPersona = clientSubmitter
    await logIn(page, 'Business BCeID')

    await expect(page.getByRole('heading', { name: 'Welcome, Clerk, One' })).toBeVisible()
    await expect(page.getByText('00012345')).toBeVisible()
    await expect(page.getByText('Smith, Jane')).toHaveCount(0)
    await expect(sideNavigation(page).getByRole('link')).toHaveText(['Upload mill reports'])
    expect(await tabStorage(page)).not.toContain(staffApprover.subject)
    const lastSessionRequest = sso.apiRequests.findLast(
      (request) => request.path === '/api/session/me',
    )
    expect(sso.personaFor(lastSessionRequest?.authorization)).toBe(clientSubmitter)
  })

  for (const timeAway of ['00:00', '06:00']) {
    test(`a tab that was away for ${timeAway} during a sign-out forgets the user`, async ({
      context,
    }) => {
      await context.clock.install()
      const sso = await MockSso.install(context, staffApprover)
      const firstTab = await context.newPage()
      const awayTab = await context.newPage()
      for (const tab of [firstTab, awayTab]) {
        await tab.goto('/')
        await logIn(tab, 'IDIR')
        await expect(tab.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeVisible()
      }
      await awayTab.goto('about:blank')
      await logOut(firstTab)
      await expectLanding(firstTab)
      // Tokens last five minutes, so the away tab returns with a working one, then an expired one.
      await context.clock.fastForward(timeAway)
      sso.nextPersona = clientSubmitter
      await logIn(firstTab, 'Business BCeID')
      await expect(firstTab.getByRole('heading', { name: 'Welcome, Clerk, One' })).toBeVisible()
      const apiRequestsBeforeReturn = sso.apiRequests.length

      await awayTab.goto('/')

      await expectLanding(awayTab)
      await expect(awayTab.getByText('Smith, Jane')).toHaveCount(0)
      expect(await tabStorage(awayTab)).not.toContain(staffApprover.subject)
      expect(sso.apiRequests).toHaveLength(apiRequestsBeforeReturn)
      // The submitter's own SSO session and tab are left alone.
      expect(sso.keycloakLogoutUrls).toHaveLength(1)
      await firstTab.reload()
      await expect(firstTab.getByRole('heading', { name: 'Welcome, Clerk, One' })).toBeVisible()
    })
  }

  test('a tab whose own session lapsed leaves the other tab signed in', async ({ context }) => {
    await context.clock.install()
    const sso = await MockSso.install(context, staffApprover)
    const unusedTab = await context.newPage()
    const activeTab = await context.newPage()
    for (const tab of [unusedTab, activeTab]) {
      await tab.goto('/')
      await logIn(tab, 'IDIR')
      await expect(tab.getByText('Available')).toBeVisible()
    }
    await unusedTab.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(unusedTab.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()

    // The active tab signed in last. SSO now refuses the unused tab's refresh token.
    sso.rejectRefresh = true
    await context.clock.fastForward('05:00')
    await unusedTab.getByRole('link', { name: /Interior Selling Price Application/ }).click()

    await expect(unusedTab.getByText("You've been logged out")).toBeVisible()
    await expectLanding(unusedTab)
    expect(await tabStorage(unusedTab)).not.toContain(staffApprover.subject)
    expect(sso.siteMinderLogoffUrls).toHaveLength(0)
    expect(sso.keycloakLogoutUrls).toHaveLength(0)

    // The active tab was not reloaded or signed out, and renews its own tokens as usual.
    sso.rejectRefresh = false
    await expect(activeTab.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeVisible()
    await activeTab.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(activeTab.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()
    await activeTab.getByRole('link', { name: /Interior Selling Price Application/ }).click()
    await expect(activeTab.getByText('Available')).toBeVisible()
    expect(sso.personaFor(sso.apiRequests.at(-1)?.authorization)).toBe(staffApprover)
  })

  test('an expiring token is refreshed before the next API request', async ({ page }) => {
    await page.clock.install()
    const sso = await MockSso.install(page, staffApprover)
    await page.goto('/')
    await logIn(page, 'IDIR')
    await expect(page.getByText('Available')).toBeVisible()
    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()

    await page.clock.fastForward('05:00')
    await page.getByRole('link', { name: /Interior Selling Price Application/ }).click()

    await expect(page.getByText('Available')).toBeVisible()
    expect(sso.tokenGrantTypes).toEqual(['authorization_code', 'refresh_token'])
    const statusRequests = sso.apiRequests.filter((request) => request.path === '/api/status')
    const lastAuthorization = statusRequests.at(-1)?.authorization
    expect(lastAuthorization).not.toBe(statusRequests[0].authorization)
    expect(sso.personaFor(lastAuthorization)).toBe(staffApprover)
  })

  test('a session SSO has ended signs the user out everywhere and says so', async ({ page }) => {
    await page.clock.install()
    const sso = await MockSso.install(page, staffApprover)
    await page.goto('/')
    await logIn(page, 'IDIR')
    await expect(page.getByText('Available')).toBeVisible()
    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()

    sso.rejectRefresh = true
    await page.clock.fastForward('05:00')
    await page.getByRole('link', { name: /Interior Selling Price Application/ }).click()

    await expect(page.getByText("You've been logged out")).toBeVisible()
    await expectLanding(page)
    await expect(page.getByText('Smith, Jane')).toHaveCount(0)
    expect(sso.siteMinderLogoffUrls).toHaveLength(1)
    expect(sso.keycloakLogoutUrls).toHaveLength(1)
    expect(await tabStorage(page)).not.toContain(staffApprover.subject)
  })
})
