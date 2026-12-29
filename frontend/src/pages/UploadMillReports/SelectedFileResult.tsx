import { Download } from '@carbon/icons-react'
import { Button, InlineNotification } from '@carbon/react'
import type { FiledMillReport, MillReportPreview } from '@/interfaces/MillReportPreview'
import { downloadBlob } from '@/utils/downloadBlob'
import { FILE_PICKER_ID, SELECTED_FILE_HEADING_ID } from './elementIds'
import MillReportDetails from './MillReportDetails'
import ResultTable from './ResultTable'
import {
  blockingIssues,
  formatXmlLocation,
  issuesToCsv,
  staffReviewIssues,
  type UploadIssue,
} from './uploadIssues'
import type { Upload } from './uploads'
import UploadStatus from './UploadStatus'

const downloadIssues = (fileLabel: string, preview: MillReportPreview) =>
  downloadBlob(
    // Excel reads a CSV as UTF-8 only when it starts with a byte order mark.
    new Blob(['\uFEFF', issuesToCsv(fileLabel, preview)], { type: 'text/csv;charset=utf-8' }),
    `${fileLabel.replace(/\.xml$/i, '')}-issues.csv`,
  )

const ReplacementWarning = ({ report }: { report: FiledMillReport }) => (
  <InlineNotification
    kind="warning"
    lowContrast
    hideCloseButton
    title="ISP already has a report for this mill and month."
    subtitle={`Submitting this file would replace report ${report.millReportId}, which ${
      report.receivedElectronically ? 'was received as a file' : 'was entered by ministry staff'
    }.`}
  />
)

const ISSUE_HEADERS = [
  { key: 'subject', header: 'Applies to' },
  { key: 'location', header: 'Location in XML file' },
  { key: 'message', header: 'Detail' },
]

const toIssueRows = (issues: UploadIssue[]) =>
  issues.map((issue, index) => ({
    id: String(index),
    subject: issue.subject,
    location: formatXmlLocation(issue),
    message: issue.message,
  }))

const PreviewResult = ({
  fileLabel,
  preview,
}: {
  fileLabel: string
  preview: MillReportPreview
}) => {
  const errors = blockingIssues(preview)
  const flags = staffReviewIssues(preview)
  return (
    <>
      {preview.reportToBeReplaced && <ReplacementWarning report={preview.reportToBeReplaced} />}
      {errors.length > 0 && (
        <ResultTable
          severity="error"
          title={`Errors to correct (${errors.length})`}
          explanation="The report cannot be accepted until these are corrected. Correct the XML file, then add it again."
          itemName="errors"
          headers={ISSUE_HEADERS}
          rows={toIssueRows(errors)}
        />
      )}
      {flags.length > 0 && (
        <ResultTable
          severity="flag"
          title={`Flagged for staff review (${flags.length})`}
          explanation="These do not stop the report from being accepted. Ministry staff look at them before they approve it. Change a value only if it is wrong."
          itemName="flags"
          headers={ISSUE_HEADERS}
          rows={toIssueRows(flags)}
        />
      )}
      {errors.length + flags.length > 0 && (
        <Button
          kind="tertiary"
          size="md"
          renderIcon={Download}
          onClick={() => downloadIssues(fileLabel, preview)}
        >
          Download issues (.csv)
        </Button>
      )}
      {preview.fileRead && <MillReportDetails preview={preview} />}
    </>
  )
}

/** The chosen file's result, or that it is still waiting for one. */
const SelectedFileResult = ({
  upload,
  isBeingChecked,
}: {
  upload: Upload
  isBeingChecked: boolean
}) => (
  <section className="isp-upload__result" aria-labelledby={SELECTED_FILE_HEADING_ID}>
    <div className="isp-upload__result-heading">
      <h2 id={SELECTED_FILE_HEADING_ID} tabIndex={-1}>
        Selected file: {upload.label}
      </h2>
      <UploadStatus upload={upload} isBeingChecked={isBeingChecked} />
      <button
        type="button"
        className="isp-upload__link"
        onClick={() => document.getElementById(FILE_PICKER_ID)?.focus()}
      >
        Back to files
      </button>
    </div>
    {upload.notCheckedReason && (
      <InlineNotification
        kind="error"
        lowContrast
        hideCloseButton
        title="This file was not checked."
        subtitle={upload.notCheckedReason}
      />
    )}
    {upload.preview && <PreviewResult fileLabel={upload.label} preview={upload.preview} />}
  </section>
)

export default SelectedFileResult
