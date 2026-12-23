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

// Each tab holds its own tokens and pages, so a sign-out has to reach the others. It leaves a new
// value in the storage that all tabs share: an open tab hears it change, and a tab that was on another
// site at the time finds it on return. A tab remembers the value it signed in under to tell.
const LATEST_SIGN_OUT_KEY = 'isp.latest-sign-out'
const SIGNED_IN_UNDER_KEY = 'isp.signed-in-under-sign-out'

const latestSignOut = (): string => window.localStorage.getItem(LATEST_SIGN_OUT_KEY) ?? 'none'

export const announceSignOut = (): void =>
  window.localStorage.setItem(LATEST_SIGN_OUT_KEY, window.crypto.randomUUID())

export const rememberSignIn = (): void =>
  window.sessionStorage.setItem(SIGNED_IN_UNDER_KEY, latestSignOut())

/** Whether a tab has signed out since this one signed in. */
export const wasSignedOutSinceSignIn = (): boolean => {
  const signedInUnder = window.sessionStorage.getItem(SIGNED_IN_UNDER_KEY)
  return signedInUnder !== null && signedInUnder !== latestSignOut()
}

/**
 * Clears this tab's storage after a sign-out in another tab, keeping only the note of the sign-out
 * it signed in under. The page that loads next then still sees that a sign-out has happened since,
 * and discards any tokens a renewal already in flight stored before the reload.
 */
export const forgetSessionSignedOutElsewhere = (): void => {
  const signedInUnder = window.sessionStorage.getItem(SIGNED_IN_UNDER_KEY)
  window.sessionStorage.clear()
  if (signedInUnder !== null) window.sessionStorage.setItem(SIGNED_IN_UNDER_KEY, signedInUnder)
}

// SSO refusing a tab's refresh token does not prove the SSO session is over: that token also lapses
// when the tab sits unused while another tab keeps the session alive. Each tab leaves a new value,
// not a secret, in the shared storage whenever it receives tokens, and keeps its own copy, so a tab
// can tell whether another has received tokens since it last did.
const LATEST_TOKENS_KEY = 'isp.latest-tokens'
const OWN_LATEST_TOKENS_KEY = 'isp.own-latest-tokens'

export const rememberTokensReceived = (): void => {
  const receipt = window.crypto.randomUUID()
  window.sessionStorage.setItem(OWN_LATEST_TOKENS_KEY, receipt)
  window.localStorage.setItem(LATEST_TOKENS_KEY, receipt)
}

/** Whether another tab has signed in or renewed its tokens since this tab last did. */
export const haveOtherTabsReceivedTokensSince = (): boolean => {
  const latest = window.localStorage.getItem(LATEST_TOKENS_KEY)
  return latest !== null && latest !== window.sessionStorage.getItem(OWN_LATEST_TOKENS_KEY)
}

/**
 * Calls the listener when another tab signs out; returns how to stop listening. The browser sends
 * storage events only to the other tabs, never to the one that made the change.
 */
export const onSignOutInAnotherTab = (listener: () => void): (() => void) => {
  const onStorage = (event: StorageEvent) => {
    if (event.key === LATEST_SIGN_OUT_KEY) listener()
  }
  window.addEventListener('storage', onStorage)
  return () => window.removeEventListener('storage', onStorage)
}
