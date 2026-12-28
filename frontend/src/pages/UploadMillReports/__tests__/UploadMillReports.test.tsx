import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { authValue, renderWithProviders, submitter } from '@/__tests__/test-utils'
import { AuthContext } from '@/context/auth/AuthContext'
import ThemeProvider from '@/context/theme/ThemeProvider'
import type { MillReportPreview } from '@/interfaces/MillReportPreview'
import UploadMillReports from '@/pages/UploadMillReports'
import { previewMillReport } from '@/service/mill-report-submission-service'
import { downloadBlob } from '@/utils/downloadBlob'
import {
  acceptablePreview,
  blockedPreview,
  flaggedPreview,
  unavailableMillPreview,
  unreadablePreview,
} from './previewFixtures'

vi.mock('@/service/mill-report-submission-service', () => ({ previewMillReport: vi.fn() }))
vi.mock('@/utils/downloadBlob', () => ({ downloadBlob: vi.fn() }))

type PendingCheck = {
  fileName: string
  signal: AbortSignal
  answer: (preview: MillReportPreview) => void
  fail: (reason: Error) => void
}

/** Every request the page sent, each waiting until the test answers it. */
let checks: PendingCheck[] = []

const xmlFile = (name: string) => new File(['<report/>'], name, { type: 'text/xml' })

const signedIn = (username = 'CLERK1') =>
  authValue({ status: 'signed-in', user: { ...submitter, username }, isSubmitter: true })

const renderPage = () => renderWithProviders(<UploadMillReports />, { auth: signedIn() })

const chooseFiles = (...files: File[]) => {
  const fileInput = document.querySelector('input[type=file]') as HTMLInputElement
  fireEvent.change(fileInput, { target: { files } })
}

const answerCheck = async (fileName: string, preview: MillReportPreview) => {
  const check = await waitFor(() => {
    const found = checks.find((candidate) => candidate.fileName === fileName)
    if (!found) throw new Error(`${fileName} was not sent`)
    return found
  })
  check.answer(preview)
}

const fileList = () => screen.getByRole('list', { name: 'Chosen files' })
const fileEntry = (name: string) =>
  within(fileList()).getByRole('button', { name }).closest('li') as HTMLElement
const selectedFile = () => screen.getByRole('region', { name: /^Selected file/ })

describe('UploadMillReports', () => {
  beforeEach(() => {
    checks = []
    Element.prototype.scrollIntoView = vi.fn()
    vi.mocked(previewMillReport).mockImplementation(
      (file, signal) =>
        new Promise((answer, fail) => {
          checks.push({ fileName: file.name, signal, answer, fail })
        }),
    )
  })

  afterEach(() => {
    vi.clearAllMocks()
    Reflect.deleteProperty(Element.prototype, 'scrollIntoView')
  })

  it('says that files are uploaded only to be checked and offers no way to submit', async () => {
    renderPage()
    expect(
      screen.getByText(
        'Files you add are uploaded to ISP to be checked, but they are not saved or submitted.',
      ),
    ).toBeInTheDocument()

    chooseFiles(xmlFile('october.xml'))
    await answerCheck('october.xml', acceptablePreview)

    expect(await screen.findByText('No errors found in this file.')).toBeInTheDocument()
    expect(screen.getByText('It was not saved or submitted.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /submit/i })).not.toBeInTheDocument()
  })

  it('sends one file at a time and shows each result as it returns', async () => {
    renderPage()

    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'), xmlFile('c.xml'))

    expect(checks.map(({ fileName }) => fileName)).toEqual(['a.xml'])
    expect(within(fileEntry('a.xml')).getByText('Checking…')).toBeInTheDocument()
    expect(within(fileEntry('b.xml')).getByText('Waiting')).toBeInTheDocument()
    expect(screen.getByText('Checking files: 3 left.')).toBeInTheDocument()

    await answerCheck('a.xml', acceptablePreview)
    expect(await screen.findByText('Checking files: 2 left.')).toBeInTheDocument()
    expect(within(fileEntry('a.xml')).getByText('No problems found')).toBeInTheDocument()
    expect(checks.map(({ fileName }) => fileName)).toEqual(['a.xml', 'b.xml'])

    await answerCheck('b.xml', blockedPreview)
    await answerCheck('c.xml', flaggedPreview)

    const summary = await screen.findByText('1 of 3 files needs attention.')
    expect(summary.closest('[role=status]')).toBeInTheDocument()
    expect(within(fileEntry('b.xml')).getByText('2 errors')).toBeInTheDocument()
    expect(within(fileEntry('b.xml')).getByText('1 flag for staff review')).toBeInTheDocument()
    expect(within(fileEntry('c.xml')).getByText('2 flags for staff review')).toBeInTheDocument()
    expect(within(fileEntry('c.xml')).queryByText(/error/)).not.toBeInTheDocument()
  })

  it('refuses a wrong file type without sending it and still checks the rest', async () => {
    renderPage()

    chooseFiles(new File(['%PDF'], 'scan.pdf'), xmlFile('october.xml'))

    // The refused file never counts as checked.
    expect(screen.getByText('Checking files: 1 left.')).toBeInTheDocument()
    await answerCheck('october.xml', acceptablePreview)

    expect(await screen.findByText('1 of 2 files needs attention.')).toBeInTheDocument()
    expect(within(fileEntry('scan.pdf')).getByText('Not checked')).toBeInTheDocument()
    expect(within(selectedFile()).getByText(/This is not an XML file/)).toBeInTheDocument()
    expect(checks).toHaveLength(1)
  })

  it('goes on to the next file when one could not be checked', async () => {
    renderPage()

    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))
    checks[0].fail(new TypeError('Failed to fetch'))
    await answerCheck('b.xml', acceptablePreview)

    expect(await screen.findByText('1 of 2 files needs attention.')).toBeInTheDocument()
    expect(within(selectedFile()).getByText(/ISP could not be reached/)).toBeInTheDocument()
  })

  it('shows the mill, month, totals and lines of the report', async () => {
    renderPage()
    chooseFiles(xmlFile('october.xml'))
    await answerCheck('october.xml', acceptablePreview)

    const result = selectedFile()
    expect(await within(result).findByText('October 2026')).toBeInTheDocument()
    expect(within(result).getByText('4200 Synthetic Spruce Mill')).toBeInTheDocument()
    expect(within(result).getByText('00012345')).toBeInTheDocument()

    const totals = within(result).getByRole('region', { name: 'Totals' })
    expect(within(totals).getByRole('row', { name: 'CLS lumber 1 56,000.00 80.000' })).toBeVisible()
    expect(
      within(totals).getByRole('row', { name: 'Non-CLS lumber 1 6,000.00 8.950' }),
    ).toBeVisible()
    expect(within(totals).getByRole('row', { name: 'Chips 1 30,000.00 275.577' })).toBeVisible()

    const lumber = within(result).getByRole('region', { name: 'Lumber lines (2)' })
    expect(
      within(lumber).getByRole('row', { name: /^1 No problems found 12 CLS SP 2B 2x4 IN/ }),
    ).toBeVisible()
    expect(
      within(lumber).getByRole('row', {
        name: '2 No problems found 23 Non-CLS FI — 38x89 MM D 10.000 MBM 6,000.00 8.950 670.39 —',
      }),
    ).toBeVisible()
    const chips = within(result).getByRole('region', { name: 'Chip lines (1)' })
    expect(
      within(chips).getByRole('row', {
        name: '1 No problems found 34 SP SPF N PGPP 300.000 BDT 30,000.00 275.577 108.86 —',
      }),
    ).toBeVisible()
    expect(within(result).queryByRole('button', { name: /Download issues/ })).toBeNull()
  })

  it('shows the dimensions used for non-CLS conversion regardless of the size element', async () => {
    const nonCls = acceptablePreview.lumberLines[1]
    renderPage()
    chooseFiles(xmlFile('dimensions.xml'))
    await answerCheck('dimensions.xml', {
      ...acceptablePreview,
      lumberLines: ['2x4', '', null].map((size, index) => ({
        ...nonCls,
        positionInFile: index + 1,
        submitted: { ...nonCls.submitted, size },
      })),
    })

    const lumber = await screen.findByRole('region', { name: 'Lumber lines (3)' })
    expect(within(lumber).getAllByRole('cell', { name: '38x89 MM' })).toHaveLength(3)
  })

  it('shows explicit CLS dimensions alongside a conflicting size and ignores blank sizes', async () => {
    const cls = acceptablePreview.lumberLines[0]
    renderPage()
    chooseFiles(xmlFile('dimensions.xml'))
    await answerCheck('dimensions.xml', {
      ...acceptablePreview,
      lumberLines: ['2x4', '  '].map((size, index) => ({
        ...cls,
        positionInFile: index + 1,
        submitted: { ...cls.submitted, size, thickness: 3, width: 6 },
      })),
    })

    const lumber = await screen.findByRole('region', { name: 'Lumber lines (2)' })
    expect(within(lumber).getByRole('cell', { name: '2x4 / 3x6 IN' })).toBeVisible()
    expect(within(lumber).getByRole('cell', { name: '3x6 IN' })).toBeVisible()
  })

  it('separates errors that block the file from flags for staff', async () => {
    renderPage()
    chooseFiles(xmlFile('october.xml'))
    await answerCheck('october.xml', blockedPreview)

    const errors = await screen.findByRole('region', { name: 'Errors to correct (2)' })
    expect(within(errors).getByRole('row', { name: /^Report Line 45 Contact phone/ })).toBeVisible()
    expect(
      within(errors).getByRole('row', { name: /^Lumber line 2 Line 23 Species FI/ }),
    ).toBeVisible()
    const flags = screen.getByRole('region', { name: 'Flagged for staff review (1)' })
    expect(within(flags).getByRole('row', { name: /^Chip line 1 Line 34/ })).toBeVisible()
    expect(screen.getByText(/do not stop the report from being accepted/)).toBeInTheDocument()

    const lumber = screen.getByRole('region', { name: 'Lumber lines (2)' })
    const errorRow = within(lumber).getByRole('row', { name: /^2 1 error 23/ })
    expect(errorRow).toHaveClass('isp-upload__line--error')
    // Chip line 1 is flagged; lumber line 1, at the same position, is not.
    expect(within(lumber).getByRole('row', { name: /^1 No problems found 12/ })).toBeVisible()
    const chips = screen.getByRole('region', { name: 'Chip lines (1)' })
    expect(within(chips).getByRole('row', { name: /^1 1 flag for staff review/ })).toHaveClass(
      'isp-upload__line--flag',
    )
  })

  it('shows where an unreadable file is broken and no report', async () => {
    renderPage()
    chooseFiles(xmlFile('broken.xml'))
    await answerCheck('broken.xml', unreadablePreview)

    expect(
      await screen.findByRole('row', { name: /^File Line 14, column 7 The element type/ }),
    ).toBeVisible()
    expect(screen.queryByRole('heading', { name: 'Report' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: /Lumber lines/ })).not.toBeInTheDocument()
  })

  it('does not call lines free of problems when their rules did not run', async () => {
    renderPage()
    chooseFiles(xmlFile('october.xml'))
    await answerCheck('october.xml', unavailableMillPreview)

    expect(await screen.findByText(/shown only when your account can report/)).toBeInTheDocument()
    expect(screen.getByText(/Totals are worked out once/)).toBeInTheDocument()
    const totals = screen.getByRole('region', { name: 'Totals' })
    expect(within(totals).queryByRole('table')).not.toBeInTheDocument()
    const lumber = screen.getByRole('region', { name: 'Lumber lines (1)' })
    expect(within(lumber).getByRole('row', { name: /^1 Not checked 12 —/ })).toBeVisible()
    expect(screen.getByText('This file has no chip lines.')).toBeInTheDocument()
    expect(screen.queryByText('No problems found')).not.toBeInTheDocument()
  })

  it.each([
    [true, 'Submitting this file would replace report 5001, which was received as a file.'],
    [false, 'Submitting this file would replace report 5001, which was entered by ministry staff.'],
  ])('names the report a save would replace (received as a file: %s)', async (received, text) => {
    renderPage()
    chooseFiles(xmlFile('october.xml'))
    await answerCheck('october.xml', {
      ...flaggedPreview,
      reportToBeReplaced: { millReportId: 5001, receivedElectronically: received },
    })

    expect(await screen.findByText(text)).toBeInTheDocument()
  })

  it("downloads the selected file's issues", async () => {
    renderPage()
    chooseFiles(xmlFile('October.XML'), xmlFile('other.xml'))
    await answerCheck('October.XML', blockedPreview)
    await answerCheck('other.xml', unreadablePreview)
    await screen.findByText('2 of 2 files need attention.')

    await userEvent.click(screen.getByRole('button', { name: 'Download issues (.csv)' }))

    expect(downloadBlob).toHaveBeenCalledOnce()
    const [blob, fileName] = vi.mocked(downloadBlob).mock.calls[0]
    expect(fileName).toBe('October-issues.csv')
    const csv = new TextDecoder('utf-8', { ignoreBOM: true }).decode(await blob.arrayBuffer())
    expect(csv).toMatch(/^\uFEFF"File"/)
    expect(csv).toContain('"October.XML","Error","Report"')
    expect(csv).not.toContain('other.xml')
  })

  it('tells the downloads of same-named files apart', async () => {
    renderPage()
    chooseFiles(xmlFile('report.xml'), xmlFile('report.xml'))
    checks[0].answer(blockedPreview)
    await waitFor(() => expect(checks).toHaveLength(2))
    checks[1].answer(unreadablePreview)
    await screen.findByText('2 of 2 files need attention.')

    await userEvent.click(within(fileList()).getByRole('button', { name: 'report.xml (2)' }))
    await userEvent.click(screen.getByRole('button', { name: 'Download issues (.csv)' }))

    const [blob, fileName] = vi.mocked(downloadBlob).mock.calls[0]
    expect(fileName).toBe('report.xml (2)-issues.csv')
    expect(await blob.text()).toContain('"report.xml (2)","Error","File"')
  })

  it('moves focus to the result when a file is selected, and back to the files', async () => {
    renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))
    await answerCheck('a.xml', acceptablePreview)
    await answerCheck('b.xml', unreadablePreview)
    await screen.findByText('1 of 2 files needs attention.')

    within(fileList()).getByRole('button', { name: 'b.xml' }).focus()
    await userEvent.keyboard('{Enter}')

    const heading = screen.getByRole('heading', { name: 'Selected file: b.xml' })
    await waitFor(() => expect(heading).toHaveFocus())
    expect(within(fileList()).getByRole('button', { name: 'b.xml' })).toHaveAttribute(
      'aria-pressed',
      'true',
    )

    await userEvent.click(screen.getByRole('button', { name: 'Back to files' }))
    expect(screen.getByRole('button', { name: /Drag and drop files/ })).toHaveFocus()
  })

  it('pages a long list of errors and starts each file on its first page', async () => {
    const previewWithErrors = (firstMessage: string): MillReportPreview => ({
      ...blockedPreview,
      blockingErrors: Array.from({ length: 11 }, (_, index) => ({
        ...blockedPreview.blockingErrors[0],
        message: index === 0 ? firstMessage : `Problem ${index + 1}.`,
      })),
    })
    renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))
    await answerCheck('a.xml', previewWithErrors('First problem of a.'))
    await answerCheck('b.xml', previewWithErrors('First problem of b.'))
    await screen.findByText('2 of 2 files need attention.')

    const errors = () => screen.getByRole('region', { name: 'Errors to correct (11)' })
    expect(within(errors()).getByText('1 – 10 of 11 errors')).toBeInTheDocument()
    await userEvent.click(within(errors()).getByRole('button', { name: 'Next page' }))
    expect(within(errors()).getByText('Problem 11.')).toBeInTheDocument()
    expect(within(errors()).queryByText('First problem of a.')).not.toBeInTheDocument()

    await userEvent.click(within(fileList()).getByRole('button', { name: 'b.xml' }))

    expect(within(errors()).getByText('First problem of b.')).toBeInTheDocument()
  })

  it('cancels and ignores the check of a file removed while it runs', async () => {
    renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))
    const removedCheck = checks[0]

    await userEvent.click(screen.getByRole('button', { name: 'Remove a.xml' }))

    expect(removedCheck.signal.aborted).toBe(true)
    expect(screen.getByRole('button', { name: 'Remove b.xml' })).toHaveFocus()
    removedCheck.answer(blockedPreview)
    await answerCheck('b.xml', acceptablePreview)

    expect(await screen.findByText('No errors found in this file.')).toBeInTheDocument()
    expect(screen.queryByText('a.xml')).not.toBeInTheDocument()
    expect(screen.queryByText(/error.*correct/i)).not.toBeInTheDocument()
    expect(checks).toHaveLength(2)
  })

  it('keeps checking a file while another one is removed', async () => {
    renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))

    await userEvent.click(screen.getByRole('button', { name: 'Remove b.xml' }))

    expect(checks[0].signal.aborted).toBe(false)
    expect(screen.getByRole('button', { name: 'Remove a.xml' })).toHaveFocus()
    await answerCheck('a.xml', acceptablePreview)
    expect(await screen.findByText('No errors found in this file.')).toBeInTheDocument()
    expect(checks).toHaveLength(1)
  })

  it('replaces a file added again under the same name, even while it is checked', async () => {
    renderPage()
    chooseFiles(xmlFile('october.xml'))
    const replacedCheck = checks[0]

    chooseFiles(xmlFile('October.xml'))

    expect(replacedCheck.signal.aborted).toBe(true)
    replacedCheck.answer(blockedPreview)
    await answerCheck('October.xml', acceptablePreview)
    expect(await screen.findByText('No errors found in this file.')).toBeInTheDocument()
    expect(within(fileList()).getAllByRole('listitem')).toHaveLength(1)
  })

  it('keeps same-named files and their checks when a corrected copy of one is added', async () => {
    renderPage()
    chooseFiles(xmlFile('report.xml'), xmlFile('report.xml'))
    checks[0].answer(blockedPreview)
    await waitFor(() => expect(checks).toHaveLength(2))

    chooseFiles(xmlFile('report.xml'))

    expect(checks[1].signal.aborted).toBe(false)
    expect(within(fileEntry('report.xml')).getByText('2 errors')).toBeInTheDocument()
    expect(within(fileEntry('report.xml (2)')).getByText('Checking…')).toBeInTheDocument()
    expect(within(fileEntry('report.xml (3)')).getByText('Waiting')).toBeInTheDocument()
  })

  it('clears every file and cancels the running check', async () => {
    renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))

    await userEvent.click(screen.getByRole('button', { name: 'Clear all' }))

    expect(checks).toHaveLength(1)
    expect(checks[0].signal.aborted).toBe(true)
    expect(screen.queryByRole('list', { name: 'Chosen files' })).not.toBeInTheDocument()
    expect(screen.queryByText(/Selected file/)).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Drag and drop files/ })).toHaveFocus()
  })

  it('drops the files and the running check when the signed-in account changes', async () => {
    const { rerender } = renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))

    rerender(
      <AuthContext value={signedIn('CLERK2')}>
        <ThemeProvider>
          <MemoryRouter>
            <UploadMillReports />
          </MemoryRouter>
        </ThemeProvider>
      </AuthContext>,
    )

    expect(checks[0].signal.aborted).toBe(true)
    checks[0].answer(acceptablePreview)
    await waitFor(() => expect(screen.queryByText('a.xml')).not.toBeInTheDocument())
    expect(screen.queryByText('4200 Synthetic Spruce Mill')).not.toBeInTheDocument()
    expect(checks).toHaveLength(1)
  })

  it('sends none of the remaining files once the page is left', async () => {
    const { unmount } = renderPage()
    chooseFiles(xmlFile('a.xml'), xmlFile('b.xml'))

    unmount()
    checks[0].answer(acceptablePreview)
    await Promise.resolve()

    expect(checks[0].signal.aborted).toBe(true)
    expect(checks).toHaveLength(1)
  })
})
