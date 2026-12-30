import type { CarbonIconType } from '@carbon/icons-react'
import type { ReactNode } from 'react'
import './EmptyState.scss'

type EmptyStateProps = {
  Icon: CarbonIconType
  title: string
  description: string
  /** What the user can do next. */
  action?: ReactNode
}

/** Fills a page that has nothing to show: what is missing, why, and what to do next. */
const EmptyState = ({ Icon, title, description, action }: EmptyStateProps) => (
  <div className="empty-state">
    <Icon aria-hidden="true" size={48} className="empty-state__icon" />
    <h2 className="empty-state__title">{title}</h2>
    <p className="empty-state__description">{description}</p>
    {action}
  </div>
)

export default EmptyState
