import type { BrowserContext, Page, Route } from '@playwright/test'

/**
 * A stand-in for BC Gov SSO, SiteMinder and the ISP session endpoint, so sign-in, refresh and
 * sign-out run in a real browser without a real account. Endpoints are matched by path, so the
 * same tests work against the local placeholder issuer and a deployed preview's SSO realm.
 *
 * The browser walks the same steps as with real SSO: authorization redirect with PKCE, code
 * exchange, refresh, then SiteMinder logoff returning to Keycloak logout returning to the app.
 * The mock does not check PKCE or token signatures; the API, not this page, validates tokens.
 */

export type Persona = {
  /** The Keycloak subject. Each persona's tokens are distinct, so requests show whose they are. */
  subject: string
  /** What GET /api/session/me returns for this persona's access token. */
  session: {
    username: string
    displayName: string
    email: string
    identityProvider: 'idir' | 'azureidir' | 'bceidbusiness'
    roles: string[]
    clientNumbers: string[]
  }
}

export const staffApprover: Persona = {
  subject: 'staff-approver@azureidir',
  session: {
    username: 'JSMITH',
    displayName: 'Smith, Jane',
    email: 'jane.smith@example.com',
    identityProvider: 'azureidir',
    roles: ['ISP_APPROVER'],
    clientNumbers: [],
  },
}

export const clientSubmitter: Persona = {
  subject: 'client-submitter@bceidbusiness',
  session: {
    username: 'CLERK1',
    displayName: 'Clerk, One',
    email: 'clerk.one@example.com',
    identityProvider: 'bceidbusiness',
    roles: [],
    clientNumbers: ['00012345', '00067890'],
  },
}

export const bceidWithoutGrant: Persona = {
  subject: 'no-grant@bceidbusiness',
  session: {
    username: 'NOGRANT',
    displayName: 'Grant, No',
    email: 'no.grant@example.com',
    identityProvider: 'bceidbusiness',
    roles: [],
    clientNumbers: [],
  },
}

export type ApiRequest = { path: string; authorization: string | undefined }

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': '*',
  'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
}

const OIDC_PATH = '/protocol/openid-connect'
const SITEMINDER_HOSTS = ['logontest7.gov.bc.ca', 'logon7.gov.bc.ca']

const base64Url = (value: object) => Buffer.from(JSON.stringify(value)).toString('base64url')

const unsignedJwt = (claims: object) =>
  `${base64Url({ alg: 'none', typ: 'JWT' })}.${base64Url(claims)}.unsigned`

// A page that moves on with location.replace, as SSO's redirects leave no history entry behind.
const redirectPage = (route: Route, url: string) =>
  route.fulfill({
    status: 200,
    contentType: 'text/html',
    body: `<!doctype html><title>Mock SSO</title><script>location.replace(${JSON.stringify(url)})</script>`,
  })

const json = (route: Route, status: number, body: object) =>
  route.fulfill({
    status,
    contentType: 'application/json',
    headers: CORS_HEADERS,
    body: JSON.stringify(body),
  })

export class MockSso {
  /** Who the next sign-in authenticates as, whichever provider the user picks. */
  nextPersona: Persona
  /** Makes SSO answer refreshes as it does once its session has ended. */
  rejectRefresh = false

  readonly authorizeUrls: URL[] = []
  readonly tokenGrantTypes: string[] = []
  readonly siteMinderLogoffUrls: URL[] = []
  readonly keycloakLogoutUrls: URL[] = []
  readonly apiRequests: ApiRequest[] = []

  private issuedCount = 0
  private readonly personaByCode = new Map<string, { persona: Persona; nonce: string | null }>()
  private readonly personaByAccessToken = new Map<string, Persona>()
  private readonly personaByRefreshToken = new Map<string, Persona>()

  private constructor(firstPersona: Persona) {
    this.nextPersona = firstPersona
  }

  /** Install it on a browser context, rather than a page, to share one SSO between its tabs. */
  static async install(page: Page | BrowserContext, firstPersona: Persona): Promise<MockSso> {
    const sso = new MockSso(firstPersona)
    await page.route(
      (url) => url.pathname.endsWith('/.well-known/openid-configuration'),
      (route) => sso.metadata(route),
    )
    await page.route(
      (url) => url.pathname.endsWith(`${OIDC_PATH}/auth`),
      (route) => sso.authorize(route),
    )
    await page.route(
      (url) => url.pathname.endsWith(`${OIDC_PATH}/token`),
      (route) => sso.token(route),
    )
    await page.route(
      (url) => url.pathname.endsWith(`${OIDC_PATH}/logout`),
      (route) => sso.keycloakLogout(route),
    )
    await page.route(
      (url) => SITEMINDER_HOSTS.includes(url.hostname) && url.pathname === '/clp-cgi/logoff.cgi',
      (route) => sso.siteMinderLogoff(route),
    )
    await page.route(
      (url) => url.pathname.startsWith('/api/'),
      (route) => sso.api(route),
    )
    return sso
  }

  /** The persona a request's bearer token belongs to, if any. */
  personaFor(authorization: string | undefined): Persona | undefined {
    return this.personaByAccessToken.get(authorization?.replace(/^Bearer /, '') ?? '')
  }

  private metadata(route: Route) {
    const issuer = route
      .request()
      .url()
      .replace(/\/\.well-known\/openid-configuration$/, '')
    return json(route, 200, {
      issuer,
      authorization_endpoint: `${issuer}${OIDC_PATH}/auth`,
      token_endpoint: `${issuer}${OIDC_PATH}/token`,
      end_session_endpoint: `${issuer}${OIDC_PATH}/logout`,
      jwks_uri: `${issuer}${OIDC_PATH}/certs`,
      response_types_supported: ['code'],
      code_challenge_methods_supported: ['S256'],
    })
  }

  private authorize(route: Route) {
    const url = new URL(route.request().url())
    this.authorizeUrls.push(url)
    this.issuedCount += 1
    const code = `code-${this.issuedCount}`
    this.personaByCode.set(code, {
      persona: this.nextPersona,
      nonce: url.searchParams.get('nonce'),
    })
    const callback = new URL(url.searchParams.get('redirect_uri') ?? '')
    callback.searchParams.set('code', code)
    callback.searchParams.set('state', url.searchParams.get('state') ?? '')
    callback.searchParams.set('session_state', `session-${this.issuedCount}`)
    return redirectPage(route, callback.href)
  }

  private token(route: Route) {
    const request = route.request()
    if (request.method() === 'OPTIONS') {
      return route.fulfill({ status: 204, headers: CORS_HEADERS })
    }
    const form = new URLSearchParams(request.postData() ?? '')
    const grantType = form.get('grant_type') ?? ''
    this.tokenGrantTypes.push(grantType)
    const issuer = request.url().replace(new RegExp(`${OIDC_PATH}/token$`), '')
    const clientId = form.get('client_id') ?? ''

    if (grantType === 'authorization_code') {
      const signIn = this.personaByCode.get(form.get('code') ?? '')
      this.personaByCode.delete(form.get('code') ?? '')
      if (!signIn) return json(route, 400, { error: 'invalid_grant' })
      return json(route, 200, this.issueTokens(signIn.persona, issuer, clientId, signIn.nonce))
    }
    if (grantType === 'refresh_token') {
      const persona = this.personaByRefreshToken.get(form.get('refresh_token') ?? '')
      if (!persona || this.rejectRefresh) {
        return json(route, 400, { error: 'invalid_grant', error_description: 'Session not active' })
      }
      return json(route, 200, this.issueTokens(persona, issuer, clientId, null))
    }
    return json(route, 400, { error: 'unsupported_grant_type' })
  }

  private issueTokens(persona: Persona, issuer: string, clientId: string, nonce: string | null) {
    this.issuedCount += 1
    const accessToken = `access-${persona.subject}-${this.issuedCount}`
    const refreshToken = `refresh-${persona.subject}-${this.issuedCount}`
    this.personaByAccessToken.set(accessToken, persona)
    this.personaByRefreshToken.set(refreshToken, persona)
    const now = Math.floor(Date.now() / 1000)
    return {
      access_token: accessToken,
      token_type: 'Bearer',
      expires_in: 300,
      refresh_expires_in: 1800,
      refresh_token: refreshToken,
      scope: 'openid profile email',
      id_token: unsignedJwt({
        iss: issuer,
        aud: clientId,
        azp: clientId,
        sub: persona.subject,
        iat: now,
        exp: now + 300,
        ...(nonce ? { nonce } : {}),
        identity_provider: persona.session.identityProvider,
      }),
    }
  }

  private siteMinderLogoff(route: Route) {
    const url = new URL(route.request().url())
    this.siteMinderLogoffUrls.push(url)
    return redirectPage(route, url.searchParams.get('returl') ?? '')
  }

  private keycloakLogout(route: Route) {
    const url = new URL(route.request().url())
    this.keycloakLogoutUrls.push(url)
    // Ending the SSO session revokes its refresh tokens.
    this.personaByRefreshToken.clear()
    return redirectPage(route, url.searchParams.get('post_logout_redirect_uri') ?? '')
  }

  private api(route: Route) {
    const request = route.request()
    const path = new URL(request.url()).pathname
    const authorization = request.headers()['authorization']
    this.apiRequests.push({ path, authorization })
    if (path === '/api/status') return json(route, 200, { status: 'UP' })
    if (path === '/api/session/me') {
      const persona = this.personaFor(authorization)
      return persona ? json(route, 200, persona.session) : route.fulfill({ status: 401 })
    }
    // No other endpoint is part of these tests; tests assert on apiRequests instead.
    return route.fulfill({ status: 404 })
  }
}
