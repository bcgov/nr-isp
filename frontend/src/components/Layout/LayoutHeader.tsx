import { Logout } from '@carbon/icons-react'
import {
  Header,
  HeaderGlobalAction,
  HeaderGlobalBar,
  HeaderMenuButton,
  HeaderName,
  SkipToContent,
} from '@carbon/react'
import { Link } from 'react-router-dom'
import HeaderProfile from '@/components/Layout/HeaderProfile'
import { NAVIGATION_ID, NAVIGATION_MENU_BUTTON_ID } from '@/components/Layout/elementIds'
import type { NavigationMenu } from '@/components/Layout/useNavigationMenu'
import { useAuth } from '@/context/auth/useAuth'

type LayoutHeaderProps = {
  /** Omitted for a user with no side navigation. */
  navigationMenu?: NavigationMenu
}

const LayoutHeader = ({ navigationMenu }: LayoutHeaderProps) => {
  const { user, logout } = useAuth()

  return (
    <Header aria-label="Interior Selling Price Application (ISP)" className="isp-header">
      <SkipToContent />
      {navigationMenu && (
        <HeaderMenuButton
          id={NAVIGATION_MENU_BUTTON_ID}
          aria-label={navigationMenu.isOpen ? 'Close menu' : 'Open menu'}
          aria-expanded={navigationMenu.isOpen}
          aria-controls={NAVIGATION_ID}
          isActive={navigationMenu.isOpen}
          isCollapsible
          onClick={navigationMenu.toggle}
        />
      )}
      <HeaderName
        as={Link}
        to="/"
        prefix="ISP"
        // Narrow screens show only the prefix.
        aria-label="ISP Interior Selling Price Application"
        onClick={navigationMenu?.closeOnNarrowScreen}
      >
        Interior Selling Price Application
      </HeaderName>
      <HeaderGlobalBar>
        <span className="isp-header__user">{user?.displayName ?? user?.username}</span>
        <HeaderGlobalAction aria-label="Log out" onClick={() => void logout()}>
          <Logout size={20} />
        </HeaderGlobalAction>
        <HeaderProfile />
      </HeaderGlobalBar>
    </Header>
  )
}

export default LayoutHeader
