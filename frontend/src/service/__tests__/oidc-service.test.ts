import { afterEach, describe, expect, it, vi } from 'vitest'

const loadService = async () => {
  vi.resetModules()
  return import('@/service/oidc-service')
}

describe('oidc-service', () => {
  afterEach(() => {
    window.config = {}
  })

  it('is configured only with an issuer and client ID', async () => {
    window.config = { VITE_OIDC_ISSUER_URI: 'https://sso.example/realms/standard' }
    const service = await loadService()
    expect(service.isOidcConfigured()).toBe(false)

    window.config.VITE_OIDC_CLIENT_ID = 'isp-client'
    expect(service.isOidcConfigured()).toBe(true)
  })

  it('returns no user when login is not configured', async () => {
    window.config = {}
    const service = await loadService()
    await expect(service.getOidcUser()).resolves.toBeNull()
    await expect(service.startOidcLogin('idir')).rejects.toThrow('not configured')
  })

  it('logs off at SiteMinder, which returns to the Keycloak end-session URL', async () => {
    window.config = {
      VITE_OIDC_ISSUER_URI: 'https://sso.example/realms/standard/',
      VITE_OIDC_CLIENT_ID: 'isp-client',
    }
    const service = await loadService()
    const siteMinderUrl = new URL(service.buildEndSessionUrl('id-token'))

    expect(`${siteMinderUrl.origin}${siteMinderUrl.pathname}`).toBe(
      'https://logontest7.gov.bc.ca/clp-cgi/logoff.cgi',
    )
    expect(siteMinderUrl.searchParams.get('retnow')).toBe('1')
    const keycloakUrl = new URL(siteMinderUrl.searchParams.get('returl') ?? '')
    expect(`${keycloakUrl.origin}${keycloakUrl.pathname}`).toBe(
      'https://sso.example/realms/standard/protocol/openid-connect/logout',
    )
    expect(keycloakUrl.searchParams.get('client_id')).toBe('isp-client')
    expect(keycloakUrl.searchParams.get('id_token_hint')).toBe('id-token')
    expect(keycloakUrl.searchParams.get('post_logout_redirect_uri')).toBe(window.location.origin)
  })

  it.each([
    ['https://loginproxy.gov.bc.ca/auth/realms/standard', 'https://logon7.gov.bc.ca'],
    ['https://test.loginproxy.gov.bc.ca/auth/realms/standard', 'https://logontest7.gov.bc.ca'],
    ['https://dev.loginproxy.gov.bc.ca/auth/realms/standard', 'https://logontest7.gov.bc.ca'],
  ])('logs off a %s session at the SiteMinder on %s', async (issuer, siteMinderOrigin) => {
    window.config = { VITE_OIDC_ISSUER_URI: issuer, VITE_OIDC_CLIENT_ID: 'isp-client' }
    const service = await loadService()
    const siteMinderUrl = new URL(service.buildEndSessionUrl())

    expect(siteMinderUrl.origin).toBe(siteMinderOrigin)
    expect(siteMinderUrl.searchParams.get('returl')).toBe(
      `${issuer}/protocol/openid-connect/logout?client_id=isp-client&post_logout_redirect_uri=${encodeURIComponent(window.location.origin)}`,
    )
  })

  it('removes the stored user and leaves for SSO on logout', async () => {
    window.config = {
      VITE_OIDC_ISSUER_URI: 'https://sso.example/realms/standard',
      VITE_OIDC_CLIENT_ID: 'isp-client',
    }
    const service = await loadService()
    const manager = service.getUserManager()
    vi.spyOn(manager, 'getUser').mockResolvedValue(null)
    const removeUser = vi.spyOn(manager, 'removeUser').mockResolvedValue()
    const navigate = vi.fn()

    await service.endOidcSession(navigate)

    expect(removeUser).toHaveBeenCalled()
    expect(navigate).toHaveBeenCalledWith(
      expect.stringMatching(/^https:\/\/logontest7\.gov\.bc\.ca\/clp-cgi\/logoff\.cgi\?/),
    )
    await expect(service.getOidcUser()).resolves.toBeNull()
  })

  it('still leaves for SSO when the stored user cannot be read or removed', async () => {
    window.config = {
      VITE_OIDC_ISSUER_URI: 'https://sso.example/realms/standard',
      VITE_OIDC_CLIENT_ID: 'isp-client',
    }
    const service = await loadService()
    const manager = service.getUserManager()
    vi.spyOn(manager, 'getUser').mockRejectedValue(new SyntaxError('corrupt stored user'))
    vi.spyOn(manager, 'removeUser').mockRejectedValue(new Error('storage unavailable'))
    const navigate = vi.fn()

    await service.endOidcSession(navigate)

    expect(navigate).toHaveBeenCalledExactlyOnceWith(service.buildEndSessionUrl())
  })
})
