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
import {
  NAVIGATION_ITEMS,
  SUBMITTER_NAVIGATION_ITEMS,
  UPLOAD_MILL_REPORTS_PATH,
  isKnownAppPath,
  type NavigationItem,
} from '@/routes/navigation'
import TitledPage from '@/routes/TitledPage'

const MillsPage = lazy(() => import('@/pages/Mills'))
const InboxPage = lazy(() => import('@/pages/Inbox'))
const SearchPage = lazy(() => import('@/pages/Search'))
const UploadMillReportsPage = lazy(() => import('@/pages/UploadMillReports'))

/**
 * Ported pages by navigation path, each loaded on its first visit so the initial bundle stays
 * small. A path without an entry shows the NotPorted placeholder.
 */
const PAGES: Partial<Record<string, ReactElement>> = {
  '/mills': <MillsPage />,
  '/isp-inbox': <InboxPage />,
  '/isp-search': <SearchPage />,
  [UPLOAD_MILL_REPORTS_PATH]: <UploadMillReportsPage />,
}

const titled = (title: string, page: ReactElement) => <TitledPage title={title}>{page}</TitledPage>

const SignedOutRoute = () => {
  const { pathname, search, hash } = useLocation()
  if (pathname === '/' || isKnownAppPath(pathname)) {
    return titled('Log in', <Landing loginDestination={`${pathname}${search}${hash}`} />)
  }
  return titled('Page not found', <NotFound />)
}

/** One route for each page of a side navigation, with the page's label as the browser-tab title. */
const navigationRoutes = (items: NavigationItem[]) =>
  items.map((item) => {
    const page = PAGES[item.path]
    return (
      <Route
        key={item.path}
        path={`${item.path}/*`}
        element={titled(
          item.label,
          page ? (
            <Suspense fallback={<Loading withOverlay={false} description="Loading page…" />}>
              {page}
            </Suspense>
          ) : (
            <NotPorted title={item.label} />
          ),
        )}
      />
    )
  })

// Staff pages exist but are not a submitter's, and the other way round: a deep link to one, kept
// through sign-in, lands on the user's own home rather than claiming the page does not exist.
const OtherPath = () => {
  const { pathname } = useLocation()
  return isKnownAppPath(pathname) ? (
    <Navigate to="/" replace />
  ) : (
    titled('Page not found', <NotFound inLayout />)
  )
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
      {status === 'error' && (
        <Route path="*" element={titled('ISP is unavailable', <SessionError />)} />
      )}
      {status === 'signed-in' && !hasAnyRole && !isSubmitter && (
        <Route path="*" element={titled('No ISP access', <NoAccess />)} />
      )}
      {status === 'signed-in' && isSubmitter && (
        <Route element={<Layout />}>
          <Route index element={titled('Home', <SubmitterHome />)} />
          {navigationRoutes(SUBMITTER_NAVIGATION_ITEMS)}
          <Route path="*" element={<OtherPath />} />
        </Route>
      )}
      {status === 'signed-in' && hasAnyRole && (
        <Route element={<Layout />}>
          <Route index element={titled('Home', <Home />)} />
          {navigationRoutes(NAVIGATION_ITEMS)}
          <Route path="*" element={<OtherPath />} />
        </Route>
      )}
    </Routes>
  )
}

export default AppRoutes
