import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Link, Route, Routes } from 'react-router-dom'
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
        <Route path="*" element={<Link to="/mills">Elsewhere to Mills</Link>} />
      </Route>
    </Routes>,
    { auth: authValue({ status: 'signed-in', user: approver, hasAnyRole: true }), path },
  )

const openMenuButton = () => screen.getByRole('button', { name: 'Open menu' })
const closeMenuButton = () => screen.getByRole('button', { name: 'Close menu' })
const group = (name: string) => screen.getByRole('button', { name })
const expectClosed = () => expect(openMenuButton()).toHaveAttribute('aria-expanded', 'false')
const expectOpen = () => expect(closeMenuButton()).toHaveAttribute('aria-expanded', 'true')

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
  })

  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('marks the current page, including its sub-paths', () => {
    renderStaffLayout('/sales-summary/42')

    expect(screen.getByRole('link', { name: 'Sales summary' })).toHaveAttribute(
      'aria-current',
      'page',
    )
    expect(screen.getByRole('link', { name: 'Inbox' })).not.toHaveAttribute('aria-current')
  })

  it('opens only the group of the current page, and its heading leads to the others', async () => {
    renderStaffLayout('/mills')
    expect(group('Table maintenance')).toHaveAttribute('aria-expanded', 'true')
    expect(group('Reports')).toHaveAttribute('aria-expanded', 'false')
    expect(screen.queryByRole('link', { name: 'R13 - Ad hoc' })).not.toBeInTheDocument()

    await userEvent.click(group('Reports'))
    await userEvent.click(screen.getByRole('link', { name: 'R13 - Ad hoc' }))
    expect(screen.getByRole('link', { name: 'R13 - Ad hoc' })).toHaveAttribute(
      'aria-current',
      'page',
    )
    expect(group('Table maintenance')).toHaveAttribute('aria-expanded', 'true')
  })

  it('opens the group of a page reached another way', async () => {
    renderStaffLayout('/isp-inbox')
    expect(group('Table maintenance')).toHaveAttribute('aria-expanded', 'false')

    await userEvent.click(screen.getByRole('link', { name: 'Elsewhere to Mills' }))

    expect(screen.getByRole('link', { name: 'Mill names' })).toHaveAttribute('aria-current', 'page')
  })

  it('marks a closed group that holds the current page', async () => {
    renderStaffLayout('/mills')
    expect(group('Table maintenance')).not.toHaveAttribute('aria-current')

    screen.getByRole('link', { name: 'Mill names' }).focus()
    await userEvent.keyboard('{Escape}')

    expect(group('Table maintenance')).toHaveAttribute('aria-expanded', 'false')
    expect(group('Table maintenance')).toHaveAttribute('aria-current', 'true')
    expect(group('Table maintenance')).toHaveFocus()
    expectOpen()
  })

  describe('closed to a rail of icons', () => {
    it('names each icon on hover and keyboard focus', async () => {
      renderStaffLayout('/mills')
      await userEvent.click(closeMenuButton())
      expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()

      await userEvent.hover(screen.getByRole('link', { name: 'Inbox' }))
      expect(screen.getByRole('tooltip')).toHaveTextContent('Inbox')
      await userEvent.unhover(screen.getByRole('link', { name: 'Inbox' }))
      expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()

      act(() => group('Table maintenance').focus())
      expect(screen.getByRole('tooltip')).toHaveTextContent('Table maintenance: Mill names')
      expect(group('Table maintenance')).toHaveAttribute(
        'aria-describedby',
        screen.getByRole('tooltip').id,
      )
      await userEvent.keyboard('{Escape}')
      expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
    })

    it('opens to show the pages of a group', async () => {
      renderStaffLayout('/mills')
      await userEvent.click(closeMenuButton())
      expect(screen.queryByRole('link', { name: 'Mill names' })).not.toBeInTheDocument()

      await userEvent.click(group('Reports'))

      expectOpen()
      expect(group('Reports')).toHaveAttribute('aria-expanded', 'true')
      expect(group('Table maintenance')).toHaveAttribute('aria-expanded', 'false')
      expect(screen.getByRole('link', { name: 'R13 - Ad hoc' })).toBeInTheDocument()
    })
  })

  describe('on a wide screen', () => {
    it('starts open and says so on the menu button', () => {
      renderStaffLayout()

      expectOpen()
      expect(closeMenuButton()).toHaveAttribute(
        'aria-controls',
        screen.getByRole('navigation', { name: 'Side navigation' }).id,
      )
    })

    it('stays closed on the next visit once closed', async () => {
      const { unmount } = renderStaffLayout()
      await userEvent.click(closeMenuButton())
      expectClosed()

      unmount()
      renderStaffLayout()
      expectClosed()

      await userEvent.click(openMenuButton())
      expect(window.localStorage.getItem('isp.ui.navigation-closed')).toBe('false')
    })

    it('stays open after choosing a page or pressing Escape', async () => {
      renderStaffLayout()

      await userEvent.click(screen.getByRole('link', { name: 'Inbox' }))
      expect(screen.getByRole('link', { name: 'Inbox' })).toHaveAttribute('aria-current', 'page')
      expectOpen()
      expect(screen.getByRole('link', { name: 'Inbox' })).toHaveFocus()

      await userEvent.keyboard('{Escape}')
      expectOpen()
    })
  })

  describe('on a narrow screen', () => {
    beforeEach(() => {
      isNarrowScreen = true
    })

    it('starts closed, opens from the menu button and forgets that it was open', async () => {
      const { unmount } = renderStaffLayout()
      expectClosed()

      await userEvent.click(openMenuButton())
      expectOpen()

      unmount()
      renderStaffLayout()
      expectClosed()
    })

    it('closes after choosing a page and moves the focus to that page', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())

      await userEvent.click(screen.getByRole('link', { name: 'Inbox' }))

      expectClosed()
      expect(screen.getByRole('main')).toHaveFocus()
    })

    it('stays open when a group is opened or a link opens in a new tab', async () => {
      const user = userEvent.setup()
      renderStaffLayout()
      await user.click(openMenuButton())

      await user.click(group('Reports'))
      expectOpen()

      // jsdom cannot open the new tab.
      window.addEventListener('click', (event) => event.preventDefault(), { once: true })
      await user.keyboard('{Control>}')
      await user.click(screen.getByRole('link', { name: 'Inbox' }))
      expectOpen()
    })

    it('closes on Escape and returns the focus to the menu button', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())
      screen.getByRole('link', { name: 'Inbox' }).focus()

      await userEvent.keyboard('{Escape}')

      expectClosed()
      expect(openMenuButton()).toHaveFocus()
    })

    it('closes when the page beside it is clicked', async () => {
      const { container } = renderStaffLayout()
      await userEvent.click(openMenuButton())

      await userEvent.click(container.querySelector('.isp-side-navigation__backdrop')!)

      expectClosed()
      expect(container.querySelector('.isp-side-navigation__backdrop')).not.toBeInTheDocument()
    })

    it('closes when the focus moves on to the page behind it', async () => {
      const user = userEvent.setup()
      renderStaffLayout('/isp-inbox')
      await user.click(openMenuButton())
      act(() => group('Reports').focus())
      expectOpen()

      await user.tab()

      expectClosed()
      expect(screen.getByRole('link', { name: 'Elsewhere to Mills' })).toHaveFocus()
    })

    it('closes when the header leads home', async () => {
      renderStaffLayout()
      await userEvent.click(openMenuButton())

      await userEvent.click(screen.getByRole('link', { name: /Interior Selling Price/ }))

      expectClosed()
    })
  })

  it('follows the screen as its width changes', () => {
    renderStaffLayout()

    resizeTo('narrow')
    expectClosed()

    resizeTo('wide')
    expectOpen()
  })
})
