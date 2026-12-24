import type { SearchSubmission } from '@/interfaces/SubmissionList'
import StatusTag from '@/pages/SubmissionList/StatusTag'
import SubmissionListPage, {
  leadingColumns,
  trailingColumns,
  type SubmissionListColumn,
} from '@/pages/SubmissionList/SubmissionListPage'

const COLUMNS: SubmissionListColumn<SearchSubmission>[] = [
  ...leadingColumns<SearchSubmission>(),
  {
    key: 'millReportStatusCode',
    header: 'Report status',
    isSortable: true,
    render: ({ millReportStatusCode }, statusDescriptions) => (
      <StatusTag
        code={millReportStatusCode}
        description={statusDescriptions.get(millReportStatusCode)}
      />
    ),
  },
  ...trailingColumns<SearchSubmission>(),
  {
    key: 'millReportUpdateUserid',
    header: 'Modified by',
    isSortable: true,
    render: (row) => row.millReportUpdateUserid,
  },
]

/** Mill reports by mill, zone, report status and month. */
const SearchPage = () => (
  <SubmissionListPage
    kind="search"
    title="ISP Search"
    subtitle="Find mill reports by mill, zone, status or month."
    statusLabel="Report status"
    columns={COLUMNS}
  />
)

export default SearchPage
