import type { InboxSubmission } from '@/interfaces/SubmissionList'
import StatusTag from '@/pages/SubmissionList/StatusTag'
import SubmissionListPage, {
  leadingColumns,
  trailingColumns,
  type SubmissionListColumn,
} from '@/pages/SubmissionList/SubmissionListPage'

const COLUMNS: SubmissionListColumn<InboxSubmission>[] = [
  ...leadingColumns<InboxSubmission>(),
  {
    key: 'submissionStatusCode',
    header: 'Submission status',
    isSortable: true,
    render: ({ submissionStatusCode }, statusDescriptions) => (
      <StatusTag
        code={submissionStatusCode}
        description={statusDescriptions.get(submissionStatusCode)}
      />
    ),
  },
  ...trailingColumns<InboxSubmission>(),
  {
    key: 'flagMessages',
    header: 'Flag messages',
    // One line a flag. The same message can appear once for each line it was raised on.
    render: (row) => row.flagMessages.join('\n'),
  },
]

/** Submissions for staff to review. It opens on those in the Inbox status, which wait for staff. */
const InboxPage = () => (
  <SubmissionListPage
    kind="inbox"
    title="ISP Inbox"
    subtitle="Review mill report submissions and the flags raised on them."
    statusLabel="Submission status"
    columns={COLUMNS}
    openingFilters={{ statusCode: 'INB' }}
  />
)

export default InboxPage
