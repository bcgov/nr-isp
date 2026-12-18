import type { Page } from '@playwright/test'

const ISSUER = 'https://sso.example.test/auth/realms/standard'
const CLIENT_ID = 'staff-lists-test'

const SESSION_USER = {
  username: 'JSMITH',
  displayName: 'Smith, Jane',
  email: 'jane.smith@example.com',
  identityProvider: 'azureidir',
  roles: ['ISP_APPROVER'],
  clientNumbers: [],
}

/**
 * Opens the app already signed in as an approver. The page gets its own sign-in settings, so the
 * stored tokens match them whichever environment the tests run against, and SSO is never called.
 */
export const signInAsApprover = async (page: Page): Promise<void> => {
  await page.route(
    (url) => url.pathname === '/config.js',
    (route) =>
      route.fulfill({
        contentType: 'text/javascript',
        body: `window.config = ${JSON.stringify({
          VITE_OIDC_ISSUER_URI: ISSUER,
          VITE_OIDC_CLIENT_ID: CLIENT_ID,
        })}`,
      }),
  )
  await page.route(
    (url) => url.pathname === '/api/session/me',
    (route) => route.fulfill({ json: SESSION_USER }),
  )
  await page.addInitScript(
    ({ storageKey, profile }) => {
      const tokens = {
        access_token: 'mock-access-token',
        refresh_token: 'mock-refresh-token',
        id_token: 'mock-id-token',
        token_type: 'Bearer',
        scope: 'openid profile email',
        profile,
        expires_at: Math.floor(Date.now() / 1000) + 3600,
      }
      window.sessionStorage.setItem(storageKey, JSON.stringify(tokens))
    },
    {
      storageKey: `oidc.user:${ISSUER}:${CLIENT_ID}`,
      profile: { sub: 'staff-approver', iss: ISSUER, aud: CLIENT_ID, exp: 0, iat: 0 },
    },
  )
}
