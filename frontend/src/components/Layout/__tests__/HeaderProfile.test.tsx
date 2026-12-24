import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { approver, authValue, renderWithProviders, submitter } from '@/__tests__/test-utils'
import HeaderProfile from '@/components/Layout/HeaderProfile'
import type { SessionUser } from '@/interfaces/SessionUser'

const renderProfile = (user: SessionUser = approver) => {
  const auth = authValue({ status: 'signed-in', user })
  renderWithProviders(
    <>
      <HeaderProfile />
      <button type="button">On the page</button>
    </>,
    { auth },
  )
  return auth
}

const profileButton = () => screen.getByRole('button', { name: 'My profile' })
const queryPanel = () => screen.queryByRole('region', { name: 'My profile' })

const openPanel = async () => {
  await userEvent.click(profileButton())
  return within(screen.getByRole('region', { name: 'My profile' }))
}

describe('HeaderProfile', () => {
  it.each<[string, SessionUser, string, string]>([
    ['an approver', approver, 'Role: Approver', 'Logged in with IDIR as JSMITH'],
    [
      'an administrator who is also an approver',
      { ...approver, identityProvider: 'azureidir', roles: ['ISP_ADMIN', 'ISP_APPROVER'] },
      'Role: Administrator, Approver',
      'Logged in with IDIR as JSMITH',
    ],
    ['a submitter', submitter, 'Role: Submitter', 'Logged in with Business BCeID as CLERK1'],
  ])('describes %s in plain words', async (_name, user, role, signIn) => {
    renderProfile(user)
    const panel = await openPanel()

    expect(panel.getByText(user.displayName!)).toBeInTheDocument()
    expect(panel.getByText(role)).toBeInTheDocument()
    expect(panel.getByText(signIn)).toBeInTheDocument()
    expect(panel.getByText(user.email!)).toBeInTheDocument()
  })

  it('falls back to the username for a user without a display name or email', async () => {
    renderProfile({ ...approver, displayName: null, email: null })
    const panel = await openPanel()

    expect(panel.getByText('JSMITH')).toBeInTheDocument()
  })

  it('shows nothing without a user', () => {
    renderWithProviders(<HeaderProfile />)

    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('logs out', async () => {
    const auth = renderProfile()
    const panel = await openPanel()

    await userEvent.click(panel.getByRole('button', { name: 'Log out' }))

    expect(auth.logout).toHaveBeenCalledOnce()
  })

  it('says whether the panel is open', async () => {
    renderProfile()
    expect(profileButton()).toHaveAttribute('aria-expanded', 'false')
    expect(queryPanel()).not.toBeInTheDocument()

    await userEvent.click(profileButton())
    expect(profileButton()).toHaveAttribute('aria-expanded', 'true')
    expect(queryPanel()).toBeInTheDocument()

    await userEvent.click(profileButton())
    expect(queryPanel()).not.toBeInTheDocument()
  })

  it('closes from inside and returns the focus to its button', async () => {
    renderProfile()
    let panel = await openPanel()
    await userEvent.click(panel.getByRole('button', { name: 'Close profile' }))
    expect(queryPanel()).not.toBeInTheDocument()
    expect(profileButton()).toHaveFocus()

    panel = await openPanel()
    panel.getByRole('switch', { name: 'Dark theme' }).focus()
    await userEvent.keyboard('{Escape}')
    expect(queryPanel()).not.toBeInTheDocument()
    expect(profileButton()).toHaveFocus()
  })

  it('stays open while the focus moves inside it and closes when the focus leaves', async () => {
    renderProfile()
    const panel = await openPanel()

    await userEvent.tab()
    expect(panel.getByRole('button', { name: 'Close profile' })).toHaveFocus()
    await userEvent.tab()
    expect(panel.getByRole('switch', { name: 'Dark theme' })).toHaveFocus()
    await userEvent.tab()
    expect(panel.getByRole('button', { name: 'Log out' })).toHaveFocus()
    expect(queryPanel()).toBeInTheDocument()

    await userEvent.tab()
    expect(screen.getByRole('button', { name: 'On the page' })).toHaveFocus()
    expect(queryPanel()).not.toBeInTheDocument()
  })

  it('stays open when its text is clicked, and Escape still closes it', async () => {
    renderProfile()
    const panel = await openPanel()

    await userEvent.click(panel.getByText('Role: Approver'))
    expect(queryPanel()).toBeInTheDocument()
    expect(document.body).toHaveFocus()

    await userEvent.keyboard('{Escape}')
    expect(queryPanel()).not.toBeInTheDocument()
    expect(profileButton()).toHaveFocus()
  })

  it('leaves the focus alone when Escape is pressed while closed', async () => {
    renderProfile()
    await openPanel()
    await userEvent.click(profileButton())
    const pageButton = screen.getByRole('button', { name: 'On the page' })
    pageButton.focus()

    await userEvent.keyboard('{Escape}')

    expect(pageButton).toHaveFocus()
  })
})
