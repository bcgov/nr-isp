import { act, fireEvent, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { createMemoryRouter, RouterProvider } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { announceSignOut, rememberSignIn } from '@/context/auth/session-events'
import { useDiscardChangesPrompt } from '@/hooks/useDiscardChangesPrompt'

const Editor = () => {
  const [hasChanges, setHasChanges] = useState(false)
  const [isSaving, setIsSaving] = useState(false)
  const [wasSaveRefused, setWasSaveRefused] = useState(false)
  const { requestClose, discardPrompt } = useDiscardChangesPrompt({
    hasChanges,
    isSaving,
    wasSaveRefused,
    discard: () => setHasChanges(false),
  })
  const finishSaving = (isSaved: boolean, isEditorClosed = isSaved) => {
    setIsSaving(false)
    setWasSaveRefused(!isSaved)
    if (isEditorClosed) setHasChanges(false)
  }
  return (
    <>
      <output>{hasChanges ? 'Unsaved changes' : 'No changes'}</output>
      <button type="button" onClick={() => setHasChanges(true)}>
        Change
      </button>
      <button type="button" onClick={() => setIsSaving(true)}>
        Save
      </button>
      <button type="button" onClick={() => finishSaving(true)}>
        Save succeeds
      </button>
      <button type="button" onClick={() => finishSaving(false)}>
        Save fails
      </button>
      <button type="button" onClick={() => finishSaving(false, true)}>
        Save fails and closes the editor
      </button>
      <button type="button" onClick={requestClose}>
        Close editor
      </button>
      {discardPrompt}
    </>
  )
}

const renderEditor = () => {
  const router = createMemoryRouter(
    [
      { path: '/editor', element: <Editor /> },
      { path: '/inbox', element: <p>Inbox page</p> },
    ],
    { initialEntries: ['/editor'] },
  )
  render(<RouterProvider router={router} />)
  return router
}

const click = (name: string) => fireEvent.click(screen.getByRole('button', { name }))

const prompt = () => screen.queryByRole('dialog', { name: 'Discard changes?' })

const goTo = (router: ReturnType<typeof renderEditor>, path: string) =>
  act(async () => router.navigate(path))

const asksBeforeUnload = () => {
  const event = new Event('beforeunload', { cancelable: true })
  window.dispatchEvent(event)
  return event.defaultPrevented
}

describe('useDiscardChangesPrompt', () => {
  it('lets the user close and leave freely when nothing changed', async () => {
    const router = renderEditor()
    click('Close editor')
    expect(prompt()).not.toBeInTheDocument()
    expect(asksBeforeUnload()).toBe(false)

    await goTo(router, '/inbox')
    expect(screen.getByText('Inbox page')).toBeInTheDocument()
  })

  it('asks before closing an editor with changes', () => {
    renderEditor()
    click('Change')
    click('Close editor')
    click('Keep editing')
    expect(screen.getByText('Unsaved changes')).toBeInTheDocument()

    click('Close editor')
    click('Discard changes')
    expect(screen.getByText('No changes')).toBeInTheDocument()
    expect(prompt()).not.toBeInTheDocument()
  })

  it('asks before going to another page, and goes only once the changes are discarded', async () => {
    const router = renderEditor()
    click('Change')
    expect(asksBeforeUnload()).toBe(true)

    await goTo(router, '/inbox')
    click('Keep editing')
    expect(router.state.location.pathname).toBe('/editor')
    expect(screen.getByText('Unsaved changes')).toBeInTheDocument()

    await goTo(router, '/inbox')
    await act(async () => click('Discard changes'))
    expect(screen.getByText('Inbox page')).toBeInTheDocument()
  })

  it('does not hold a change of query on the same page', async () => {
    const router = renderEditor()
    click('Change')
    await goTo(router, '/editor?tab=2')
    expect(prompt()).not.toBeInTheDocument()
    expect(router.state.location.search).toBe('?tab=2')
  })

  it('lets another tab sign out even before the dirty editor unmounts', () => {
    rememberSignIn()
    renderEditor()
    click('Change')
    expect(asksBeforeUnload()).toBe(true)
    announceSignOut()
    expect(asksBeforeUnload()).toBe(false)
  })

  it('holds a page change during a save without asking, then goes once it is saved', async () => {
    const router = renderEditor()
    click('Change')
    click('Save')
    expect(asksBeforeUnload()).toBe(true)

    await goTo(router, '/inbox')
    expect(prompt()).not.toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/editor')

    await act(async () => click('Save succeeds'))
    expect(screen.getByText('Inbox page')).toBeInTheDocument()
  })

  it('stays to show why a save failed when the user left during it', async () => {
    const router = renderEditor()
    click('Change')
    click('Save')
    await goTo(router, '/inbox')
    await act(async () => click('Save fails'))

    expect(router.state.location.pathname).toBe('/editor')
    expect(prompt()).not.toBeInTheDocument()
    expect(screen.getByText('Unsaved changes')).toBeInTheDocument()
  })

  it.each([
    { refusedSave: 'of an unchanged editor', changes: [], outcome: 'Save fails' },
    {
      refusedSave: 'that closes the editor',
      changes: ['Change'],
      outcome: 'Save fails and closes the editor',
    },
  ])('stays after a refused save $refusedSave', async ({ changes, outcome }) => {
    const router = renderEditor()
    changes.forEach(click)
    click('Save')
    await goTo(router, '/inbox')
    await act(async () => click(outcome))

    expect(router.state.location.pathname).toBe('/editor')
    expect(screen.getByText('No changes')).toBeInTheDocument()

    await goTo(router, '/inbox')
    expect(screen.getByText('Inbox page')).toBeInTheDocument()
  })
})
