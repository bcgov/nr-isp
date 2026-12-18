import type { Ref } from 'react'
import AppNotification, {
  type NotificationKind,
} from '@/components/common/AppNotification/AppNotification'
import './PageNotifications.scss'

export interface PageNotification {
  id: string
  kind?: NotificationKind
  title?: string
  subtitle?: string
}

interface PageNotificationsProps {
  /** The keyed error map most pages already hold (`Record<rowId, message | null>`). */
  errors?: Record<string, string | null | undefined>
  /** Explicit list, for pages whose messages aren't keyed by row. Wins over `errors`. */
  notifications?: PageNotification[]
  /** Banner heading for a given key. Defaults to 'Error'. */
  titleFor?: (key: string) => string
  onDismiss?: (key: string) => void
  ref?: Ref<HTMLDivElement>
}

/**
 * The one place a page reports what its actions did, successes and failures alike, and the
 * scroll and focus target for useScrollToTopOnError.
 */
const PageNotifications = ({
  errors,
  notifications,
  titleFor,
  onDismiss,
  ref,
}: PageNotificationsProps) => {
  const items: PageNotification[] =
    notifications ??
    Object.entries(errors ?? {})
      .filter(([, message]) => !!message)
      .map(([key, message]) => ({
        id: key,
        title: titleFor?.(key),
        subtitle: message ?? '',
      }))

  // Rendered even when empty so it stays a stable scroll and focus target — pages
  // capture the ref before the first error ever appears.
  return (
    <div ref={ref} tabIndex={-1} className="isp-page-notifications">
      {items.map((item) => (
        <AppNotification
          key={item.id}
          kind={item.kind ?? 'error'}
          title={item.title ?? 'Error'}
          subtitle={item.subtitle}
          onClose={onDismiss ? () => onDismiss(item.id) : undefined}
        />
      ))}
    </div>
  )
}

export default PageNotifications
