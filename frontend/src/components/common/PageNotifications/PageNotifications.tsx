import type { Ref } from 'react'
import { InlineNotification } from '@carbon/react'

export type PageNotificationKind = 'error' | 'warning' | 'info' | 'success'

export interface PageNotification {
  id: string
  kind?: PageNotificationKind
  title?: string
  subtitle?: string
}

interface PageNotificationsProps {
  /** The keyed error map most pages already hold (`Record<rowId, message | null>`). */
  errors?: Record<string, string | null | undefined>
  /** What the user's last action did, such as a success. Shown below any errors. */
  notifications?: PageNotification[]
  /** Banner heading for a given key. Defaults to 'Error'. */
  titleFor?: (key: string) => string
  onDismiss?: (key: string) => void
  ref?: Ref<HTMLDivElement>
}

/**
 * The one place a page says what its actions did, failures and successes alike, and the scroll and
 * focus target for useScrollToTopOnError. A message stays until it is dismissed or the page removes
 * it, so nobody has to read it against a clock.
 */
const PageNotifications = ({
  errors,
  notifications,
  titleFor,
  onDismiss,
  ref,
}: PageNotificationsProps) => {
  const items: PageNotification[] = [
    ...Object.entries(errors ?? {})
      .filter(([, message]) => !!message)
      .map(([key, message]) => ({
        id: key,
        kind: 'error' as const,
        title: titleFor?.(key) ?? 'Error',
        subtitle: message ?? '',
      })),
    ...(notifications ?? []),
  ]

  // Rendered even when empty so it stays a stable scroll and focus target — pages
  // capture the ref before the first error ever appears.
  return (
    <div ref={ref} tabIndex={-1} className="isp-page-notifications">
      {items.map((item) => (
        <div key={item.id} style={{ marginBottom: '1rem' }}>
          <InlineNotification
            kind={item.kind ?? 'error'}
            title={item.title ?? 'Error'}
            subtitle={item.subtitle}
            onClose={(): void => onDismiss?.(item.id)}
            style={{ maxWidth: '100%' }}
          />
        </div>
      ))}
    </div>
  )
}

export default PageNotifications
