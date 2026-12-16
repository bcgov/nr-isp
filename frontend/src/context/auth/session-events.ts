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

// Each tab holds its own tokens and pages, so a sign-out has to be announced to the others. A
// channel never receives its own messages: only other tabs hear it.
const signOutChannel = new BroadcastChannel('isp.sign-out')

export const announceSignOut = (): void => signOutChannel.postMessage('signed-out')

/** Calls the listener when another tab signs out; returns how to stop listening. */
export const onSignOutInAnotherTab = (listener: () => void): (() => void) => {
  signOutChannel.addEventListener('message', listener)
  return () => signOutChannel.removeEventListener('message', listener)
}
