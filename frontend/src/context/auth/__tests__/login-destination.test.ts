import { describe, expect, it } from 'vitest'
import {
  clearLoginDestination,
  getLoginDestination,
  setLoginDestination,
} from '@/context/auth/login-destination'

describe('login-destination', () => {
  it.each(['/isp-inbox?status=INB', '/sales-summary/42#lumber', '/%2F%2Fevil.example'])(
    'round-trips the same-origin path %s',
    (destination) => {
      setLoginDestination(destination)
      expect(getLoginDestination()).toBe(destination)
      clearLoginDestination()
      expect(getLoginDestination()).toBeNull()
    },
  )

  it('does not store the home page', () => {
    setLoginDestination('/')
    expect(getLoginDestination()).toBeNull()
  })

  it.each([
    '//evil.example',
    '/\\evil.example',
    '/\t/evil.example',
    '/\n/evil.example',
    'https://evil.example',
    'javascript:alert(1)',
    'relative',
    '/authCallback',
    '/authCallback?code=spent&state=spent',
  ])('ignores the unsafe destination %j', (destination) => {
    window.sessionStorage.setItem('isp.login-destination', destination)
    expect(getLoginDestination()).toBeNull()
  })
})
