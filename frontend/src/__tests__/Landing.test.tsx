import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { rememberSessionEnded, wasSessionEnded } from '@/context/auth/session-events'
import Landing from '@/pages/Landing'
import { authValue, renderWithProviders } from '@/__tests__/test-utils'

describe('Landing', () => {
  it.each([
    [/log in with idir/i, 'idir'],
    [/log in with business bceid/i, 'business-bceid'],
  ])('starts a %s login and keeps the requested page', async (buttonName, provider) => {
    const auth = authValue()
    renderWithProviders(<Landing loginDestination="/isp-inbox?status=INB" />, { auth })

    await userEvent.click(screen.getByRole('button', { name: buttonName }))

    expect(auth.login).toHaveBeenCalledExactlyOnceWith(provider)
    expect(window.sessionStorage.getItem('isp.login-destination')).toBe('/isp-inbox?status=INB')
  })

  it('reports a login that could not start', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
    const auth = authValue({ login: vi.fn().mockRejectedValue(new Error('boom')) })
    renderWithProviders(<Landing loginDestination="/mills" />, { auth })

    await userEvent.click(screen.getByRole('button', { name: /log in with business bceid/i }))

    expect(await screen.findByText('Unable to start the login flow.')).toBeInTheDocument()
    expect(window.sessionStorage.getItem('isp.login-destination')).toBeNull()
  })

  it('disables login when SSO is not configured', () => {
    renderWithProviders(<Landing />, { auth: authValue({ isConfigured: false }) })

    expect(screen.getByRole('button', { name: /log in with idir/i })).toBeDisabled()
    expect(screen.getByRole('button', { name: /log in with business bceid/i })).toBeDisabled()
    expect(screen.getByText(/not configured for this environment/)).toBeInTheDocument()
  })

  it('says once that the session expired', () => {
    rememberSessionEnded()
    const { unmount } = renderWithProviders(<Landing />)

    expect(screen.getByText("You've been logged out")).toBeInTheDocument()
    expect(screen.getByText(/any unsaved changes were lost/)).toBeInTheDocument()
    expect(wasSessionEnded()).toBe(false)

    unmount()
    renderWithProviders(<Landing />)
    expect(screen.queryByText("You've been logged out")).not.toBeInTheDocument()
  })

  it('lets the user close the message about the expired session', async () => {
    rememberSessionEnded()
    renderWithProviders(<Landing />)

    await userEvent.click(screen.getByRole('button', { name: 'close notification' }))

    expect(screen.queryByText("You've been logged out")).not.toBeInTheDocument()
  })

  it('says nothing about the session after a deliberate logout', () => {
    renderWithProviders(<Landing />)
    expect(screen.queryByText("You've been logged out")).not.toBeInTheDocument()
  })
})
