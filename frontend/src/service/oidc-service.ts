import { ErrorResponse, UserManager, WebStorageStateStore, type User } from 'oidc-client-ts'
import {
  rememberSignIn,
  rememberTokensReceived,
  wasSignedOutSinceSignIn,
} from '@/context/auth/session-events'
import type { LoginProvider } from '@/context/auth/types'
import { env } from '@/env'

export const AUTH_CALLBACK_PATH = '/authCallback'
export const isOidcConfigured = (): boolean =>
  Boolean(env.VITE_OIDC_ISSUER_URI?.trim() && env.VITE_OIDC_CLIENT_ID?.trim())

let manager: UserManager | undefined
let generation = 0
let signedOut = false
let renewal: Promise<User | null> | undefined
let callback: Promise<User> | undefined
let logout: Promise<void> | undefined

export const getUserManager = (): UserManager => {
  if (!manager) {
    manager = new UserManager({
      authority: env.VITE_OIDC_ISSUER_URI?.trim() ?? '',
      client_id: env.VITE_OIDC_CLIENT_ID?.trim() ?? '',
      redirect_uri: `${window.location.origin}${AUTH_CALLBACK_PATH}`,
      post_logout_redirect_uri: window.location.origin,
      response_type: 'code',
      scope: 'openid profile email',
      // Tokens stay in this tab only, as in nr-lexis.
      userStore: new WebStorageStateStore({ store: window.sessionStorage }),
      stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
      automaticSilentRenew: false,
      loadUserInfo: false,
    })
  }
  return manager
}

class SessionNotRenewableError extends Error {
  constructor() {
    super('The session cannot be renewed.')
    this.name = 'SessionNotRenewableError'
  }
}

// SSO answers invalid_grant when the refresh token is expired or revoked, or its session has ended.
const isRefreshTokenRejected = (error: unknown): boolean =>
  error instanceof ErrorResponse && error.error === 'invalid_grant'

// Whether a renewal failure means the session is over. Anything else, such as a network failure
// or a temporary SSO error, may succeed on a later attempt and must not sign the user out.
export const isSessionEnded = (error: unknown): boolean =>
  error instanceof SessionNotRenewableError || isRefreshTokenRejected(error)

// Startup and API requests share this renewal: a rotating refresh token must never be spent by
// competing callers.
export const getOidcUser = async ({
  forceRefresh = false,
}: { forceRefresh?: boolean } = {}): Promise<User | null> => {
  if (!isOidcConfigured() || signedOut) return null
  const started = generation
  if (renewal) return renewal
  const user = await getUserManager().getUser()
  if (started !== generation || signedOut || !user) return null
  if (!forceRefresh && user.expires_in !== undefined && user.expires_in > 60) return user
  if (renewal) return renewal

  const attempt = (async () => {
    if (!user.refresh_token) throw new SessionNotRenewableError()
    const refreshed = await getUserManager().signinSilent()
    if (started !== generation || signedOut) {
      // oidc-client-ts stores the result before resolving; discard a result that lands after
      // logout as well as refusing to publish it.
      await logout?.catch(() => undefined)
      await getUserManager().removeUser()
      return null
    }
    rememberTokensReceived()
    return refreshed
  })()
  renewal = attempt
  try {
    return await attempt
  } finally {
    if (renewal === attempt) renewal = undefined
  }
}

// The hint sends the user straight to the chosen provider instead of SSO's own provider list. The
// API accepts Business BCeID only as bceidbusiness, so that hint is fixed.
const identityProviderHint = (provider: LoginProvider): string =>
  provider === 'business-bceid' ? 'bceidbusiness' : env.VITE_OIDC_IDIR_HINT?.trim() || 'azureidir'

export const startOidcLogin = async (provider: LoginProvider): Promise<void> => {
  if (!isOidcConfigured()) throw new Error('ISP login is not configured.')
  await renewal?.catch(() => null)
  signedOut = false
  logout = undefined
  await getUserManager().signinRedirect({
    extraQueryParams: { kc_idp_hint: identityProviderHint(provider) },
  })
}

// Shared across React StrictMode remounts: an authorization code is single-use.
export const completeOidcLogin = (): Promise<User> => {
  if (!callback) {
    const started = generation
    callback = (async () => {
      // A tab that was away while its user signed out elsewhere still holds that user's tokens.
      // Coming here must not keep them, whether or not this exchange succeeds.
      if (wasSignedOutSinceSignIn()) await getUserManager().removeUser()
      // Before the tokens are stored, so they are never kept without it.
      rememberSignIn()
      const user = await getUserManager().signinRedirectCallback()
      if (started !== generation || signedOut) {
        await getUserManager().removeUser()
        throw new Error('The session ended during login.')
      }
      rememberTokensReceived()
      return user
    })()
  }
  return callback
}

// Production SSO signs Business BCeID (and SiteMinder IDIR) users in through the production
// SiteMinder; the dev and test realms use the test SiteMinder. Deployments refuse an issuer outside
// their own environment's realm, so the issuer identifies which one this is.
const siteMinderLogoffUrl = (issuer: string): string =>
  issuer.startsWith('https://loginproxy.gov.bc.ca/')
    ? 'https://logon7.gov.bc.ca/clp-cgi/logoff.cgi'
    : 'https://logontest7.gov.bc.ca/clp-cgi/logoff.cgi'

// Built from the configured realm rather than discovered, so sign-out never waits on a network
// request that can fail. Ending the Keycloak session leaves the SiteMinder session behind it, which
// would sign the next person to choose that provider in as this user without a password. So the
// browser logs off at SiteMinder first, and retnow=1 has SiteMinder send it straight on to Keycloak's
// logout, whether or not the user had a SiteMinder session (Azure IDIR users have none).
export const buildEndSessionUrl = (idTokenHint?: string): string => {
  const issuer = env.VITE_OIDC_ISSUER_URI?.trim().replace(/\/+$/, '') ?? ''
  const params = new URLSearchParams({
    client_id: env.VITE_OIDC_CLIENT_ID?.trim() ?? '',
    post_logout_redirect_uri: window.location.origin,
  })
  if (idTokenHint) params.set('id_token_hint', idTokenHint)
  const keycloakLogoutUrl = `${issuer}/protocol/openid-connect/logout?${params}`
  const siteMinderParams = new URLSearchParams({ retnow: '1', returl: keycloakLogoutUrl })
  return `${siteMinderLogoffUrl(issuer)}?${siteMinderParams}`
}

// Resolves once the browser is navigating away, so a renewal that finishes during sign-out can
// still discard what it stored before the page unloads. Unreadable or unremovable tokens don't stop
// it: staying would leave the SiteMinder session open for the next person at this browser. Without
// the hint Keycloak asks the user to confirm.
export const endOidcSession = (
  navigate: (url: string) => void = (url) => window.location.assign(url),
): Promise<void> => {
  if (logout) return logout
  signedOut = true
  generation += 1
  logout = (async () => {
    const user = await getUserManager()
      .getUser()
      .catch(() => null)
    await getUserManager()
      .removeUser()
      .catch(() => undefined)
    try {
      navigate(buildEndSessionUrl(user?.id_token))
    } catch (error) {
      logout = undefined
      throw error
    }
  })()
  return logout
}
