import type { BrowserContext, Request } from '@playwright/test'

export type ApiCalls = {
  /** Calls that mean a missing grant or a broken service: 401, 403, 5xx or no connection. */
  failures: string[]
  /** Calls other than GET, each stopped before it left the browser. */
  blockedWrites: string[]
  /** Calls still waiting for an answer. */
  pending: Set<Request>
}

/**
 * Lets only GET calls to the ISP API leave the browser, and records what happens to every call.
 * A request that a service worker answers skips this guard, so the context must block them.
 */
export const guardApiCalls = async (context: BrowserContext, appUrl: string): Promise<ApiCalls> => {
  const calls: ApiCalls = { failures: [], blockedWrites: [], pending: new Set() }
  const appOrigin = new URL(appUrl).origin
  const isApiUrl = (url: URL) => url.origin === appOrigin && url.pathname.startsWith('/api/')
  const isApiCall = (request: Request) => isApiUrl(new URL(request.url()))
  // Without the query string, which can hold what was searched for.
  const describeCall = (request: Request) =>
    `${request.method()} ${new URL(request.url()).pathname}`

  await context.route(isApiUrl, (route) => {
    if (route.request().method() === 'GET') return route.fallback()
    calls.blockedWrites.push(describeCall(route.request()))
    return route.abort('blockedbyclient')
  })
  context.on('request', (request) => {
    if (isApiCall(request)) calls.pending.add(request)
  })
  context.on('requestfinished', (request) => calls.pending.delete(request))
  context.on('requestfailed', (request) => {
    calls.pending.delete(request)
    // ERR_ABORTED is the app or a page change cancelling a request. The writes blocked above fail
    // with ERR_BLOCKED_BY_CLIENT, which Chromium can follow with a suffix.
    const failure = request.failure()?.errorText ?? 'request failed'
    const isExpected =
      failure === 'net::ERR_ABORTED' || failure.startsWith('net::ERR_BLOCKED_BY_CLIENT')
    if (isApiCall(request) && !isExpected) {
      calls.failures.push(`${failure} ${describeCall(request)}`)
    }
  })
  context.on('response', (response) => {
    const status = response.status()
    if (isApiCall(response.request()) && (status === 401 || status === 403 || status >= 500)) {
      calls.failures.push(`${status} ${describeCall(response.request())}`)
    }
  })
  return calls
}
