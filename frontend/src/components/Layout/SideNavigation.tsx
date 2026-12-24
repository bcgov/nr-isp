import { SideNav, SideNavItems, SideNavLink, SideNavMenu, SideNavMenuItem } from '@carbon/react'
import { useEffect, useRef, type KeyboardEvent, type MouseEvent } from 'react'
import { Link, useLocation } from 'react-router-dom'
import {
  MAIN_CONTENT_ID,
  NAVIGATION_ID,
  NAVIGATION_MENU_BUTTON_ID,
} from '@/components/Layout/elementIds'
import type { NavigationMenu } from '@/components/Layout/useNavigationMenu'
import type { NavigationItem, NavigationSection } from '@/routes/navigation'

type SideNavigationProps = {
  sections: NavigationSection[]
  menu: NavigationMenu
}

/** Sits beside the page, or above it on a screen too narrow for both, so it never covers it. */
const SideNavigation = ({ sections, menu }: SideNavigationProps) => {
  const { isOpen, isNarrowScreen, closeOnNarrowScreen } = menu
  const { pathname } = useLocation()
  const navigationRef = useRef<HTMLElement>(null)

  // Above the page, it would open out of sight of someone who has scrolled down.
  useEffect(() => {
    if (isNarrowScreen && isOpen) navigationRef.current?.scrollIntoView()
  }, [isNarrowScreen, isOpen])

  const closeOnEscape = (event: KeyboardEvent) => {
    if (event.key !== 'Escape' || !isNarrowScreen) return
    // Carbon would also collapse the group that holds the focus.
    event.stopPropagation()
    closeOnNarrowScreen()
    document.getElementById(NAVIGATION_MENU_BUTTON_ID)?.focus()
  }

  const closeAfterNavigating = (event: MouseEvent) => {
    // The router cancels only the clicks it handles, not one that opens a link in a new tab.
    if (!event.defaultPrevented || !isNarrowScreen) return
    closeOnNarrowScreen()
    // The focused link is about to be hidden, so the focus moves on to the page it opened.
    document.getElementById(MAIN_CONTENT_ID)?.focus({ preventScroll: true })
  }

  const linkTo = (item: NavigationItem) => {
    const isCurrentPage = pathname === item.path || pathname.startsWith(`${item.path}/`)
    return {
      as: Link,
      to: item.path,
      isActive: isCurrentPage,
      'aria-current': isCurrentPage ? ('page' as const) : undefined,
    }
  }

  return (
    <SideNav
      ref={navigationRef}
      id={NAVIGATION_ID}
      className="isp-side-navigation"
      aria-label="Side navigation"
      hidden={!isOpen}
      expanded
      isFixedNav
      addFocusListeners={false}
      onKeyDownCapture={closeOnEscape}
      onClick={closeAfterNavigating}
    >
      <SideNavItems>
        {sections.map((section) =>
          section.label ? (
            <SideNavMenu key={section.label} title={section.label} defaultExpanded>
              {section.items.map((item) => (
                <SideNavMenuItem key={item.path} {...linkTo(item)}>
                  {item.label}
                </SideNavMenuItem>
              ))}
            </SideNavMenu>
          ) : (
            section.items.map((item) => (
              <SideNavLink key={item.path} {...linkTo(item)}>
                {item.label}
              </SideNavLink>
            ))
          ),
        )}
      </SideNavItems>
    </SideNav>
  )
}

export default SideNavigation
