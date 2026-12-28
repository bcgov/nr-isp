import { act, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AuthProvider } from '@/context/auth/AuthProvider'
import {
  announceSignOut,
  notifySessionExpired,
  rememberSignIn,
  rememberTokensReceived,
  wasSessionEnded,
  wasSignedOutSinceSignIn,
} from '@/context/auth/session-events'
import { useAuth } from '@/context/auth/useAuth'
import { ApiError } from '@/service/api-service'
import { endOidcSession, getOidcUser, isSessionEnded } from '@/service/oidc-service'
import { fetchSessionUser } from '@/service/session-service'
import { approver, submitter } from '@/__tests__/test-utils'

vi.mock('@/service/oidc-service', () => ({
  AUTH_CALLBACK_PATH: '/authCallback',
  endOidcSession: vi.fn(),
  getOidcUser: vi.fn(),
  isOidcConfigured: vi.fn(() => true),
  isSessionEnded: vi.fn(),
  startOidcLogin: vi.fn(),
}))
vi.mock('@/service/session-service', () => ({ fetchSessionUser: vi.fn() }))

const SSO_LOGOUT_URL = 'https://logontest7.gov.bc.ca/clp-cgi/logoff.cgi?retnow=1'

const Probe = () => {
  const { status, hasAnyRole, isAdmin, isSubmitter, user, refresh, logout } = useAuth()
  return (
    <>
      <p>status:{status}</p>
      <p>roles:{String(hasAnyRole)}</p>
      <p>admin:{String(isAdmin)}</p>
      <p>submitter:{String(isSubmitter)}</p>
      <p>user:{user?.username ?? 'none'}</p>
      <button onClick={() => void refresh()}>refresh</button>
      <button onClick={() => void logout()}>logout</button>
    </>
  )
}

const renderProvider = () =>
  render(
    <AuthProvider>
      <Probe />
    </AuthProvider>,
  )

const assign = vi.fn()
const reload = vi.fn()

describe('AuthProvider', () => {
  beforeEach(() => {
    vi.stubGlobal('location', { ...window.location, assign, reload })
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
    vi.mocked(getOidcUser).mockResolvedValue({ access_token: 'token' } as never)
    vi.mocked(isSessionEnded).mockReturnValue(false)
    vi.mocked(fetchSessionUser).mockResolvedValue(approver)
    vi.mocked(endOidcSession).mockImplementation(async (navigate) => navigate?.(SSO_LOGOUT_URL))
  })

  afterEach(() => {
    document.documentElement.hidden = false
    vi.unstubAllGlobals()
    vi.clearAllMocks()
  })

  it('is signed out without a stored SSO session', async () => {
    vi.mocked(getOidcUser).mockResolvedValue(null)
    renderProvider()
    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(fetchSessionUser).not.toHaveBeenCalled()
  })

  it('loads the ISP session for a stored SSO session', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    expect(screen.getByText('user:JSMITH')).toBeInTheDocument()
    expect(screen.getByText('roles:true')).toBeInTheDocument()
    expect(screen.getByText('admin:false')).toBeInTheDocument()
    expect(screen.getByText('submitter:false')).toBeInTheDocument()
  })

  it.each([
    ['a staff user', approver, { roles: true, submitter: false }],
    ['an IDIR admin', { ...approver, roles: ['ISP_ADMIN'] }, { roles: true, submitter: false }],
    ['a submitter', submitter, { roles: false, submitter: true }],
    ['an IDIR user with no role', { ...approver, roles: [] }, { roles: false, submitter: false }],
    [
      'a BCeID user with no client',
      { ...submitter, clientNumbers: [] },
      { roles: false, submitter: false },
    ],
    [
      'a user with both, which the API never produces',
      { ...approver, clientNumbers: ['00012345'] },
      { roles: true, submitter: false },
    ],
  ] as const)('classifies %s', async (_name, sessionUser, expected) => {
    vi.mocked(fetchSessionUser).mockResolvedValue(sessionUser as never)
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    expect(screen.getByText(`roles:${expected.roles}`)).toBeInTheDocument()
    expect(screen.getByText(`submitter:${expected.submitter}`)).toBeInTheDocument()
  })

  it('ends the whole SSO session when the API rejects the token after a refresh', async () => {
    vi.mocked(fetchSessionUser).mockRejectedValue(new ApiError(401, 'unauthorized'))
    renderProvider()

    await waitFor(() => expect(assign).toHaveBeenCalledWith(SSO_LOGOUT_URL))
    expect(screen.getByText('status:signing-out')).toBeInTheDocument()
    expect(wasSessionEnded()).toBe(true)
  })

  it('offers a retry when the API fails for another reason', async () => {
    vi.mocked(fetchSessionUser).mockRejectedValueOnce(new ApiError(503, 'unavailable'))
    renderProvider()
    expect(await screen.findByText('status:error')).toBeInTheDocument()
    expect(endOidcSession).not.toHaveBeenCalled()

    act(() => screen.getByRole('button', { name: 'refresh' }).click())
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
  })

  it('ends the whole SSO session when SSO refuses the stored refresh token', async () => {
    vi.mocked(getOidcUser).mockRejectedValue(new Error('invalid_grant'))
    vi.mocked(isSessionEnded).mockReturnValue(true)
    renderProvider()

    await waitFor(() => expect(assign).toHaveBeenCalledWith(SSO_LOGOUT_URL))
    expect(wasSessionEnded()).toBe(true)
    expect(fetchSessionUser).not.toHaveBeenCalled()
  })

  it('forgets only its own session when its tokens lapsed while another tab stayed signed in', async () => {
    rememberTokensReceived()
    window.localStorage.setItem('isp.latest-tokens', 'received-by-another-tab-since')
    window.sessionStorage.setItem('oidc.user:issuer:client', '{"access_token":"lapsed"}')
    vi.mocked(getOidcUser).mockRejectedValue(new Error('invalid_grant'))
    vi.mocked(isSessionEnded).mockReturnValue(true)

    renderProvider()

    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(window.sessionStorage.getItem('oidc.user:issuer:client')).toBeNull()
    expect(wasSessionEnded()).toBe(true)
    // The other tab's session is left alone: no SSO sign-out and nothing announced.
    expect(endOidcSession).not.toHaveBeenCalled()
    expect(assign).not.toHaveBeenCalled()
    expect(window.localStorage.getItem('isp.latest-sign-out')).toBeNull()
  })

  it('ends the whole SSO session when its tokens lapse and no other tab has newer ones', async () => {
    window.localStorage.setItem('isp.latest-tokens', 'received-by-another-tab-before')
    rememberTokensReceived()
    vi.mocked(getOidcUser).mockRejectedValue(new Error('invalid_grant'))
    vi.mocked(isSessionEnded).mockReturnValue(true)

    renderProvider()

    await waitFor(() => expect(assign).toHaveBeenCalledWith(SSO_LOGOUT_URL))
    expect(window.localStorage.getItem('isp.latest-sign-out')).toBeTruthy()
  })

  it('forgets only its own session when a request finds it expired but another tab is signed in', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    window.localStorage.setItem('isp.latest-tokens', 'received-by-another-tab-since')

    act(() => notifySessionExpired())

    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(screen.getByText('user:none')).toBeInTheDocument()
    expect(wasSessionEnded()).toBe(true)
    expect(endOidcSession).not.toHaveBeenCalled()
  })

  it('keeps the session for a retry when SSO cannot be reached', async () => {
    vi.mocked(getOidcUser).mockRejectedValueOnce(new Error('network'))
    renderProvider()

    expect(await screen.findByText('status:error')).toBeInTheDocument()
    expect(endOidcSession).not.toHaveBeenCalled()
    act(() => screen.getByRole('button', { name: 'refresh' }).click())
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
  })

  it('forgets everything the user left in the tab when they log out', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    window.sessionStorage.setItem('oidc.user:issuer:client', '{"access_token":"previous"}')
    window.sessionStorage.setItem('isp.login-destination', '/isp-inbox')
    window.sessionStorage.setItem('isp.page-state', 'previous user filters')

    act(() => screen.getByRole('button', { name: 'logout' }).click())

    await waitFor(() => expect(assign).toHaveBeenCalledWith(SSO_LOGOUT_URL))
    expect(screen.getByText('status:signing-out')).toBeInTheDocument()
    expect(screen.getByText('user:none')).toBeInTheDocument()
    expect(window.sessionStorage.length).toBe(0)
    expect(wasSessionEnded()).toBe(false)
  })

  it('ends the whole SSO session and says so when a request finds it expired', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    window.sessionStorage.setItem('isp.page-state', 'previous user filters')

    act(() => notifySessionExpired())

    await waitFor(() => expect(assign).toHaveBeenCalledWith(SSO_LOGOUT_URL))
    expect(screen.getByText('user:none')).toBeInTheDocument()
    expect(window.sessionStorage.getItem('isp.page-state')).toBeNull()
    expect(wasSessionEnded()).toBe(true)
  })

  it('signs out of ISP even when SSO sign-out cannot start', async () => {
    vi.mocked(endOidcSession).mockRejectedValue(new Error('storage unavailable'))
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    window.sessionStorage.setItem('isp.page-state', 'previous user filters')

    act(() => screen.getByRole('button', { name: 'logout' }).click())

    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(screen.getByText('user:none')).toBeInTheDocument()
    expect(window.sessionStorage.length).toBe(0)
    expect(assign).not.toHaveBeenCalled()
  })

  it('leaves a new value for the other tabs each time a user logs out', async () => {
    announceSignOut()
    const previousSignOut = window.localStorage.getItem('isp.latest-sign-out')
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()

    act(() => screen.getByRole('button', { name: 'logout' }).click())

    await waitFor(() => expect(assign).toHaveBeenCalledOnce())
    expect(window.localStorage.getItem('isp.latest-sign-out')).toBeTruthy()
    expect(window.localStorage.getItem('isp.latest-sign-out')).not.toBe(previousSignOut)
  })

  it('forgets the user when another tab signed out while this one was away', async () => {
    rememberSignIn()
    window.sessionStorage.setItem('oidc.user:issuer:client', '{"access_token":"previous"}')
    announceSignOut()

    renderProvider()

    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(window.sessionStorage.length).toBe(0)
    expect(getOidcUser).not.toHaveBeenCalled()
    expect(fetchSessionUser).not.toHaveBeenCalled()
    expect(endOidcSession).not.toHaveBeenCalled()
  })

  it('keeps a user who signed in after the latest sign-out', async () => {
    announceSignOut()
    rememberSignIn()

    renderProvider()

    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
  })

  it('forgets the user when another tab signs out, without ending the SSO session again', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()
    window.sessionStorage.setItem('oidc.user:issuer:client', '{"access_token":"previous"}')

    window.dispatchEvent(new StorageEvent('storage', { key: 'another-key' }))
    expect(reload).not.toHaveBeenCalled()
    act(() => {
      window.dispatchEvent(new StorageEvent('storage', { key: 'isp.latest-sign-out' }))
    })

    expect(reload).toHaveBeenCalledOnce()
    expect(screen.getByText('status:signed-out')).toBeInTheDocument()
    expect(screen.getByText('user:none')).toBeInTheDocument()
    expect(window.sessionStorage.length).toBe(0)
    expect(endOidcSession).not.toHaveBeenCalled()
  })

  it('stays signed out after the reload even if a renewal stored tokens in between', async () => {
    rememberSignIn()
    const view = renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()

    announceSignOut()
    act(() => {
      window.dispatchEvent(new StorageEvent('storage', { key: 'isp.latest-sign-out' }))
    })
    expect(reload).toHaveBeenCalledOnce()
    // A renewal that was already in flight stores its tokens before the page reloads.
    window.sessionStorage.setItem('oidc.user:issuer:client', '{"access_token":"late"}')
    expect(wasSignedOutSinceSignIn()).toBe(true)

    // The reloaded page.
    view.unmount()
    vi.mocked(getOidcUser).mockClear()
    renderProvider()

    expect(await screen.findByText('status:signed-out')).toBeInTheDocument()
    expect(window.sessionStorage.length).toBe(0)
    expect(getOidcUser).not.toHaveBeenCalled()
  })

  it('hides a page before the browser keeps it for the back button', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()

    window.dispatchEvent(new PageTransitionEvent('pagehide', { persisted: false }))
    expect(document.documentElement.hidden).toBe(false)

    window.dispatchEvent(new PageTransitionEvent('pagehide', { persisted: true }))
    expect(document.documentElement.hidden).toBe(true)
  })

  it('reloads a page restored from the back-forward cache', async () => {
    renderProvider()
    expect(await screen.findByText('status:signed-in')).toBeInTheDocument()

    window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: false }))
    expect(reload).not.toHaveBeenCalled()

    window.dispatchEvent(new PageTransitionEvent('pageshow', { persisted: true }))
    expect(reload).toHaveBeenCalledOnce()
  })
})
