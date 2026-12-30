import { ChevronDown } from '@carbon/icons-react'
import { SideNavMenuItem } from '@carbon/react'
import { useId, useRef, type KeyboardEvent } from 'react'
import { Link, useLocation } from 'react-router-dom'
import SideNavigationTooltip from '@/components/Layout/SideNavigationTooltip'
import { isPathWithin, type NavigationGroup } from '@/routes/navigation'

type SideNavigationGroupProps = {
  group: NavigationGroup
  isMenuOpen: boolean
  isOpen: boolean
  onToggle: () => void
}

/**
 * A heading of the side navigation that opens to show its pages. While its pages are hidden, the
 * heading itself is marked as holding the current page.
 */
const SideNavigationGroup = ({ group, isMenuOpen, isOpen, onToggle }: SideNavigationGroupProps) => {
  const { label, Icon, items } = group
  const { pathname } = useLocation()
  const buttonRef = useRef<HTMLButtonElement>(null)
  const listId = useId()
  const isExpanded = isMenuOpen && isOpen
  const currentPage = items.find((item) => isPathWithin(pathname, item.path))
  const isHidingCurrentPage = currentPage !== undefined && !isExpanded

  const closeOnEscape = (event: KeyboardEvent) => {
    if (event.key !== 'Escape' || !isExpanded) return
    // The menu itself closes on an Escape that no group has used.
    event.stopPropagation()
    onToggle()
    buttonRef.current?.focus()
  }

  return (
    <li
      className={`cds--side-nav__item cds--side-nav__item--icon${
        isHidingCurrentPage ? ' cds--side-nav__item--active' : ''
      }`}
      onKeyDown={closeOnEscape}
    >
      <SideNavigationTooltip
        isEnabled={!isMenuOpen}
        label={currentPage ? `${label}: ${currentPage.label}` : label}
      >
        {(descriptionId) => (
          <button
            ref={buttonRef}
            type="button"
            className="cds--side-nav__submenu isp-side-navigation__entry"
            aria-label={label}
            aria-expanded={isExpanded}
            aria-controls={listId}
            aria-current={isHidingCurrentPage ? 'true' : undefined}
            aria-describedby={descriptionId}
            onClick={onToggle}
          >
            <span className="cds--side-nav__icon isp-side-navigation__icon" aria-hidden="true">
              <Icon size={20} />
            </span>
            <span className="cds--side-nav__submenu-title isp-side-navigation__label">{label}</span>
            <span className="cds--side-nav__submenu-chevron" aria-hidden="true">
              <ChevronDown size={20} />
            </span>
          </button>
        )}
      </SideNavigationTooltip>
      <ul id={listId} className="cds--side-nav__menu" hidden={!isExpanded}>
        {items.map((item) => (
          <SideNavMenuItem
            key={item.path}
            as={Link}
            to={item.path}
            isActive={item === currentPage}
            aria-current={item === currentPage ? 'page' : undefined}
          >
            {item.label}
          </SideNavMenuItem>
        ))}
      </ul>
    </li>
  )
}

export default SideNavigationGroup
