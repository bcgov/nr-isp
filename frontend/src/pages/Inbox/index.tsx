import type { InboxSubmission } from '@/interfaces/SubmissionList'
import SubmissionListPage, {
  leadingColumns,
  trailingColumns,
  type SubmissionListColumn,
} from '@/pages/SubmissionList/SubmissionListPage'

const COLUMNS: SubmissionListColumn<InboxSubmission>[] = [
  ...leadingColumns<InboxSubmission>(),
  {
    key: 'submissionStatusCode',
    header: 'Submission Status',
    isSortable: true,
    render: (row) => row.submissionStatusCode,
  },
  ...trailingColumns<InboxSubmission>(),
  {
    key: 'flagMessages',
    header: 'Flag Messages',
    // One line a flag. The same message can appear once for each line it was raised on.
    render: (row) => (
      <span className="isp-submission-list__flags">{row.flagMessages.join('\n')}</span>
    ),
  },
]

/** Submissions for staff to review. It opens on those in the Inbox status, which wait for staff. */
const InboxPage = () => (
  <SubmissionListPage
    kind="inbox"
    title="ISP Inbox"
    statusLabel="Submission Status"
    columns={COLUMNS}
    openingFilters={{ statusCode: 'INB' }}
  />
)

export default InboxPage
