import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { approver, authValue, renderWithProviders, submitter } from '@/__tests__/test-utils'
import { getMills } from '@/service/mills-service'
import * as OidcService from '@/service/oidc-service'
import AppRoutes from '@/routes/AppRoutes'

vi.mock('@/service/session-service', () => ({
  fetchApiStatus: vi.fn().mockResolvedValue({ status: 'UP' }),
}))
vi.mock('@/service/mills-service', () => ({
  getMills: vi.fn().mockResolvedValue([]),
  getIspSellPriceZoneCodes: vi.fn().mockResolvedValue([]),
}))

const signedIn = authValue({ status: 'signed-in', user: approver, hasAnyRole: true })
const signedInSubmitter = authValue({ status: 'signed-in', user: submitter, isSubmitter: true })
const signedInWithoutAccess = authValue({
  status: 'signed-in',
  user: { ...approver, roles: [] },
})

describe('AppRoutes', () => {
  beforeEach(() => {
    window.sessionStorage.clear()
    vi.mocked(getMills).mockClear()
  })

  it('waits for the session to load', () => {
    renderWithProviders(<AppRoutes />, { auth: authValue({ status: 'loading' }) })
    expect(screen.getByText('Loading session…')).toBeInTheDocument()
  })

  it('hides the previous user while signing out', () => {
    renderWithProviders(<AppRoutes />, {
      auth: authValue({ status: 'signing-out' }),
      path: '/mills',
    })
    expect(screen.getByText('Logging out…')).toBeInTheDocument()
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  })

  it('shows the login page to signed-out visitors', () => {
    renderWithProviders(<AppRoutes />)
    expect(screen.getByRole('heading', { level: 1, name: 'ISP' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /log in with idir/i })).toBeEnabled()
  })

  it('keeps a known deep link as the post-login destination', async () => {
    const auth = authValue()
    renderWithProviders(<AppRoutes />, { auth, path: '/sales-summary/123?tab=lumber' })

    await userEvent.click(screen.getByRole('button', { name: /log in with idir/i }))

    expect(auth.login).toHaveBeenCalledOnce()
    expect(window.sessionStorage.getItem('isp.login-destination')).toBe(
      '/sales-summary/123?tab=lumber',
    )
  })

  it('finishes the login on the path SSO returns to', () => {
    vi.spyOn(OidcService, 'completeOidcLogin').mockReturnValue(new Promise(() => {}))
    renderWithProviders(<AppRoutes />, {
      path: `${OidcService.AUTH_CALLBACK_PATH}?code=code&state=state`,
    })

    expect(screen.getByText('Completing login…')).toBeInTheDocument()
    expect(OidcService.completeOidcLogin).toHaveBeenCalled()
  })

  it('shows not found for unknown signed-out paths', () => {
    renderWithProviders(<AppRoutes />, { path: '/nope' })
    expect(screen.getByRole('heading', { name: '404' })).toBeInTheDocument()
  })

  it('tells signed-in users without an ISP role that they have no access', () => {
    renderWithProviders(<AppRoutes />, {
      auth: authValue({ status: 'signed-in', user: { ...approver, roles: [] } }),
      path: '/mills',
    })
    expect(screen.getByRole('heading', { name: 'No ISP access' })).toBeInTheDocument()
  })

  it('tells a Business BCeID user without a forest client that they have no access', () => {
    renderWithProviders(<AppRoutes />, {
      auth: authValue({ status: 'signed-in', user: { ...submitter, clientNumbers: [] } }),
    })
    expect(screen.getByRole('heading', { name: 'No ISP access' })).toBeInTheDocument()
    expect(screen.getByText(/Business BCeID account is not authorized/)).toBeInTheDocument()
    expect(screen.queryByRole('navigation')).not.toBeInTheDocument()
  })

  it('shows a submitter their forest clients, the upload page and no staff navigation', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedInSubmitter })

    expect(screen.getByRole('heading', { name: 'Welcome, Clerk, One' })).toBeInTheDocument()
    expect(screen.getByText('CLERK1')).toBeInTheDocument()
    expect(screen.getByText('00012345')).toBeInTheDocument()
    expect(screen.getByText('00067890')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Inbox' })).not.toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Mill names' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'My profile' })).toBeInTheDocument()

    const main = screen.getByRole('main')
    await userEvent.click(within(main).getByRole('link', { name: 'Upload mill reports' }))

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Upload mill reports' }),
    ).toBeInTheDocument()
  })

  it.each(['/mills', '/isp-inbox', '/sales-summary/42?tab=lumber', '/r13-report'])(
    'sends a submitter who opens the staff page %s to their home page',
    async (path) => {
      renderWithProviders(<AppRoutes />, { auth: signedInSubmitter, path })

      expect(await screen.findByText('00012345')).toBeInTheDocument()
      expect(screen.queryByText(/not been ported/)).not.toBeInTheDocument()
      expect(getMills).not.toHaveBeenCalled()
    },
  )

  it('sends staff who open the upload page to their home page', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path: '/upload-mill-reports' })

    expect(screen.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeInTheDocument()
    expect(screen.queryByText(/Drag and drop/)).not.toBeInTheDocument()
    expect(await screen.findByText('Available')).toBeInTheDocument()
  })

  it('asks a signed-out visitor to log in before the upload page and returns there', async () => {
    const auth = authValue()
    renderWithProviders(<AppRoutes />, { auth, path: '/upload-mill-reports' })

    expect(screen.queryByText(/Drag and drop/)).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /log in with business bceid/i }))

    expect(window.sessionStorage.getItem('isp.login-destination')).toBe('/upload-mill-reports')
  })

  it('shows not found inside the layout for unknown submitter paths', () => {
    renderWithProviders(<AppRoutes />, { auth: signedInSubmitter, path: '/nope' })
    expect(screen.getByRole('heading', { name: '404' })).toBeInTheDocument()
  })

  it('offers a retry when the session could not be loaded', async () => {
    const auth = authValue({ status: 'error' })
    renderWithProviders(<AppRoutes />, { auth })

    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))

    expect(auth.refresh).toHaveBeenCalledOnce()
  })

  it('shows the home page with the ISP navigation', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn })

    expect(screen.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeInTheDocument()
    expect(screen.getByText('Approver')).toBeInTheDocument()
    expect(await screen.findByText('Available')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Inbox' })).toHaveAttribute('href', '/isp-inbox')
    await userEvent.click(screen.getByRole('button', { name: 'Reports' }))
    expect(screen.getByRole('link', { name: 'R13 - Ad hoc' })).toHaveAttribute(
      'href',
      '/r13-report',
    )
  })

  it('serves ISP paths, including sub-paths, with placeholders until they are ported', () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path: '/sales-summary/42' })
    expect(screen.getByRole('heading', { name: 'Sales summary' })).toBeInTheDocument()
    expect(screen.getByText(/not been ported/)).toBeInTheDocument()
  })

  it('serves ported pages in place of their placeholders', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path: '/mills' })
    expect(await screen.findByRole('heading', { name: 'Mill Table' })).toBeInTheDocument()
    expect(screen.queryByText(/not been ported/)).not.toBeInTheDocument()
  })

  it('shows not found inside the layout for unknown signed-in paths', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path: '/nope' })
    expect(screen.getByRole('heading', { name: '404' })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Back home' }))

    expect(screen.getByRole('heading', { name: 'Welcome, Smith, Jane' })).toBeInTheDocument()
  })

  it.each([
    ['the login page', authValue(), '/isp-inbox', 'Log in - ISP'],
    ['an unknown signed-out path', authValue(), '/nope', 'Page not found - ISP'],
    ['a failed session', authValue({ status: 'error' }), '/', 'ISP is unavailable - ISP'],
    ['a user without access', signedInWithoutAccess, '/', 'No ISP access - ISP'],
    ["a submitter's home", signedInSubmitter, '/', 'Home - ISP'],
    ['an unknown submitter path', signedInSubmitter, '/nope', 'Page not found - ISP'],
    ["a submitter's redirect from a staff page", signedInSubmitter, '/mills', 'Home - ISP'],
    ['the staff home', signedIn, '/', 'Home - ISP'],
    ['a ported page', signedIn, '/mills', 'Mill names - ISP'],
    ['a placeholder and its sub-paths', signedIn, '/sales-summary/42', 'Sales summary - ISP'],
    ['an unknown staff path', signedIn, '/nope', 'Page not found - ISP'],
  ])('names the browser tab for %s', async (_name, auth, path, title) => {
    document.title = 'ISP - Interior Selling Price'
    renderWithProviders(<AppRoutes />, { auth, path })

    await waitFor(() => expect(document.title).toBe(title))
  })

  it('renames the browser tab when the page changes', async () => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path: '/r13-report' })
    expect(document.title).toBe('R13 - Ad hoc - ISP')

    await userEvent.click(screen.getByRole('link', { name: 'Inbox' }))

    expect(document.title).toBe('Inbox - ISP')
  })
})
