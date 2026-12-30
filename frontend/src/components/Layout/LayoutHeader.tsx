import { Header, HeaderGlobalBar, HeaderMenuButton, HeaderName, SkipToContent } from '@carbon/react'
import { Link } from 'react-router-dom'
import HeaderProfile from '@/components/Layout/HeaderProfile'
import ThemeSwitch from '@/components/Layout/ThemeSwitch'
import { NAVIGATION_ID, NAVIGATION_MENU_BUTTON_ID } from '@/components/Layout/elementIds'
import type { NavigationMenu } from '@/components/Layout/useNavigationMenu'

const LayoutHeader = ({ navigationMenu }: { navigationMenu: NavigationMenu }) => (
  <Header aria-label="Interior Selling Price Application (ISP)" className="isp-header">
    <SkipToContent />
    <HeaderMenuButton
      id={NAVIGATION_MENU_BUTTON_ID}
      aria-label={navigationMenu.isOpen ? 'Close menu' : 'Open menu'}
      aria-expanded={navigationMenu.isOpen}
      aria-controls={NAVIGATION_ID}
      isActive={navigationMenu.isOpen}
      isCollapsible
      onClick={navigationMenu.toggle}
    />
    <HeaderName
      as={Link}
      to="/"
      prefix="ISP"
      // Narrow screens show only the prefix.
      aria-label="ISP Interior Selling Price Application"
      onClick={navigationMenu.closeOnNarrowScreen}
    >
      Interior Selling Price Application
    </HeaderName>
    <HeaderGlobalBar>
      <ThemeSwitch />
      <HeaderProfile />
    </HeaderGlobalBar>
  </Header>
)

export default LayoutHeader
