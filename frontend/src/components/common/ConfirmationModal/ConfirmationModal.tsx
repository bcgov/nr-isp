import { Button, Loading, Modal } from '@carbon/react'
import { useId, type ReactNode } from 'react'
import AppNotification from '@/components/common/AppNotification/AppNotification'
import { useFocusReturn } from '@/hooks/useFocusReturn'
import './ConfirmationModal.scss'

const PendingIcon = () => <Loading small withOverlay={false} description="" />

type ConfirmationModalProps = {
  /** The question, for example "Are you sure you want to delete this mill?". */
  title: string
  /** What the action applies to and what it does. */
  description: ReactNode
  confirmLabel: string
  /** Replaces the confirm label while the action runs. */
  pendingLabel?: string
  cancelLabel?: string
  isPending?: boolean
  /** Why the last attempt failed. The dialog stays open so the user can try again or cancel. */
  errorTitle?: string
  errorMessage?: string
  onConfirm: () => void
  onClose: () => void
}

/**
 * Asks before an action that cannot be undone. Render it only while it is open. The button that
 * changes nothing takes focus, and the dialog cannot be closed while the action runs.
 */
const ConfirmationModal = ({
  title,
  description,
  confirmLabel,
  pendingLabel = confirmLabel,
  cancelLabel = 'Cancel',
  isPending = false,
  errorTitle = 'Action failed',
  errorMessage,
  onConfirm,
  onClose,
}: ConfirmationModalProps) => {
  const descriptionId = useId()
  useFocusReturn()

  const requestClose = () => {
    if (!isPending) onClose()
  }

  return (
    <Modal
      open
      passiveModal
      size="sm"
      modalHeading={title}
      preventCloseOnClickOutside
      className="confirmation-modal"
      onRequestClose={requestClose}
    >
      <p id={descriptionId} className="confirmation-modal__description">
        {description}
      </p>
      {errorMessage && (
        <AppNotification kind="error" role="alert" title={errorTitle} subtitle={errorMessage} />
      )}
      <div className="confirmation-modal__actions">
        <Button
          kind="tertiary"
          size="md"
          disabled={isPending}
          data-modal-primary-focus
          // Focus starts here, so a screen reader reads what is about to happen along with it.
          aria-describedby={descriptionId}
          onClick={requestClose}
        >
          {cancelLabel}
        </Button>
        <Button
          kind="danger"
          size="md"
          // Not disabled while the action runs, which would drop keyboard focus out of the dialog.
          aria-disabled={isPending}
          renderIcon={isPending ? PendingIcon : undefined}
          onClick={() => {
            if (!isPending) onConfirm()
          }}
        >
          {isPending ? pendingLabel : confirmLabel}
        </Button>
      </div>
    </Modal>
  )
}

export default ConfirmationModal
