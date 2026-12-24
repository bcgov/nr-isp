import { Content } from '@carbon/react'
import { Outlet, useLocation } from 'react-router-dom'
import LayoutHeader from '@/components/Layout/LayoutHeader'
import PageErrorBoundary from '@/components/Layout/PageErrorBoundary'
import SideNavigation from '@/components/Layout/SideNavigation'
import { MAIN_CONTENT_ID } from '@/components/Layout/elementIds'
import { useNavigationMenu } from '@/components/Layout/useNavigationMenu'
import ToastRegion from '@/components/common/ToastRegion/ToastRegion'
import { useAuth } from '@/context/auth/useAuth'
import { NotificationProvider } from '@/context/notification/NotificationProvider'
import { NAVIGATION, SUBMITTER_NAVIGATION } from '@/routes/navigation'
import './Layout.scss'

const Layout = () => {
  const { pathname } = useLocation()
  const { hasAnyRole } = useAuth()
  const navigationMenu = useNavigationMenu()
  // Only staff and submitters reach the layout.
  const sections = hasAnyRole ? NAVIGATION : SUBMITTER_NAVIGATION

  return (
    <NotificationProvider>
      <LayoutHeader navigationMenu={navigationMenu} />
      <SideNavigation sections={sections} menu={navigationMenu} />
      <Content id={MAIN_CONTENT_ID} className="isp-content" tabIndex={-1}>
        <PageErrorBoundary pathname={pathname}>
          <Outlet />
        </PageErrorBoundary>
      </Content>
      <ToastRegion />
    </NotificationProvider>
  )
}

export default Layout
