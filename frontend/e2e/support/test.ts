import { test as base } from '@playwright/test'

const MILLISECONDS_TO_WAIT_PER_RETRY = 30_000
const MILLISECONDS_BETWEEN_CHECKS = 5_000

/** Whether anything answers at the address. Any HTTP status counts: only a failed connection does not. */
const answers = async (url: string): Promise<boolean> => {
  try {
    await fetch(url, { signal: AbortSignal.timeout(MILLISECONDS_BETWEEN_CHECKS) })
    return true
  } catch {
    return false
  }
}

/**
 * The test function for every spec here. A deployed preview's address can refuse connections for
 * most of a minute, and a retry that starts at once fails the same way. So before a retry it waits
 * until the address answers, for longer on each retry. A test that failed for any other reason
 * finds the address answering and retries at once.
 */
export const test = base.extend<{ waitUntilReachableBeforeRetry: void }>({
  waitUntilReachableBeforeRetry: [
    async ({ baseURL }, use, testInfo) => {
      if (testInfo.retry > 0 && baseURL) {
        const longestWait = MILLISECONDS_TO_WAIT_PER_RETRY * testInfo.retry
        // The wait counts as part of the test's time, so allow for it.
        testInfo.setTimeout(testInfo.timeout + longestWait)
        const giveUpAt = Date.now() + longestWait
        while (!(await answers(baseURL)) && Date.now() < giveUpAt) {
          await new Promise((resolve) => setTimeout(resolve, MILLISECONDS_BETWEEN_CHECKS))
        }
      }
      await use()
    },
    { auto: true },
  ],
})

export { expect } from '@playwright/test'
