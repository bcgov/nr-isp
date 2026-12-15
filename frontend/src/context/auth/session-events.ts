export const SESSION_EXPIRED_EVENT = 'isp:session-expired'

export const notifySessionExpired = (): void => {
  window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT))
}

// Sign-out leaves through SSO and returns to the fixed post-logout address, so only a note left in
// this tab tells the landing page that the session ended rather than that the user logged out.
const SESSION_ENDED_KEY = 'isp.session-ended'

export const rememberSessionEnded = (): void => {
  window.sessionStorage.setItem(SESSION_ENDED_KEY, 'true')
}

export const wasSessionEnded = (): boolean =>
  window.sessionStorage.getItem(SESSION_ENDED_KEY) === 'true'

export const forgetSessionEnded = (): void => {
  window.sessionStorage.removeItem(SESSION_ENDED_KEY)
}
