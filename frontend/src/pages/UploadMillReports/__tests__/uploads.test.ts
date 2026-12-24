import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  addOrReplace,
  checkFile,
  MAX_FILE_BYTES,
  toUploads,
  type Upload,
} from '@/pages/UploadMillReports/uploads'
import { ApiError } from '@/service/api-service'
import { previewMillReport } from '@/service/mill-report-submission-service'
import { acceptablePreview } from './previewFixtures'

vi.mock('@/service/mill-report-submission-service', () => ({ previewMillReport: vi.fn() }))

const fileOfSize = (name: string, size: number) => new File([new Uint8Array(size)], name)

const uploadsOf = (...files: File[]) => {
  let lastId = 0
  return toUploads(files, () => ++lastId)
}

const { signal } = new AbortController()

describe('toUploads', () => {
  it.each(['report.xml', 'REPORT.XML'])('accepts %s', (name) => {
    expect(uploadsOf(fileOfSize(name, 1))[0].notCheckedReason).toBeUndefined()
  })

  it.each([
    ['report.pdf', 1, /not an XML file/],
    ['report.xml.zip', 1, /not an XML file/],
    ['report', 1, /not an XML file/],
    ['report.xml', 0, /empty/],
    ['report.xml', MAX_FILE_BYTES + 1, /too large.*1 MB \(1,048,576 bytes\)/],
  ])('refuses %s of %s bytes without sending it', (name, size, reason) => {
    expect(uploadsOf(fileOfSize(name, size))[0].notCheckedReason).toMatch(reason)
  })

  it('accepts a file of exactly the largest size', () => {
    expect(uploadsOf(fileOfSize('a.xml', MAX_FILE_BYTES))[0].notCheckedReason).toBeUndefined()
  })
})

describe('addOrReplace', () => {
  const labelsOf = (uploads: Upload[]) => uploads.map(({ label }) => label)

  it('replaces the earlier file of the same name and keeps the others', () => {
    const [first, other] = uploadsOf(fileOfSize('a.xml', 1), fileOfSize('b.xml', 2))
    const [corrected] = uploadsOf(fileOfSize('A.XML', 3))

    expect(addOrReplace([first, other], [corrected])).toEqual([other, corrected])
  })

  it('keeps and numbers files that share a name within one selection', () => {
    const uploads = uploadsOf(
      fileOfSize('a.xml', 1),
      fileOfSize('A.xml', 2),
      fileOfSize('b.xml', 3),
    )

    expect(labelsOf(addOrReplace([], uploads))).toEqual(['a.xml', 'A.xml (2)', 'b.xml'])
  })

  it('keeps every file of a name when it cannot tell which one is being replaced', () => {
    const listed = addOrReplace([], uploadsOf(fileOfSize('a.xml', 1), fileOfSize('a.xml', 2)))

    const uploads = addOrReplace(listed, uploadsOf(fileOfSize('A.xml', 3)))

    expect(uploads.slice(0, 2)).toEqual(listed)
    expect(labelsOf(uploads)).toEqual(['a.xml', 'a.xml (2)', 'A.xml (3)'])
  })

  it("never gives a listed file's number to another file", () => {
    const [first, , third] = addOrReplace(
      [],
      uploadsOf(fileOfSize('a.xml', 1), fileOfSize('a.xml', 2), fileOfSize('a.xml', 3)),
    )

    const uploads = addOrReplace([first, third], uploadsOf(fileOfSize('a.xml', 4)))

    expect(labelsOf(uploads)).toEqual(['a.xml', 'a.xml (3)', 'a.xml (2)'])
  })
})

describe('checkFile', () => {
  afterEach(() => vi.mocked(previewMillReport).mockReset())

  const file = fileOfSize('a.xml', 1)

  it('returns the preview', async () => {
    vi.mocked(previewMillReport).mockResolvedValue(acceptablePreview)

    await expect(checkFile(file, signal)).resolves.toEqual({ preview: acceptablePreview })
    expect(previewMillReport).toHaveBeenCalledExactlyOnceWith(file, signal)
  })

  it.each([
    [new ApiError(413, 'The file is too large.'), 'The file is too large.'],
    [new TypeError('Failed to fetch'), /ISP could not be reached/],
  ])('turns the failure %s into a reason to show', async (failure, reason) => {
    vi.mocked(previewMillReport).mockRejectedValue(failure)

    const { notCheckedReason, preview } = await checkFile(file, signal)

    expect(notCheckedReason).toMatch(reason)
    expect(preview).toBeUndefined()
  })
})
