import { AUTH_CALLBACK_PATH } from '@/service/oidc-service'

const LOGIN_DESTINATION_KEY = 'isp.login-destination'

export const clearLoginDestination = (): void => {
  window.sessionStorage.removeItem(LOGIN_DESTINATION_KEY)
}

// A path on this origin other than the callback, which would only repeat a spent code exchange.
// Browsers treat a backslash as a slash and drop tabs and newlines, so "/\evil.example" and
// "/\t/evil.example" would leave the site; resolving against the origin catches anything else.
const isSafeDestination = (destination: string): boolean => {
  if (!destination.startsWith('/') || /[\\\r\n\t]/.test(destination)) return false
  const resolved = new URL(destination, window.location.origin)
  return resolved.origin === window.location.origin && resolved.pathname !== AUTH_CALLBACK_PATH
}

/** A same-origin path saved before sign-in, so deep links survive the SSO round trip. */
export const getLoginDestination = (): string | null => {
  const destination = window.sessionStorage.getItem(LOGIN_DESTINATION_KEY)
  return destination && isSafeDestination(destination) ? destination : null
}

export const setLoginDestination = (destination?: string): void => {
  clearLoginDestination()
  if (destination && destination !== '/') {
    window.sessionStorage.setItem(LOGIN_DESTINATION_KEY, destination)
  }
}
