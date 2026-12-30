import { DesignResearch } from '@carbon/pictograms-react'
import type { ReactNode } from 'react'
import './EmptyState.scss'

type EmptyStateProps = {
  title: string
  description: string
  /** What the user can do next. */
  action?: ReactNode
}

/** Fills a page that has nothing to show: what is missing, why, and what to do next. */
const EmptyState = ({ title, description, action }: EmptyStateProps) => (
  <div className="empty-state">
    <DesignResearch aria-hidden="true" width={48} height={48} className="empty-state__pictogram" />
    <h2 className="empty-state__title">{title}</h2>
    <p className="empty-state__description">{description}</p>
    {action}
  </div>
)

export default EmptyState
