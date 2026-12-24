import { useId, type ComponentProps } from 'react'
import ReusableDataTable from '@/components/common/ReusableDataTable/ReusableDataTable'

const MOST_ROWS_WITHOUT_PAGES = 10

interface ResultTableProps extends Pick<
  ComponentProps<typeof ReusableDataTable>,
  'headers' | 'rows' | 'isSortable' | 'renderCell' | 'getRowClassName'
> {
  title: string
  explanation?: string
  /** What the page controls count, such as "issues". */
  itemName: string
  severity?: 'error' | 'flag'
}

/** One titled table of a file's result. Page controls appear only when there are rows to page. */
const ResultTable = ({
  title,
  explanation,
  itemName,
  severity,
  ...tableProps
}: ResultTableProps) => {
  const titleId = useId()
  return (
    <section
      className={severity ? `isp-upload__card isp-upload__card--${severity}` : 'isp-upload__card'}
      aria-labelledby={titleId}
    >
      <div className="isp-upload__card-header">
        <h3 id={titleId}>{title}</h3>
        {explanation && <p>{explanation}</p>}
      </div>
      {tableProps.rows.length > 0 && (
        <ReusableDataTable
          {...tableProps}
          size="md"
          showPagination={tableProps.rows.length > MOST_ROWS_WITHOUT_PAGES}
          paginationPlacement="bottom"
          paginationItemName={itemName}
        />
      )}
    </section>
  )
}

export default ResultTable
