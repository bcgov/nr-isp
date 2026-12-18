import { InlineNotification } from '@carbon/react'
import { useEffect, useRef } from 'react'
import './AppNotification.scss'

export type NotificationKind = 'error' | 'warning' | 'info' | 'success'

type AppNotificationProps = {
  kind: NotificationKind
  title: string
  subtitle?: string
  /** Use alert for a refusal that stops what the user is doing, and status for everything else. */
  role?: 'status' | 'alert'
  /** Shows a close button. The owner then stops rendering the notification. */
  onClose?: () => void
}

/**
 * A message that stays in the page, panel or dialog it belongs to until its owner removes it. It
 * never times out, so nobody has to read it against a clock. When it appears out of sight, the page,
 * panel or dialog scrolls to it.
 */
const AppNotification = ({
  kind,
  title,
  subtitle,
  role = 'status',
  onClose,
}: AppNotificationProps) => {
  const containerRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    // Optional because jsdom, which runs the component tests, does not implement it.
    containerRef.current?.scrollIntoView?.({ block: 'nearest' })
  }, [])

  return (
    <div ref={containerRef} className="app-notification">
      <InlineNotification
        kind={kind}
        lowContrast
        role={role}
        title={title}
        subtitle={subtitle}
        hideCloseButton={!onClose}
        // Returning false stops Carbon hiding the notification itself, so a later message from the
        // same owner is never swallowed by one that was closed.
        onClose={() => false}
        onCloseButtonClick={onClose}
      />
    </div>
  )
}

export default AppNotification
