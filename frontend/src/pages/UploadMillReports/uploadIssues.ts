import type {
  DetailType,
  MillReportFileError,
  MillReportFinding,
  MillReportPreview,
} from '@/interfaces/MillReportPreview'

/** One problem or flag, as the issue lists and the downloaded file show it. */
export type UploadIssue = {
  /** The part of the report it is about, such as "Lumber line 3". */
  subject: string
  xmlLineNumber: number | null
  xmlColumnNumber: number | null
  message: string
}

const DETAIL_LABELS: Record<DetailType, string> = { LUMBER: 'Lumber line', CHIP: 'Chip line' }

const fromFileError = (error: MillReportFileError): UploadIssue => ({
  subject: 'File',
  xmlLineNumber: error.xmlLineNumber,
  xmlColumnNumber: error.xmlColumnNumber,
  message: error.message,
})

const fromFinding = ({
  submittedDetail,
  xmlLineNumber,
  message,
}: MillReportFinding): UploadIssue => ({
  subject: submittedDetail
    ? `${DETAIL_LABELS[submittedDetail.detailType]} ${submittedDetail.positionInFile}`
    : 'Report',
  xmlLineNumber,
  xmlColumnNumber: null,
  message,
})

/** Everything that stops the file from being accepted. */
export const blockingIssues = (preview: MillReportPreview): UploadIssue[] => [
  ...preview.fileErrors.map(fromFileError),
  ...preview.blockingErrors.map(fromFinding),
]

/** Lines that ministry staff would look at; none of them stops the file from being accepted. */
export const staffReviewIssues = (preview: MillReportPreview): UploadIssue[] =>
  preview.reviewFlags.map(fromFinding)

export const formatXmlLocation = ({ xmlLineNumber, xmlColumnNumber }: UploadIssue): string => {
  if (xmlLineNumber === null) return '—'
  return xmlColumnNumber === null
    ? `Line ${xmlLineNumber}`
    : `Line ${xmlLineNumber}, column ${xmlColumnNumber}`
}

// Messages quote values from the file and spreadsheets run a cell that starts like a formula, so
// such a cell gets a leading apostrophe, which keeps it as text.
const quoteCsvCell = (value: string): string => {
  const inertValue = /^\s*[=+@-]|^[\t\r\n]/.test(value) ? `'${value}` : value
  return `"${inertValue.replaceAll('"', '""')}"`
}

const CSV_HEADERS = ['File', 'Severity', 'Applies to', 'XML line', 'XML column', 'Detail']

export const issuesToCsv = (fileLabel: string, preview: MillReportPreview): string => {
  const toCells = (severity: string, issues: UploadIssue[]) =>
    issues.map((issue) => [
      fileLabel,
      severity,
      issue.subject,
      String(issue.xmlLineNumber ?? ''),
      String(issue.xmlColumnNumber ?? ''),
      issue.message,
    ])
  return [
    CSV_HEADERS,
    ...toCells('Error', blockingIssues(preview)),
    ...toCells('Staff review', staffReviewIssues(preview)),
  ]
    .map((cells) => cells.map(quoteCsvCell).join(','))
    .join('\r\n')
}
