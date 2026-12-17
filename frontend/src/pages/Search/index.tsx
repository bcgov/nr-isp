import type { SearchSubmission } from '@/interfaces/SubmissionList'
import SubmissionListPage, {
  leadingColumns,
  trailingColumns,
  type SubmissionListColumn,
} from '@/pages/SubmissionList/SubmissionListPage'

const COLUMNS: SubmissionListColumn<SearchSubmission>[] = [
  ...leadingColumns<SearchSubmission>(),
  {
    key: 'millReportStatusCode',
    header: 'Report Status',
    isSortable: true,
    render: (row) => row.millReportStatusCode,
  },
  ...trailingColumns<SearchSubmission>(),
  {
    key: 'millReportUpdateUserid',
    header: 'Modified By',
    isSortable: true,
    render: (row) => row.millReportUpdateUserid,
  },
]

/** Mill reports by mill, zone, report status and month. */
const SearchPage = () => (
  <SubmissionListPage
    kind="search"
    title="ISP Search"
    statusLabel="Report Status"
    columns={COLUMNS}
  />
)

export default SearchPage
