import { test as base } from '@playwright/test'

const MILLISECONDS_TO_WAIT_PER_RETRY = 30_000

/**
 * The test function for every spec here. Before a retry it waits, longer each time: a deployed
 * preview's address can refuse connections for most of a minute, and a retry that starts at once
 * fails the same way.
 */
export const test = base.extend<{ waitBeforeRetry: void }>({
  waitBeforeRetry: [
    async ({}, use, testInfo) => {
      if (testInfo.retry > 0) {
        const millisecondsToWait = MILLISECONDS_TO_WAIT_PER_RETRY * testInfo.retry
        // The wait counts as part of the test's time, so allow for it.
        testInfo.setTimeout(testInfo.timeout + millisecondsToWait)
        await new Promise((resolve) => setTimeout(resolve, millisecondsToWait))
      }
      await use()
    },
    { auto: true },
  ],
})

export { expect } from '@playwright/test'
