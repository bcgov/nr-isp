import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import Layout from '@/components/Layout'
import { approver, authValue, renderWithProviders, submitter } from '@/__tests__/test-utils'

const renderLayout = (
  auth = authValue({ status: 'signed-in', user: approver, hasAnyRole: true }),
) =>
  renderWithProviders(
    <Routes>
      <Route element={<Layout />}>
        <Route path="*" element={<p>page</p>} />
      </Route>
    </Routes>,
    { auth, path: '/mills' },
  )

describe('Layout', () => {
  afterEach(() => vi.restoreAllMocks())

  it('shows the signed-in user and logs out', async () => {
    const auth = authValue({ status: 'signed-in', user: approver, hasAnyRole: true })
    renderLayout(auth)

    expect(screen.getByText('Smith, Jane')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Log out' }))

    expect(auth.logout).toHaveBeenCalledOnce()
  })

  it('toggles between light and dark themes', async () => {
    renderLayout()

    await userEvent.click(screen.getByRole('button', { name: 'Switch to dark theme' }))
    expect(document.documentElement).toHaveAttribute('data-carbon-theme', 'g100')
    expect(window.localStorage.getItem('isp.ui.theme')).toBe('g100')

    await userEvent.click(screen.getByRole('button', { name: 'Switch to light theme' }))
    expect(document.documentElement).toHaveAttribute('data-carbon-theme', 'white')
  })

  it('collapses the side navigation', async () => {
    renderLayout()

    await userEvent.click(screen.getByRole('button', { name: 'Close menu' }))

    expect(screen.getByRole('button', { name: 'Open menu' })).toBeInTheDocument()
  })

  it('starts with the side navigation closed where it would cover the page', () => {
    const matchMedia = window.matchMedia
    vi.spyOn(window, 'matchMedia').mockImplementation((query) => ({
      ...matchMedia(query),
      matches: query.includes('max-width'),
    }))
    renderLayout()

    expect(screen.getByRole('button', { name: 'Open menu' })).toBeInTheDocument()
  })

  it('shows staff the side navigation', () => {
    renderLayout()

    expect(screen.getByRole('navigation', { name: 'Side navigation' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Mill names' })).toHaveAttribute('href', '/mills')
    expect(screen.queryByRole('link', { name: 'Upload mill reports' })).not.toBeInTheDocument()
  })

  it('offers a submitter the upload page and no staff pages', async () => {
    const auth = authValue({ status: 'signed-in', user: submitter, isSubmitter: true })
    renderLayout(auth)

    const navigation = screen.getByRole('navigation', { name: 'Side navigation' })
    const links = within(navigation).getAllByRole('link')
    expect(links.map((link) => link.textContent)).toEqual(['Upload mill reports'])
    expect(links[0]).toHaveAttribute('href', '/upload-mill-reports')
    expect(screen.getByText('Clerk, One')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Interior Selling Price/ })).toHaveAttribute(
      'href',
      '/',
    )
    await userEvent.click(screen.getByRole('button', { name: 'Log out' }))
    expect(auth.logout).toHaveBeenCalledOnce()
  })
})
