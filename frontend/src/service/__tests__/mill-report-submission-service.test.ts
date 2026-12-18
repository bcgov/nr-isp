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
    [413, 'The file is too large; a mill report file may be at most 1,048,576 bytes.'],
  ])('reports what the API says about a file it refuses with %s', async (status, message) => {
    fetchMock.mockResolvedValue(
      new Response(message, { status, headers: { 'Content-Type': 'text/plain;charset=UTF-8' } }),
    )

    await expect(previewMillReport(file, new AbortController().signal)).rejects.toEqual(
      new ApiError(status, message),
    )
  })

  it.each([
    [403, 'Your account is not allowed to check this file. (HTTP 403)'],
    [503, 'ISP could not check this file. Try again later. (HTTP 503)'],
  ])('keeps the internals of a %s answer off the screen', async (status, message) => {
    fetchMock.mockResolvedValue(Response.json({ error: 'internal' }, { status }))

    await expect(previewMillReport(file, new AbortController().signal)).rejects.toThrow(message)
  })
})
