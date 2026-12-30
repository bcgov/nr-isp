import { Content } from '@carbon/react'
import { Outlet, ScrollRestoration, useLocation } from 'react-router-dom'
import LayoutHeader from '@/components/Layout/LayoutHeader'
import PageErrorBoundary from '@/components/Layout/PageErrorBoundary'
import SideNavigation from '@/components/Layout/SideNavigation'
import { MAIN_CONTENT_ID } from '@/components/Layout/elementIds'
import { useNavigationMenu } from '@/components/Layout/useNavigationMenu'
import { useAuth } from '@/context/auth/useAuth'
import { NAVIGATION, SUBMITTER_NAVIGATION } from '@/routes/navigation'
import './Layout.scss'

const Layout = () => {
  const { pathname } = useLocation()
  const { hasAnyRole } = useAuth()
  const navigationMenu = useNavigationMenu()
  // Only staff and submitters reach the layout.
  const entries = hasAnyRole ? NAVIGATION : SUBMITTER_NAVIGATION

  return (
    <>
      <LayoutHeader navigationMenu={navigationMenu} />
      <SideNavigation entries={entries} menu={navigationMenu} />
      <Content
        id={MAIN_CONTENT_ID}
        className="isp-content"
        tabIndex={-1}
        // An open menu over the page hides what has the focus there, so it closes.
        onFocus={navigationMenu.isOverPage ? navigationMenu.closeOnNarrowScreen : undefined}
      >
        <PageErrorBoundary pathname={pathname}>
          <Outlet />
        </PageErrorBoundary>
      </Content>
      {/* Opens each page at its top instead of where the last one was scrolled to. */}
      <ScrollRestoration />
    </>
  )
}

export default Layout
