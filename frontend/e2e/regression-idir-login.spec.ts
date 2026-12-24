import { rmSync } from 'node:fs'
import type { Page } from '@playwright/test'
import { signInWithIdir, unconfirmedPasswordMarker } from './regression/idir-login'
import { expect, test } from './support/test'

const MICROSOFT = 'https://login.microsoftonline.com'
const PASSWORD_FORM = `<form method="post" action="${MICROSOFT}/login">
  <input name="passwd" type="password"><input type="submit" value="Sign in"></form>`

test.beforeEach(() => {
  // Every page here is made up, so a real account's password has no place in it.
  process.env.E2E_IDIR_USER = 'someone@example.test'
  process.env.E2E_IDIR_PASSWORD = 'made-up'
  rmSync(unconfirmedPasswordMarker(), { force: true })
})

for (const { answer, refusal } of [
  {
    answer: 'a refusal in unknown words that asks for the password again',
    refusal: `<h1>Try again later</h1>${PASSWORD_FORM}`,
  },
  { answer: 'no answer', refusal: undefined },
]) {
  test(`the TEST regression sends the password once when it gets ${answer}`, async ({
    context,
  }) => {
    let passwordsSent = 0
    // Answers every request, so nothing leaves the browser.
    await context.route('**/*', (route) => {
      const { origin } = new URL(route.request().url())
      let body = `<button onclick="location.assign('${MICROSOFT}/start')">Log in with IDIR</button>`
      if (origin === MICROSOFT) body = `<h1>Enter password</h1>${PASSWORD_FORM}`
      if (route.request().method() === 'POST') {
        passwordsSent += 1
        if (refusal === undefined) return
        body = refusal
      }
      return route.fulfill({ contentType: 'text/html', body })
    })
    const signIn = async (page: Page): Promise<string> =>
      signInWithIdir(page).then(
        () => 'signed in',
        (error: Error) => error.message,
      )

    const page = await context.newPage()
    // The regression limits each action too, so a click that sends the password can still fail.
    page.setDefaultTimeout(2_000)
    const firstSignIn = signIn(page)
    await expect.poll(() => passwordsSent).toBe(1)
    // The helper looks at the page every second.
    await page.waitForTimeout(3_000)
    // Ends the sign-in, which would otherwise wait for its full time limit.
    await page.close()
    expect(await firstSignIn).not.toBe('signed in')

    // The next test of the run signs in on a new page.
    expect(await signIn(await context.newPage())).toContain('not tried again')
    expect(passwordsSent).toBe(1)
  })
}
