import { Loading } from '@carbon/react'
import { lazy, Suspense, type ReactElement } from 'react'
import { Navigate, Route, Routes, useLocation } from 'react-router-dom'
import Layout from '@/components/Layout'
import { useAuth } from '@/context/auth/useAuth'
import AuthCallback from '@/pages/AuthCallback'
import Home from '@/pages/Home'
import Landing from '@/pages/Landing'
import NoAccess from '@/pages/NoAccess'
import NotFound from '@/pages/NotFound'
import NotPorted from '@/pages/NotPorted'
import SessionError from '@/pages/SessionError'
import SubmitterHome from '@/pages/SubmitterHome'
import { AUTH_CALLBACK_PATH } from '@/service/oidc-service'
import { NAVIGATION_ITEMS, UPLOAD_MILL_REPORTS_PATH, isKnownAppPath } from '@/routes/navigation'

const UploadMillReportsPage = lazy(() => import('@/pages/UploadMillReports'))
const MillsPage = lazy(() => import('@/pages/Mills'))

/**
 * Ported pages by navigation path, each loaded on its first visit so the initial bundle stays
 * small. A path without an entry shows the NotPorted placeholder.
 */
const PAGES: Partial<Record<string, ReactElement>> = {
  '/mills': <MillsPage />,
}

const SignedOutRoute = () => {
  const { pathname, search, hash } = useLocation()
  if (pathname === '/' || isKnownAppPath(pathname)) {
    return <Landing loginDestination={`${pathname}${search}${hash}`} />
  }
  return <NotFound />
}

// Staff pages exist but are not a submitter's, and the other way round: a deep link to one, kept
// through sign-in, lands on the user's own home rather than claiming the page does not exist.
const OtherPath = () => {
  const { pathname } = useLocation()
  return isKnownAppPath(pathname) ? <Navigate to="/" replace /> : <NotFound inLayout />
}

const AppRoutes = () => {
  const { status, hasAnyRole, isSubmitter } = useAuth()

  if (status === 'loading') {
    return <Loading withOverlay description="Loading session…" />
  }
  if (status === 'signing-out') {
    return <Loading withOverlay description="Logging out…" />
  }

  return (
    <Routes>
      <Route path={AUTH_CALLBACK_PATH} element={<AuthCallback />} />
      {status === 'signed-out' && <Route path="*" element={<SignedOutRoute />} />}
      {status === 'error' && <Route path="*" element={<SessionError />} />}
      {status === 'signed-in' && !hasAnyRole && !isSubmitter && (
        <Route path="*" element={<NoAccess />} />
      )}
      {status === 'signed-in' && isSubmitter && (
        <Route element={<Layout />}>
          <Route index element={<SubmitterHome />} />
          <Route
            path={UPLOAD_MILL_REPORTS_PATH}
            element={
              <Suspense fallback={<Loading withOverlay={false} description="Loading page…" />}>
                <UploadMillReportsPage />
              </Suspense>
            }
          />
          <Route path="*" element={<OtherPath />} />
        </Route>
      )}
      {status === 'signed-in' && hasAnyRole && (
        <Route element={<Layout />}>
          <Route index element={<Home />} />
          {NAVIGATION_ITEMS.map((item) => {
            const page = PAGES[item.path]
            return (
              <Route
                key={item.path}
                path={`${item.path}/*`}
                element={
                  page ? (
                    <Suspense
                      fallback={<Loading withOverlay={false} description="Loading page…" />}
                    >
                      {page}
                    </Suspense>
                  ) : (
                    <NotPorted title={item.label} />
                  )
                }
              />
            )
          })}
          <Route path="*" element={<OtherPath />} />
        </Route>
      )}
    </Routes>
  )
}

export default AppRoutes
