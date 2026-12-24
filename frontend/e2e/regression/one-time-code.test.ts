import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { generateOneTimeCode } from './one-time-code'

// The SHA-1 secret of RFC 6238 appendix B, "12345678901234567890", in base32.
const PUBLISHED_SECRET = 'GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ'

describe('one-time codes', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  // The last six digits of the RFC's eight-digit codes.
  it.each([
    [59, '287082'],
    [1111111109, '081804'],
    [1234567890, '005924'],
    [20000000000, '353130'],
  ])('matches the published code at %i seconds', (seconds, expectedCode) => {
    vi.setSystemTime(seconds * 1000)
    expect(generateOneTimeCode(PUBLISHED_SECRET)).toBe(expectedCode)
  })

  it('reads the secret as Microsoft displays it', () => {
    vi.setSystemTime(59_000)
    expect(generateOneTimeCode('gezd gnbv gy3t qojq gezd gnbv gy3t qojq')).toBe('287082')
  })

  it('refuses a secret that is not base32 without repeating it', () => {
    expect(() => generateOneTimeCode('not-base32-0189')).toThrow(
      /^E2E_IDIR_TOTP_SECRET is not valid base32\.$/,
    )
  })

  it('waits for a code that no earlier sign-in can have used', async () => {
    vi.setSystemTime(1111111109_000)
    vi.resetModules()
    const { freshOneTimeCode } = await import('./one-time-code')
    const issuedCodes: string[] = []
    const issueCode = async () => issuedCodes.push(await freshOneTimeCode(PUBLISHED_SECRET))

    void issueCode()
    // This time step ends one second from now.
    await vi.advanceTimersByTimeAsync(900)
    expect(issuedCodes).toEqual([])
    await vi.advanceTimersByTimeAsync(400)
    void issueCode()
    await vi.advanceTimersByTimeAsync(30_000)

    // The RFC's code at 1111111111 seconds, the next step, then a different one.
    expect(issuedCodes).toHaveLength(2)
    expect(issuedCodes[0]).toBe('050471')
    expect(issuedCodes[1]).not.toBe(issuedCodes[0])
  })
})
