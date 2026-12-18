import type { ReactNode } from 'react'
import './TableResultsToolbar.scss'

interface TableResultsToolbarProps {
  /** Leave undefined while there is nothing to count, such as during a first search. */
  totalItems?: number
  isLoading?: boolean
  /** The table's actions, such as an export menu. */
  children?: ReactNode
}

const formatResultCount = (totalItems: number): string =>
  `${totalItems.toLocaleString('en-CA')} result${totalItems === 1 ? '' : 's'} found`

/**
 * The bar above a results table: the result count on the left and the table's actions on the right.
 *
 * The count is a live region. A new page or sort order leaves the count as it was, which on its own
 * would be silent, so screen readers hear that results are loading and then the count again.
 */
const TableResultsToolbar = ({
  totalItems,
  isLoading = false,
  children,
}: TableResultsToolbarProps) => (
  <div className="table-results-toolbar">
    <p className="table-results-toolbar__count" aria-live="polite" aria-atomic="true">
      {isLoading && <span className="cds--visually-hidden">Loading results…</span>}
      {totalItems !== undefined && (
        <span aria-hidden={isLoading || undefined}>{formatResultCount(totalItems)}</span>
      )}
    </p>
    {children && <div className="table-results-toolbar__actions">{children}</div>}
  </div>
)

export default TableResultsToolbar
