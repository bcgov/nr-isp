import type { Page, Route } from '@playwright/test'
import type { MillReportPreview } from '../src/interfaces/MillReportPreview'
import {
  acceptablePreview,
  blockedPreview,
  flaggedPreview,
} from '../src/pages/UploadMillReports/__tests__/previewFixtures'
import { clientSubmitter, MockSso, staffApprover } from './support/mock-sso'
import { expect, test } from './support/test'

const UPLOAD_PATH = '/upload-mill-reports'
const PREVIEW_API_PATH = '/api/mill-report-submissions/preview'

/**
 * Holds every preview request until a test answers it. The page sends one file at a time, in the
 * order they were added, so requests are told apart by their order.
 */
class MockPreviewApi {
  readonly requests: Route[] = []

  static async install(page: Page): Promise<MockPreviewApi> {
    const previewApi = new MockPreviewApi()
    await page.route(
      (url) => url.pathname === PREVIEW_API_PATH,
      (route) => {
        previewApi.requests.push(route)
      },
    )
    return previewApi
  }

  /** The numbered request, once the page has sent it. */
  async request(requestNumber: number): Promise<Route> {
    await expect.poll(() => this.requests.length).toBeGreaterThanOrEqual(requestNumber)
    return this.requests[requestNumber - 1]
  }

  async answer(requestNumber: number, preview: MillReportPreview) {
    await (await this.request(requestNumber)).fulfill({ json: preview })
  }
}

const xmlFile = (name: string, content: Buffer = Buffer.from('<report/>')) => ({
  name,
  mimeType: 'text/xml',
  buffer: content,
})

const openUploadPage = async (page: Page): Promise<MockPreviewApi> => {
  await MockSso.install(page, clientSubmitter)
  const previewApi = await MockPreviewApi.install(page)
  await page.goto(UPLOAD_PATH)
  await page.getByRole('button', { name: 'Log in with Business BCeID', exact: true }).click()
  await expect(page.getByRole('heading', { level: 1, name: 'Upload mill reports' })).toBeVisible()
  await expect(page).toHaveURL(new RegExp(`${UPLOAD_PATH}$`))
  return previewApi
}

const filePicker = (page: Page) => page.getByRole('button', { name: /Drag and drop files here/ })

const pickFiles = async (page: Page, files: ReturnType<typeof xmlFile>[]) => {
  const pickerOpened = page.waitForEvent('filechooser')
  await filePicker(page).click()
  const picker = await pickerOpened
  expect(picker.isMultiple()).toBe(true)
  await picker.setFiles(files)
}

const dropFiles = async (page: Page, names: string[]) => {
  const dataTransfer = await page.evaluateHandle((fileNames) => {
    const transfer = new DataTransfer()
    for (const name of fileNames) transfer.items.add(new File(['<report/>'], name))
    return transfer
  }, names)
  await filePicker(page).dispatchEvent('dragover', { dataTransfer })
  await filePicker(page).dispatchEvent('drop', { dataTransfer })
}

const chosenFiles = (page: Page) => page.getByRole('list', { name: 'Chosen files' })
const fileEntry = (page: Page, name: string) =>
  chosenFiles(page).getByRole('listitem').filter({ hasText: name })

test.describe('mill report upload with a mocked preview API', () => {
  test('several picked files are sent one at a time and each shows its own result', async ({
    page,
  }) => {
    const previewApi = await openUploadPage(page)
    await expect(
      page.getByText(/are uploaded to ISP to be checked, but they are not saved or submitted/),
    ).toBeVisible()

    await pickFiles(page, [xmlFile('valid.xml'), xmlFile('blocked.xml'), xmlFile('flagged.xml')])

    await expect(page.getByText('Checking files: 0 of 3 checked.')).toBeVisible()
    await previewApi.answer(1, acceptablePreview)
    await expect(fileEntry(page, 'valid.xml')).toContainText('No problems found')
    await expect(fileEntry(page, 'flagged.xml')).toContainText('Waiting')
    expect(previewApi.requests).toHaveLength(2)
    const request = previewApi.requests[0].request()
    expect(request.method()).toBe('POST')
    expect(request.headers()['content-type']).toMatch(/^multipart\/form-data; boundary=/)
    expect(request.headers()['authorization']).toMatch(/^Bearer access-client-submitter/)
    await previewApi.answer(2, blockedPreview)
    await previewApi.answer(3, flaggedPreview)

    await expect(page.getByText('1 of 3 files needs attention.')).toBeVisible()
    await expect(fileEntry(page, 'blocked.xml')).toContainText('2 errors')
    await expect(fileEntry(page, 'flagged.xml')).toContainText('2 flags for staff review')
    await expect(page.getByRole('button', { name: /submit/i })).toHaveCount(0)
  })

  test('a valid file shows its mill, month, totals and lines', async ({ page }) => {
    const previewApi = await openUploadPage(page)

    await pickFiles(page, [xmlFile('valid.xml')])
    await previewApi.answer(1, acceptablePreview)

    await expect(page.getByText('No errors found in this file.')).toBeVisible()
    const result = page.getByRole('region', { name: 'Selected file: valid.xml' })
    await expect(result.getByText('October 2026')).toBeVisible()
    await expect(result.getByText('4200 Synthetic Spruce Mill')).toBeVisible()
    await expect(result.getByRole('region', { name: 'Totals' })).toContainText('56,000.00')
    await expect(result.getByRole('heading', { name: 'Lumber lines (2)' })).toBeVisible()
    await expect(result.getByRole('heading', { name: 'Chip lines (1)' })).toBeVisible()
  })

  test('errors that block a file stand apart from flags, and can be downloaded', async ({
    page,
  }) => {
    const previewApi = await openUploadPage(page)

    await pickFiles(page, [xmlFile('blocked.xml')])
    await previewApi.answer(1, blockedPreview)

    await expect(page.getByText('This file needs attention.')).toBeVisible()
    const errors = page.getByRole('region', { name: 'Errors to correct (2)' })
    await expect(
      errors.getByRole('row', { name: /Lumber line 2 Line 23 Species FI/ }),
    ).toBeVisible()
    const flags = page.getByRole('region', { name: 'Flagged for staff review (1)' })
    await expect(flags.getByRole('row', { name: /Chip line 1 Line 34/ })).toBeVisible()

    const downloadStarted = page.waitForEvent('download')
    await page.getByRole('button', { name: 'Download issues (.csv)' }).click()
    expect((await downloadStarted).suggestedFilename()).toBe('blocked-issues.csv')
  })

  test('a file with flags only is accepted and names the report it would replace', async ({
    page,
  }) => {
    const previewApi = await openUploadPage(page)

    await pickFiles(page, [xmlFile('flagged.xml')])
    await previewApi.answer(1, flaggedPreview)

    await expect(page.getByText('No errors found in this file.')).toBeVisible()
    await expect(page.getByRole('region', { name: 'Flagged for staff review (2)' })).toBeVisible()
    await expect(page.getByRole('region', { name: /Errors to correct/ })).toHaveCount(0)
    await expect(page.getByText(/would replace report 5001/)).toBeVisible()
  })

  test('dropped files are checked, and a wrong file type is refused unsent', async ({ page }) => {
    const previewApi = await openUploadPage(page)

    await dropFiles(page, ['scan.pdf', 'first.xml', 'second.xml'])
    await previewApi.answer(1, acceptablePreview)
    await previewApi.answer(2, acceptablePreview)

    await expect(page.getByText('1 of 3 files needs attention.')).toBeVisible()
    await expect(fileEntry(page, 'scan.pdf')).toContainText('Not checked')
    await expect(page.getByText('This is not an XML file.')).toBeVisible()
    await expect(fileEntry(page, 'first.xml')).toContainText('No problems found')
    await expect(fileEntry(page, 'second.xml')).toContainText('No problems found')
    expect(previewApi.requests).toHaveLength(2)
  })

  test('a file over 1 MB is refused by the page and never sent', async ({ page }) => {
    const previewApi = await openUploadPage(page)

    await pickFiles(page, [
      xmlFile('largest-allowed.xml', Buffer.alloc(1_048_576, ' ')),
      xmlFile('too-large.xml', Buffer.alloc(1_048_577, ' ')),
    ])
    await previewApi.answer(1, acceptablePreview)

    await expect(page.getByText('1 of 2 files needs attention.')).toBeVisible()
    await page.getByRole('button', { name: 'too-large.xml', exact: true }).click()
    await expect(page.getByText(/at most 1 MB \(1,048,576 bytes\)/)).toBeVisible()
    expect(previewApi.requests).toHaveLength(1)
  })

  test('every way the API can turn a file away is explained against that file', async ({
    page,
  }) => {
    const jsonError = (status: number) => ({ status, json: { status, error: 'Internal' } })
    const textError = (status: number, body: string) => ({
      status,
      contentType: 'text/plain;charset=UTF-8',
      body,
    })
    const refusals = [
      {
        name: 'bad-request.xml',
        answer: textError(400, 'Upload one mill report file at a time.'),
        message: 'Upload one mill report file at a time.',
      },
      {
        name: 'forbidden.xml',
        answer: jsonError(403),
        message: /Your account is not allowed to check this file/,
      },
      {
        name: 'over-the-limit.xml',
        answer: textError(413, 'A mill report file may be at most 1,048,576 bytes.'),
        message: 'A mill report file may be at most 1,048,576 bytes.',
      },
      {
        name: 'refused-by-the-proxy.xml',
        answer: { status: 413 },
        message: /This file is too large for ISP to check/,
      },
      {
        name: 'unavailable.xml',
        answer: jsonError(503),
        message: /ISP cannot check mill report files right now/,
      },
      { name: 'offline.xml', answer: null, message: /ISP could not be reached/ },
    ]
    const previewApi = await openUploadPage(page)

    await pickFiles(
      page,
      refusals.map(({ name }) => xmlFile(name)),
    )
    for (const [index, { answer }] of refusals.entries()) {
      const request = await previewApi.request(index + 1)
      await (answer ? request.fulfill(answer) : request.abort('connectionfailed'))
    }

    await expect(page.getByText('6 of 6 files need attention.')).toBeVisible()
    for (const { name, message } of refusals) {
      await expect(fileEntry(page, name)).toContainText('Not checked')
      await page.getByRole('button', { name, exact: true }).click()
      const result = page.getByRole('region', { name: `Selected file: ${name}` })
      await expect(result.getByText('This file was not checked.')).toBeVisible()
      await expect(result.getByText(message)).toBeVisible()
      await expect(result).not.toContainText('Internal')
    }
  })

  test('removing a file while it is checked cancels its request', async ({ page }) => {
    const previewApi = await openUploadPage(page)
    await pickFiles(page, [xmlFile('removed.xml'), xmlFile('kept.xml')])
    await expect.poll(() => previewApi.requests.length).toBe(1)
    const requestCancelled = page.waitForEvent('requestfailed', (request) =>
      request.url().endsWith(PREVIEW_API_PATH),
    )

    await page.getByRole('button', { name: 'Remove removed.xml' }).click()

    await requestCancelled
    await expect(page.getByRole('button', { name: 'Remove kept.xml' })).toBeFocused()
    await previewApi.answer(2, acceptablePreview)
    await expect(page.getByText('No errors found in this file.')).toBeVisible()
    await expect(page.getByText('removed.xml')).toHaveCount(0)
  })

  test('the keyboard reaches the picker, a result and back', async ({ page }) => {
    const previewApi = await openUploadPage(page)
    await filePicker(page).focus()
    const pickerOpened = page.waitForEvent('filechooser')
    await page.keyboard.press('Enter')
    await (await pickerOpened).setFiles([xmlFile('valid.xml'), xmlFile('blocked.xml')])
    await previewApi.answer(1, acceptablePreview)
    await previewApi.answer(2, blockedPreview)
    await expect(page.getByText('1 of 2 files needs attention.')).toBeVisible()

    await filePicker(page).focus()
    for (const name of ['valid.xml', 'Remove valid.xml', 'blocked.xml']) {
      await page.keyboard.press('Tab')
      await expect(page.getByRole('button', { name, exact: true })).toBeFocused()
    }
    await page.keyboard.press('Enter')

    await expect(page.getByRole('heading', { name: 'Selected file: blocked.xml' })).toBeFocused()
    await page.keyboard.press('Tab')
    await expect(page.getByRole('button', { name: 'Back to files' })).toBeFocused()
    await page.keyboard.press('Enter')
    await expect(filePicker(page)).toBeFocused()
  })

  test('staff who open the upload page are sent home and nothing is uploaded', async ({ page }) => {
    const sso = await MockSso.install(page, staffApprover)
    await page.goto(UPLOAD_PATH)
    await expect(filePicker(page)).toHaveCount(0)
    await page.getByRole('button', { name: 'Log in with IDIR', exact: true }).click()

    await expect(page.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeVisible()
    await expect(page).toHaveURL(/\/$/)
    await expect(filePicker(page)).toHaveCount(0)
    await expect(page.getByRole('link', { name: 'Upload mill reports' })).toHaveCount(0)
    expect(sso.apiRequests.some(({ path }) => path === PREVIEW_API_PATH)).toBe(false)
  })
})
