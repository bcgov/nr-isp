import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { approver, authValue, renderWithProviders } from '@/__tests__/test-utils'
import Layout from '@/components/Layout'

let isNarrowScreen: boolean
let screenWidthListeners: Set<() => void>

const resizeTo = (width: 'wide' | 'narrow') =>
  act(() => {
    isNarrowScreen = width === 'narrow'
    screenWidthListeners.forEach((onChange) => onChange())
  })

const renderStaffLayout = (path = '/mills') =>
  renderWithProviders(
    <Routes>
      <Route element={<Layout />}>
        <Route path="*" element={<p>page</p>} />
      </Route>
    </Routes>,
    { auth: authValue({ status: 'signed-in', user: approver, hasAnyRole: true }), path },
  )

const openMenuButton = () => screen.getByRole('button', { name: 'Open menu' })
const closeMenuButton = () => screen.getByRole('button', { name: 'Close menu' })
const queryNavigation = () => screen.queryByRole('navigation', { name: 'Side navigation' })

describe('SideNavigation', () => {
  beforeEach(() => {
    isNarrowScreen = false
    screenWidthListeners = new Set()
    const matchMedia = window.matchMedia
    vi.spyOn(window, 'matchMedia').mockImplementation((query) =>
      // Carbon watches other widths, which these tests leave alone.
      query.includes('max-width')
        ? ({
            matches: isNarrowScreen,
            addEventListener: (_type: string, onChange: () => void) =>
              screenWidthListeners.add(onChange),
            removeEventListener: (_type: string, onChange: () => void) =>
              screenWidthListeners.delete(onChange),
          } as unknown as MediaQueryList)
        : matchMedia(query),
    )
    Element.prototype.scrollIntoView = vi.fn()
  })

  afterEach(() => {
    vi.restoreAllMocks()
    Reflect.deleteProperty(Element.prototype, 'scrollIntoView')
  })

  it('marks the current page, including its sub-paths', () => {
    renderStaffLayout('/sales-summary/42')

    expect(screen.getByRole('link', { name: 'Sales summary' })).toHaveAttribute(
      'aria-current',
      'page',
    )
    expect(screen.getByRole('link', { name: 'Inbox' })).not.toHaveAttribute('aria-current')
  })

  describe('on a wide screen', () => {
    it('starts open and says so on the menu button', () => {
      renderStaffLayout()

      expect(queryNavigation()).toBeInTheDocument()
      expect(closeMenuButton()).toHaveAttribute('aria-expanded', 'true')
      expect(closeMenuButton()).toHaveAttribute('aria-controls', queryNavigation()?.id)
    })

    it('hides its links from everyone when closed, and stays closed on the next visit', async () => {
      const { unmount } = renderStaffLayout()
      await userEvent.click(closeMenuButton())
      expect(queryNavigation()).not.toBeInTheDocument()
      expect(screen.queryByRole('link', { name: 'Inbox' })).not.toBeInTheDocument()
      expect(openMenuButton()).toHaveAttribute('aria-expanded', 'false')

      unmount()
      renderStaffLayout()
      expect(queryNavigation()).not.toBeInTheDocument()

      await userEvent.click(openMenuButton())
      unmount()
      expect(window.localStorage.getItem('isp.ui.navigation-closed')).toBe('false')
    })

    it('works without storage', async () => {
      const denied = () => {
        throw new Error('storage is blocked')
      }
      vi.spyOn(Storage.prototype, 'getItem').mockImplementation(denied)
      vi.spyOn(Storage.prototype, 'setItem').mockImplementation(denied)
      renderStaffLayout()

      await userEvent.click(closeMenuButton())

      expect(queryNavigation()).not.toBeInTheDocument()
    })

    it('stays open after choosing a page or pressing Escape', async () => {
      renderStaffLayout()

      await userEvent.click(screen.getByRole('link', { name: 'Inbox' }))
      expect(screen.getByRole('link', { name: 'Inbox' })).toHaveAttribute('aria-current', 'page')
      expect(queryNavigation()).toBeInTheDocument()
      expect(screen.getByRole('link', { name: 'Inbox' })).toHaveFocus()

      await userEvent.keyboard('{Escape}')
      expect(queryNavigation()).toBeInTheDocument()
    })
  })

  describe('on a narrow screen', () => {
    beforeEach(() => {
      isNarrowScreen = true
    })

    it('starts closed, opens from the menu button and forgets that it was open', async () => {
      const { unmount } = renderStaffLayout()
      expect(queryNavigation()).not.toBeInTheDocument()

      await userEvent.click(openMenuButton())
      expect(queryNavigation()).toBeInTheDocument()
      expect(Element.prototype.scrollIntoView).toHaveBeenCalledOnce()

      unmount()
      renderStaffLayout()
      expect(queryNavigation()).not.toBeInTheDocument()
    })

    it('closes after choosing a page and moves the focus to that page', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())

      await userEvent.click(screen.getByRole('link', { name: 'Inbox' }))

      expect(queryNavigation()).not.toBeInTheDocument()
      expect(screen.getByRole('main')).toHaveFocus()
    })

    it('stays open when a group is folded or a link opens in a new tab', async () => {
      const user = userEvent.setup()
      renderStaffLayout()
      await user.click(openMenuButton())

      await user.click(screen.getByRole('button', { name: 'Reports' }))
      expect(queryNavigation()).toBeInTheDocument()

      // jsdom cannot open the new tab.
      window.addEventListener('click', (event) => event.preventDefault(), { once: true })
      await user.keyboard('{Control>}')
      await user.click(screen.getByRole('link', { name: 'Inbox' }))
      expect(queryNavigation()).toBeInTheDocument()
    })

    it('closes on Escape, keeps its groups open and returns the focus to the menu button', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())
      screen.getByRole('link', { name: 'Mill names' }).focus()

      await userEvent.keyboard('{Escape}')

      expect(queryNavigation()).not.toBeInTheDocument()
      expect(openMenuButton()).toHaveFocus()
      await userEvent.click(openMenuButton())
      expect(screen.getByRole('button', { name: 'Table Maintenance' })).toHaveAttribute(
        'aria-expanded',
        'true',
      )
    })

    it('closes when the header leads home', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())

      await userEvent.click(screen.getByRole('link', { name: /Interior Selling Price/ }))

      expect(queryNavigation()).not.toBeInTheDocument()
    })
  })

  it('follows the screen as its width changes', () => {
    renderStaffLayout()

    resizeTo('narrow')
    expect(queryNavigation()).not.toBeInTheDocument()

    resizeTo('wide')
    expect(queryNavigation()).toBeInTheDocument()
  })
})
