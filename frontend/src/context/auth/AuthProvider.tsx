import type { User } from 'oidc-client-ts'
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react'
import { AuthContext } from '@/context/auth/AuthContext'
import {
  announceSignOut,
  forgetSessionSignedOutElsewhere,
  haveOtherTabsReceivedTokensSince,
  onSignOutInAnotherTab,
  rememberSessionEnded,
  SESSION_EXPIRED_EVENT,
  wasSignedOutSinceSignIn,
} from '@/context/auth/session-events'
import type { AuthContextType, AuthStatus } from '@/context/auth/types'
import type { SessionUser } from '@/interfaces/SessionUser'
import { ApiError } from '@/service/api-service'
import {
  AUTH_CALLBACK_PATH,
  endOidcSession,
  getOidcUser,
  isOidcConfigured,
  isSessionEnded,
  startOidcLogin,
} from '@/service/oidc-service'
import { fetchSessionUser } from '@/service/session-service'

export const AuthProvider = ({ children }: { children: ReactNode }) => {
  const isCallback = window.location.pathname === AUTH_CALLBACK_PATH
  const [status, setStatus] = useState<AuthStatus>(isCallback ? 'signed-out' : 'loading')
  const [user, setUser] = useState<SessionUser | null>(null)

  // Every way a session ends comes here, so whoever signs in next finds nothing of this user: the
  // tab's storage (tokens, sign-in state, a saved destination and anything a page kept) is cleared,
  // and SiteMinder and Keycloak both end their sessions. Leaving through them reloads the app, which
  // discards everything held in memory. Repeated calls share the one sign-out.
  const signOut = useCallback(async ({ sessionEnded }: { sessionEnded: boolean }) => {
    // Hide the signed-in pages at once: the SSO redirects take a moment.
    setUser(null)
    setStatus('signing-out')
    announceSignOut()
    try {
      await endOidcSession((endSessionUrl) => {
        window.sessionStorage.clear()
        if (sessionEnded) rememberSessionEnded()
        window.location.assign(endSessionUrl)
      })
    } catch (error) {
      // The tokens are already removed. Without the SSO redirect the user stays here, signed out.
      console.error(error)
      window.sessionStorage.clear()
      setStatus('signed-out')
    }
  }, [])

  // SSO refused this tab's tokens. That ends the session everywhere, unless another tab has received
  // tokens since this one last did: the SSO session is then still in use there and only this tab's
  // refresh token lapsed, so this tab forgets its own copy and leaves the other tab signed in.
  const endRefusedSession = useCallback(async () => {
    if (!haveOtherTabsReceivedTokensSince()) {
      await signOut({ sessionEnded: true })
      return
    }
    window.sessionStorage.clear()
    rememberSessionEnded()
    setUser(null)
    setStatus('signed-out')
  }, [signOut])

  const loadSession = useCallback(async () => {
    // Another tab signed out while this one was away, so its tokens belong to a user who has left,
    // even where they still work. Only forget them: renewing them would fail and sign out of SSO,
    // which could end the session of whoever has signed in since.
    if (wasSignedOutSinceSignIn()) {
      window.sessionStorage.clear()
      setUser(null)
      setStatus('signed-out')
      return
    }
    let oidcUser: User | null
    try {
      oidcUser = await getOidcUser()
    } catch (error) {
      // SSO refusing the refresh token ends the session. Any other failure, such as SSO being
      // unreachable, may pass, so the user can try again with the session intact.
      if (isSessionEnded(error)) await endRefusedSession()
      else setStatus('error')
      return
    }
    if (!oidcUser) {
      setUser(null)
      setStatus('signed-out')
      return
    }
    try {
      setUser(await fetchSessionUser())
      setStatus('signed-in')
    } catch (error) {
      setUser(null)
      // The API rejected the token even after a refresh: the session is over.
      if (error instanceof ApiError && error.status === 401) await endRefusedSession()
      else setStatus('error')
    }
  }, [endRefusedSession])

  useEffect(() => {
    // The callback page finishes the code exchange, then reloads the app.
    if (!isCallback) void loadSession()
  }, [isCallback, loadSession])

  useEffect(() => {
    const onExpired = () => void endRefusedSession()
    window.addEventListener(SESSION_EXPIRED_EVENT, onExpired)
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, onExpired)
  }, [endRefusedSession])

  // The tab that signed out ends the SSO sessions. This one only forgets its own copy, because a
  // second SSO sign-out could end the session of whoever signs in next.
  useEffect(
    () =>
      onSignOutInAnotherTab(() => {
        forgetSessionSignedOutElsewhere()
        setUser(null)
        setStatus('signed-out')
        window.location.reload()
      }),
    [],
  )

  useEffect(() => {
    // A page restored from the back-forward cache still shows whoever was signed in when it was
    // left, even after that user logged out or someone else logged in. Hide it before it is cached,
    // so it stays hidden until the reload shows the current session.
    const onPageHide = (event: PageTransitionEvent) => {
      if (event.persisted) document.documentElement.hidden = true
    }
    const onPageShow = (event: PageTransitionEvent) => {
      if (event.persisted) window.location.reload()
    }
    window.addEventListener('pagehide', onPageHide)
    window.addEventListener('pageshow', onPageShow)
    return () => {
      window.removeEventListener('pagehide', onPageHide)
      window.removeEventListener('pageshow', onPageShow)
    }
  }, [])

  const refresh = useCallback(async () => {
    setStatus('loading')
    await loadSession()
  }, [loadSession])

  const value = useMemo<AuthContextType>(() => {
    const roles = user?.roles ?? []
    const hasAnyRole = roles.length > 0
    return {
      status,
      user,
      isConfigured: isOidcConfigured(),
      hasAnyRole,
      isAdmin: roles.includes('ISP_ADMIN'),
      // The API grants staff roles only to IDIR and client grants only to Business BCeID, so a user
      // never has both; staff pages win if a misconfiguration ever produced both.
      isSubmitter: !hasAnyRole && (user?.clientNumbers ?? []).length > 0,
      login: startOidcLogin,
      logout: () => signOut({ sessionEnded: false }),
      refresh,
    }
  }, [refresh, signOut, status, user])

  return <AuthContext value={value}>{children}</AuthContext>
}
