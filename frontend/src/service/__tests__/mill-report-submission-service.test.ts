import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/service/api-service'
import { previewMillReport } from '@/service/mill-report-submission-service'
import { getOidcUser } from '@/service/oidc-service'

vi.mock('@/service/oidc-service', () => ({
  getOidcUser: vi.fn(),
  isSessionEnded: vi.fn(),
}))

const fetchMock = vi.fn<typeof fetch>()
const file = new File(['<report/>'], 'october.xml')

describe('previewMillReport', () => {
  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock)
    vi.mocked(getOidcUser).mockResolvedValue({ access_token: 'token' } as never)
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    fetchMock.mockReset()
  })

  it('sends the one file as the multipart part the API reads', async () => {
    const preview = { fileRead: true }
    fetchMock.mockResolvedValue(Response.json(preview))
    const { signal } = new AbortController()

    await expect(previewMillReport(file, signal)).resolves.toEqual(preview)

    const [url, request] = fetchMock.mock.calls[0]
    expect(url).toBe('/api/mill-report-submissions/preview')
    expect(request?.method).toBe('POST')
    expect(request?.signal).toBe(signal)
    expect([...(request?.body as FormData).entries()]).toEqual([['file', file]])
    const headers = request?.headers as Headers
    expect(headers.get('Authorization')).toBe('Bearer token')
    // The browser adds the content type with the boundary it chose.
    expect(headers.has('Content-Type')).toBe(false)
  })

  it.each([
    [400, 'Choose a mill report XML file that is not empty.'],
    [400, 'Upload one mill report file at a time.'],
    [413, 'The file is too large; a mill report file may be at most 1,048,576 bytes.'],
  ])('reports what the API says about a file it refuses with %s', async (status, message) => {
    fetchMock.mockResolvedValue(
      new Response(message, { status, headers: { 'Content-Type': 'text/plain;charset=UTF-8' } }),
    )

    await expect(previewMillReport(file, new AbortController().signal)).rejects.toEqual(
      new ApiError(status, message),
    )
  })

  describe.each([
    [400, 'ISP could not check this file. Add the file again later. (HTTP 400)'],
    [403, 'Your account is not allowed to check this file. (HTTP 403)'],
    [413, 'This file is too large for ISP to check. (HTTP 413)'],
    [500, 'ISP could not check this file. Add the file again later. (HTTP 500)'],
    [503, 'ISP cannot check mill report files right now. Add the file again later. (HTTP 503)'],
  ])('a %s answer without a message for the submitter', (status, message) => {
    it.each([
      ['no body', () => new Response(null, { status })],
      ['a JSON error body', () => Response.json({ error: 'internal' }, { status })],
    ])('is explained in plain words when it has %s', async (_body, answer) => {
      fetchMock.mockResolvedValue(answer())

      await expect(previewMillReport(file, new AbortController().signal)).rejects.toEqual(
        new ApiError(status, message),
      )
    })
  })

  it.each([403, 500, 503])('never shows the text of a %s answer', async (status) => {
    fetchMock.mockResolvedValue(new Response('upstream connect error', { status }))

    await expect(previewMillReport(file, new AbortController().signal)).rejects.toThrow(
      /^(Your account|ISP could not check|ISP cannot check).* \(HTTP \d+\)$/,
    )
  })
})
