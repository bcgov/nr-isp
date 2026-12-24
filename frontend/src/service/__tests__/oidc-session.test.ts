import { ErrorResponse } from 'oidc-client-ts'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const configure = () => {
  window.config = {
    VITE_OIDC_ISSUER_URI: 'https://sso.example/realms/standard',
    VITE_OIDC_CLIENT_ID: 'isp-client',
  }
}

const loadService = async () => {
  vi.resetModules()
  configure()
  const service = await import('@/service/oidc-service')
  return { service, manager: service.getUserManager() }
}

const storedUser = (overrides: Record<string, unknown> = {}) =>
  ({ access_token: 'stored', refresh_token: 'refresh', expires_in: 300, ...overrides }) as never

describe('oidc-service sessions', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  it('returns a stored token that is not about to expire', async () => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser())
    const signinSilent = vi.spyOn(manager, 'signinSilent')

    await expect(service.getOidcUser()).resolves.toMatchObject({ access_token: 'stored' })
    expect(signinSilent).not.toHaveBeenCalled()
  })

  it('shares one refresh between concurrent callers when the token is expiring', async () => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ expires_in: 30 }))
    const signinSilent = vi
      .spyOn(manager, 'signinSilent')
      .mockResolvedValue(storedUser({ access_token: 'fresh' }))

    const [first, second] = await Promise.all([
      service.getOidcUser(),
      service.getOidcUser({ forceRefresh: true }),
    ])

    expect(first).toMatchObject({ access_token: 'fresh' })
    expect(second).toMatchObject({ access_token: 'fresh' })
    expect(signinSilent).toHaveBeenCalledOnce()
  })

  it('ends a session that has no refresh token', async () => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ refresh_token: undefined }))

    const failure = service.getOidcUser({ forceRefresh: true })

    await expect(failure).rejects.toThrow('cannot be renewed')
    await failure.catch((error) => expect(service.isSessionEnded(error)).toBe(true))
  })

  it('reports a refresh token SSO rejects as an ended session', async () => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ expires_in: 0 }))
    vi.spyOn(manager, 'signinSilent').mockRejectedValue(
      new ErrorResponse({ error: 'invalid_grant' }),
    )

    const failure = service.getOidcUser()

    await expect(failure).rejects.toBeInstanceOf(ErrorResponse)
    await failure.catch((error) => expect(service.isSessionEnded(error)).toBe(true))
  })

  it.each([
    ['a network failure', new Error('network')],
    ['a temporary SSO error', new ErrorResponse({ error: 'temporarily_unavailable' })],
  ])('keeps the session after %s', async (_name, refreshError) => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ expires_in: 0 }))
    vi.spyOn(manager, 'signinSilent').mockRejectedValue(refreshError)
    const removeUser = vi.spyOn(manager, 'removeUser').mockResolvedValue()

    const failure = service.getOidcUser()

    await expect(failure).rejects.toBe(refreshError)
    await failure.catch((error) => expect(service.isSessionEnded(error)).toBe(false))
    expect(removeUser).not.toHaveBeenCalled()
  })

  it('discards a refresh that finishes after sign-out has started', async () => {
    const { service, manager } = await loadService()
    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ expires_in: 0 }))
    let finishRefresh: (user: never) => void = () => undefined
    vi.spyOn(manager, 'signinSilent').mockReturnValue(
      new Promise((resolve) => (finishRefresh = resolve)),
    )
    const removeUser = vi.spyOn(manager, 'removeUser').mockResolvedValue()

    const refresh = service.getOidcUser()
    await vi.waitFor(() => expect(manager.signinSilent).toHaveBeenCalled())
    await service.endOidcSession(vi.fn())
    finishRefresh(storedUser({ access_token: 'late' }))

    await expect(refresh).resolves.toBeNull()
    expect(removeUser).toHaveBeenCalledTimes(2)
  })

  it.each([
    ['idir', undefined, 'azureidir'],
    ['idir', 'idir', 'idir'],
    ['business-bceid', undefined, 'bceidbusiness'],
    ['business-bceid', 'idir', 'bceidbusiness'],
  ] as const)(
    'sends a %s sign-in (IDIR hint setting %s) to SSO with kc_idp_hint %s',
    async (provider, idirHintSetting, expectedHint) => {
      const { service, manager } = await loadService()
      if (idirHintSetting) window.config.VITE_OIDC_IDIR_HINT = idirHintSetting
      const signinRedirect = vi.spyOn(manager, 'signinRedirect').mockResolvedValue()

      await service.startOidcLogin(provider)

      expect(signinRedirect).toHaveBeenCalledWith({
        extraQueryParams: { kc_idp_hint: expectedHint },
      })
    },
  )

  it('exchanges the authorization code only once', async () => {
    const { service, manager } = await loadService()
    const callback = vi
      .spyOn(manager, 'signinRedirectCallback')
      .mockResolvedValue(storedUser({ access_token: 'new' }))

    const [first, second] = await Promise.all([
      service.completeOidcLogin(),
      service.completeOidcLogin(),
    ])

    expect(first).toBe(second)
    expect(callback).toHaveBeenCalledOnce()
  })

  it('does not keep a signed-out user because the tab arrived at the callback', async () => {
    const { service, manager } = await loadService()
    const { announceSignOut, rememberSignIn } = await import('@/context/auth/session-events')
    // This tab signed in, then another tab signed out while it was away.
    rememberSignIn()
    announceSignOut()
    const removeUser = vi.spyOn(manager, 'removeUser').mockResolvedValue()
    vi.spyOn(manager, 'signinRedirectCallback').mockRejectedValue(
      new Error('No matching state found in storage'),
    )

    await expect(service.completeOidcLogin()).rejects.toThrow('No matching state found')
    expect(removeUser).toHaveBeenCalledOnce()
  })

  it('tells the other tabs when it receives tokens, at sign-in and at each renewal', async () => {
    const { service, manager } = await loadService()
    const { haveOtherTabsReceivedTokensSince } = await import('@/context/auth/session-events')
    vi.spyOn(manager, 'signinRedirectCallback').mockResolvedValue(storedUser())

    await service.completeOidcLogin()
    const afterSignIn = window.localStorage.getItem('isp.latest-tokens')
    expect(afterSignIn).toBeTruthy()
    expect(haveOtherTabsReceivedTokensSince()).toBe(false)

    vi.spyOn(manager, 'getUser').mockResolvedValue(storedUser({ expires_in: 0 }))
    vi.spyOn(manager, 'signinSilent').mockResolvedValue(storedUser({ access_token: 'renewed' }))
    await service.getOidcUser()
    expect(window.localStorage.getItem('isp.latest-tokens')).not.toBe(afterSignIn)
    expect(haveOtherTabsReceivedTokensSince()).toBe(false)

    window.localStorage.setItem('isp.latest-tokens', 'received-by-another-tab')
    expect(haveOtherTabsReceivedTokensSince()).toBe(true)
  })

  it('ties a sign-in to this tab, so a later sign-out in another tab ends it', async () => {
    const { service, manager } = await loadService()
    const { announceSignOut, wasSignedOutSinceSignIn } =
      await import('@/context/auth/session-events')
    vi.spyOn(manager, 'signinRedirectCallback').mockResolvedValue(storedUser())
    announceSignOut()

    await service.completeOidcLogin()
    expect(wasSignedOutSinceSignIn()).toBe(false)

    announceSignOut()
    expect(wasSignedOutSinceSignIn()).toBe(true)
  })
})
