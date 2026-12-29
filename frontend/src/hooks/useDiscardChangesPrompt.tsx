import { useCallback, useEffect, useState } from 'react'
import { useBeforeUnload, useBlocker } from 'react-router-dom'
import ConfirmationModal from '@/components/common/ConfirmationModal/ConfirmationModal'
import { wasSignedOutSinceSignIn } from '@/context/auth/session-events'

type DiscardChangesPromptOptions = {
  /** The open editor holds changes that closing it would lose. */
  hasChanges: boolean
  /** A save is running, so its changes are already on their way. */
  isSaving: boolean
  /** The last save was refused, whether or not the editor is still open. */
  wasSaveRefused: boolean
  /** Closes the editor without saving. */
  discard: () => void
}

/**
 * Asks before unsaved changes are lost: when the editor is closed, when the user goes to another
 * page of the application, and, in the browser's own words, when they reload or close the tab.
 *
 * Going to another page during a save waits for the result instead. A saved change lets the user
 * go; a refused one keeps them here to see why. Logging out is never held, including a reload
 * triggered by another tab before React unmounts this editor.
 *
 * Call it from the page rather than the editor, so that it outlives the editor a save closes, and
 * render discardPrompt once. It needs a data router such as createBrowserRouter makes.
 */
export const useDiscardChangesPrompt = ({
  hasChanges,
  isSaving,
  wasSaveRefused,
  discard,
}: DiscardChangesPromptOptions) => {
  const [isAskingToClose, setIsAskingToClose] = useState(false)
  const [isWaitingForSave, setIsWaitingForSave] = useState(false)
  const hasWorkToLose = hasChanges || isSaving

  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) =>
      hasWorkToLose && currentLocation.pathname !== nextLocation.pathname,
  )
  const isLeaving = blocker.state === 'blocked'
  if (isLeaving && isSaving && !isWaitingForSave) setIsWaitingForSave(true)
  if (!isLeaving && isWaitingForSave) setIsWaitingForSave(false)

  useEffect(() => {
    if (!isWaitingForSave || isSaving || blocker.state !== 'blocked') return
    if (wasSaveRefused) blocker.reset()
    else blocker.proceed()
  }, [blocker, isSaving, isWaitingForSave, wasSaveRefused])

  useBeforeUnload(
    useCallback(
      (event: BeforeUnloadEvent) => {
        if (hasWorkToLose && !wasSignedOutSinceSignIn()) event.preventDefault()
      },
      [hasWorkToLose],
    ),
  )

  const requestClose = () => {
    if (hasChanges) setIsAskingToClose(true)
    else discard()
  }

  const keepEditing = () => {
    setIsAskingToClose(false)
    if (blocker.state === 'blocked') blocker.reset()
  }

  const discardChanges = () => {
    setIsAskingToClose(false)
    discard()
    if (blocker.state === 'blocked') blocker.proceed()
  }

  const isAsking = isAskingToClose || (isLeaving && !isWaitingForSave && !isSaving)
  const discardPrompt = isAsking && (
    <ConfirmationModal
      title="Discard changes?"
      description="Your changes will be lost."
      cancelLabel="Keep editing"
      confirmLabel="Discard changes"
      onConfirm={discardChanges}
      onClose={keepEditing}
    />
  )

  return { requestClose, discardPrompt }
}
