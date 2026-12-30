import {
  DesignResearch,
  Summit,
  UserSearch,
  type CarbonPictogramType,
} from '@carbon/pictograms-react'
import './TableEmptyState.scss'

export type TableStateType = 'initial' | 'no-results' | 'error'

const config: Record<
  TableStateType,
  { label: string; description: string; Pictogram: CarbonPictogramType }
> = {
  initial: {
    label: 'Your search results will appear here.',
    description: 'Set your filters, then select Search.',
    Pictogram: Summit,
  },
  error: {
    label: 'Something went wrong',
    description: 'An error occurred while loading data. Please try again.',
    Pictogram: DesignResearch,
  },
  'no-results': {
    label: 'No results found',
    description: 'Try adjusting your search criteria.',
    Pictogram: UserSearch,
  },
}

const TableEmptyState = ({ tableState }: { tableState: TableStateType }) => {
  const { label, description, Pictogram } = config[tableState]
  return (
    <div className="table-empty-state">
      <Pictogram
        aria-hidden="true"
        width={48}
        height={48}
        className="table-empty-state__pictogram"
      />
      <p className="table-empty-state__label">{label}</p>
      <p className="table-empty-state__description">{description}</p>
    </div>
  )
}

export default TableEmptyState
