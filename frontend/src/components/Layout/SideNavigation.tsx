import { SideNavItems } from '@carbon/react'
import { useState, type KeyboardEvent, type MouseEvent } from 'react'
import { Link, useLocation } from 'react-router-dom'
import {
  MAIN_CONTENT_ID,
  NAVIGATION_ID,
  NAVIGATION_MENU_BUTTON_ID,
} from '@/components/Layout/elementIds'
import SideNavigationGroup from '@/components/Layout/SideNavigationGroup'
import SideNavigationTooltip from '@/components/Layout/SideNavigationTooltip'
import type { NavigationMenu } from '@/components/Layout/useNavigationMenu'
import { isPathWithin, type NavigationEntry } from '@/routes/navigation'

type SideNavigationProps = {
  entries: NavigationEntry[]
  menu: NavigationMenu
}

/** Beside the page: full width when open, a rail of icons when closed. */
const SideNavigation = ({ entries, menu }: SideNavigationProps) => {
  const { isOpen, isNarrowScreen, isOverPage, open, closeOnNarrowScreen } = menu
  const { pathname } = useLocation()

  // A group opens when the user reaches one of its pages, and stays open until it is closed.
  const currentGroup = entries.find(
    (entry) => 'items' in entry && entry.items.some((item) => isPathWithin(pathname, item.path)),
  )?.label
  const [openGroups, setOpenGroups] = useState(currentGroup ? [currentGroup] : [])
  const [lastOpenedFor, setLastOpenedFor] = useState(currentGroup)
  if (currentGroup !== lastOpenedFor) {
    setLastOpenedFor(currentGroup)
    if (currentGroup) setOpenGroups([...openGroups, currentGroup])
  }

  const toggleGroup = (label: string) => {
    // The rail has no room for a group's pages, so the menu opens to show them.
    if (!isOpen) {
      setOpenGroups([label])
      open()
      return
    }
    setOpenGroups((labels) =>
      labels.includes(label)
        ? labels.filter((openLabel) => openLabel !== label)
        : [...labels, label],
    )
  }

  const close = () => {
    closeOnNarrowScreen()
    document.getElementById(NAVIGATION_MENU_BUTTON_ID)?.focus()
  }

  const closeOnEscape = (event: KeyboardEvent) => {
    if (event.key === 'Escape' && isNarrowScreen && isOpen) close()
  }

  const closeAfterNavigating = (event: MouseEvent) => {
    // The router cancels only the clicks it handles, not one that opens a link in a new tab.
    if (!event.defaultPrevented || !isNarrowScreen || !isOpen) return
    closeOnNarrowScreen()
    // The focused link may be about to be hidden, so the focus moves on to the page it opened.
    document.getElementById(MAIN_CONTENT_ID)?.focus({ preventScroll: true })
  }

  return (
    <>
      {isOverPage && (
        <div className="isp-side-navigation__backdrop" aria-hidden="true" onClick={close} />
      )}
      <nav
        id={NAVIGATION_ID}
        className={`cds--side-nav isp-side-navigation${isOpen ? ' cds--side-nav--expanded' : ''}`}
        aria-label="Side navigation"
        onKeyDown={closeOnEscape}
        onClick={closeAfterNavigating}
      >
        <SideNavItems isSideNavExpanded={isOpen}>
          {entries.map((entry) => {
            if ('items' in entry) {
              return (
                <SideNavigationGroup
                  key={entry.label}
                  group={entry}
                  isMenuOpen={isOpen}
                  isOpen={openGroups.includes(entry.label)}
                  onToggle={() => toggleGroup(entry.label)}
                />
              )
            }
            const { path, label, Icon } = entry
            const isCurrentPage = isPathWithin(pathname, path)
            return (
              <li key={path}>
                <SideNavigationTooltip isEnabled={!isOpen} label={label}>
                  {(descriptionId) => (
                    <Link
                      to={path}
                      className={`cds--side-nav__link isp-side-navigation__entry${
                        isCurrentPage ? ' cds--side-nav__link--active' : ''
                      }`}
                      aria-current={isCurrentPage ? 'page' : undefined}
                      aria-label={label}
                      aria-describedby={descriptionId}
                    >
                      <span
                        className="cds--side-nav__icon isp-side-navigation__icon"
                        aria-hidden="true"
                      >
                        <Icon size={20} />
                      </span>
                      <span className="cds--side-nav__link-text isp-side-navigation__label">
                        {label}
                      </span>
                    </Link>
                  )}
                </SideNavigationTooltip>
              </li>
            )
          })}
        </SideNavItems>
      </nav>
    </>
  )
}

export default SideNavigation
