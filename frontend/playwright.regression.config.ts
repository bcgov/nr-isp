import { defineConfig, devices } from '@playwright/test'

// The credentialed TEST regression in e2e/regression/; see README.md. A failure snapshot of the
// sign-in page would hold the typed password, so traces, screenshots, videos and snapshots are all
// off.
process.env.PLAYWRIGHT_NO_COPY_PROMPT ??= '1'

export default defineConfig({
  testDir: './e2e/regression',
  testMatch: /\.regression\.spec\.ts$/,
  outputDir: './test-results/regression',
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  // Each retry is another IDIR sign-in on a shared account.
  retries: 0,
  timeout: 180_000,
  expect: { timeout: 30_000 },
  reporter: [['./e2e/regression/safe-reporter.ts']],
  use: {
    // Also limits each wait for an API response, so a missing one doesn't use up the test's time.
    actionTimeout: 30_000,
    trace: 'off',
    screenshot: 'off',
    video: 'off',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
})
