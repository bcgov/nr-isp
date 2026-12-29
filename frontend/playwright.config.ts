import { defineConfig, devices } from '@playwright/test'

const E2E_BASE_URL = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:4173'
const isRemoteE2E = !!process.env.CI && /^https?:\/\//.test(process.env.E2E_BASE_URL ?? '')

export default defineConfig({
  testDir: './e2e',
  // Signs in to TEST with a real account, so only playwright.regression.config.ts runs it.
  testIgnore: '**/e2e/regression/**',
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  // Before a retry the test waits until the preview answers (see e2e/support/test.ts), so two cover
  // a preview that refuses connections for up to about a minute and a half. A local build is always
  // reachable, so a failure against it is real and is not retried.
  retries: isRemoteE2E ? 2 : 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: E2E_BASE_URL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  // Without a deployed site to test, build the frontend and serve it with placeholder SSO settings.
  // The issuer is a host the Content-Security-Policy allows; the tests answer its requests.
  webServer: isRemoteE2E
    ? undefined
    : {
        command: 'npm run build && npm run preview -- --host 127.0.0.1 --port 4173',
        url: 'http://127.0.0.1:4173',
        env: {
          VITE_OIDC_ISSUER_URI:
            process.env.VITE_OIDC_ISSUER_URI ??
            'https://local-e2e.loginproxy.gov.bc.ca/auth/realms/standard',
          VITE_OIDC_CLIENT_ID: process.env.VITE_OIDC_CLIENT_ID ?? 'local-e2e-client',
        },
        reuseExistingServer: !process.env.CI,
        timeout: 120000,
      },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
