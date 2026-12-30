import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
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
  it('shows the signed-in user and logs out', async () => {
    const auth = authValue({ status: 'signed-in', user: approver, hasAnyRole: true })
    renderLayout(auth)

    await userEvent.click(screen.getByRole('button', { name: 'My profile' }))
    expect(screen.getByText('Smith, Jane')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Log out' }))

    expect(auth.logout).toHaveBeenCalledOnce()
  })

  it('toggles between light and dark themes', async () => {
    renderLayout()
    const darkTheme = screen.getByRole('switch', { name: 'Dark theme' })
    expect(darkTheme).not.toBeChecked()

    await userEvent.click(darkTheme)
    expect(darkTheme).toBeChecked()
    expect(document.documentElement).toHaveAttribute('data-carbon-theme', 'g100')
    expect(window.localStorage.getItem('isp.ui.theme')).toBe('g100')

    await userEvent.click(darkTheme)
    expect(document.documentElement).toHaveAttribute('data-carbon-theme', 'white')
  })

  it('collapses the side navigation', async () => {
    renderLayout()

    await userEvent.click(screen.getByRole('button', { name: 'Close menu' }))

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
    expect(screen.getByRole('link', { name: /Interior Selling Price/ })).toHaveAttribute(
      'href',
      '/',
    )
    await userEvent.click(screen.getByRole('button', { name: 'My profile' }))
    expect(screen.getByText('Clerk, One')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Log out' }))
    expect(auth.logout).toHaveBeenCalledOnce()
  })
})
