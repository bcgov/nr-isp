import { Download } from '@carbon/icons-react'
import { Button, InlineNotification } from '@carbon/react'
import type { FiledMillReport, MillReportPreview } from '@/interfaces/MillReportPreview'
import { downloadBlob } from '@/utils/downloadBlob'
import { FILE_PICKER_ID, SELECTED_FILE_HEADING_ID } from './elementIds'
import IssueTable from './IssueTable'
import MillReportDetails from './MillReportDetails'
import { blockingIssues, issuesToCsv, staffReviewIssues } from './uploadIssues'
import type { Upload } from './uploads'
import UploadStatus from './UploadStatus'

const downloadIssues = (fileName: string, preview: MillReportPreview) =>
  downloadBlob(
    // Excel reads a CSV as UTF-8 only when it starts with a byte order mark.
    new Blob(['\uFEFF', issuesToCsv(fileName, preview)], { type: 'text/csv;charset=utf-8' }),
    `${fileName.replace(/\.xml$/i, '')}-issues.csv`,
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

const PreviewResult = ({ fileName, preview }: { fileName: string; preview: MillReportPreview }) => {
  const errors = blockingIssues(preview)
  const flags = staffReviewIssues(preview)
  return (
    <>
      {preview.reportToBeReplaced && <ReplacementWarning report={preview.reportToBeReplaced} />}
      <IssueTable
        severity="error"
        title="Errors to correct"
        explanation="The report cannot be accepted until these are corrected. Correct the XML file, then add it again."
        issues={errors}
      />
      <IssueTable
        severity="flag"
        title="Flagged for staff review"
        explanation="These do not stop the report from being accepted. Ministry staff look at them before they approve it. Change a value only if it is wrong."
        issues={flags}
      />
      {errors.length + flags.length > 0 && (
        <Button
          kind="tertiary"
          size="md"
          renderIcon={Download}
          onClick={() => downloadIssues(fileName, preview)}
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
    {upload.preview && <PreviewResult fileName={upload.file.name} preview={upload.preview} />}
  </section>
)

export default SelectedFileResult
