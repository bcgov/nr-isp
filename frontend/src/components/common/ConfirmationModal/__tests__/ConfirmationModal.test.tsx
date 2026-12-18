import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import ConfirmationModal from '@/components/common/ConfirmationModal/ConfirmationModal'

const renderModal = (props: Partial<Parameters<typeof ConfirmationModal>[0]> = {}) => {
  const onConfirm = vi.fn()
  const onClose = vi.fn()
  render(
    <ConfirmationModal
      title="Delete this record?"
      description="Record 7 will be deleted."
      confirmLabel="Delete"
      pendingLabel="Deleting…"
      onConfirm={onConfirm}
      onClose={onClose}
      {...props}
    />,
  )
  return { onConfirm, onClose }
}

describe('ConfirmationModal', () => {
  it('starts on the button that changes nothing, described by what the action does', () => {
    const { onConfirm, onClose } = renderModal()
    const cancel = screen.getByRole('button', { name: 'Cancel' })

    expect(cancel).toHaveFocus()
    expect(cancel).toHaveAccessibleDescription('Record 7 will be deleted.')
    fireEvent.click(cancel)
    expect(onClose).toHaveBeenCalledOnce()
    expect(onConfirm).not.toHaveBeenCalled()
  })

  it('cannot be confirmed twice or closed while the action runs', () => {
    const { onConfirm, onClose } = renderModal({ isPending: true })

    fireEvent.click(screen.getByRole('button', { name: /Deleting…/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Close' }))

    expect(screen.getByRole('button', { name: 'Cancel' })).toBeDisabled()
    expect(onConfirm).not.toHaveBeenCalled()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('announces why the last attempt failed and offers another', () => {
    const { onConfirm } = renderModal({
      errorTitle: 'Record not deleted',
      errorMessage: 'It is in use.',
    })

    expect(screen.getByRole('alert')).toHaveTextContent('Record not deletedIt is in use.')
    fireEvent.click(screen.getByRole('button', { name: 'Delete' }))
    expect(onConfirm).toHaveBeenCalledOnce()
  })
})
