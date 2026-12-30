import { Button, InlineNotification } from '@carbon/react'
import { useEffect, useRef, useState } from 'react'
import FileDropZone from '@/components/common/FileDropZone/FileDropZone'
import { useAuth } from '@/context/auth/useAuth'
import { FILE_PICKER_ID, SELECTED_FILE_HEADING_ID } from './elementIds'
import SelectedFileResult from './SelectedFileResult'
import UploadList from './UploadList'
import { addOrReplace, checkFile, isWaitingForCheck, toUploads, type Upload } from './uploads'
import './UploadMillReports.scss'

const PICKER_HELP_ID = 'mill-report-file-help'

const summarizeChecks = (uploads: Upload[]) => {
  const total = uploads.length
  const waitingCount = uploads.filter(isWaitingForCheck).length
  if (waitingCount > 0) {
    // Counts what is left, because a file that was refused is done without being checked.
    return { kind: 'info' as const, title: `Checking files: ${waitingCount} left.` }
  }
  const failedCount = uploads.filter((upload) => !upload.preview?.acceptable).length
  if (failedCount > 0) {
    return {
      kind: 'error' as const,
      title:
        total === 1
          ? 'This file needs attention.'
          : `${failedCount} of ${total} files ${failedCount === 1 ? 'needs' : 'need'} attention.`,
    }
  }
  return {
    kind: 'success' as const,
    title: total === 1 ? 'No errors found in this file.' : `No errors found in ${total} files.`,
    subtitle: `${total === 1 ? 'It was' : 'They were'} not saved or submitted.`,
  }
}

const AccountUploads = () => {
  const [uploads, setUploads] = useState<Upload[]>([])
  const [selectedId, setSelectedId] = useState<number>()
  const lastIdRef = useRef(0)
  const selectedUpload = uploads.find((upload) => upload.id === selectedId) ?? uploads[0]
  const uploadBeingChecked = uploads.find(isWaitingForCheck)

  // Files are checked one at a time, in the order they were added. Removing or replacing the file,
  // or leaving the page, cancels its request and ignores an answer already on its way.
  useEffect(() => {
    if (!uploadBeingChecked) return
    const { id, file } = uploadBeingChecked
    const cancellation = new AbortController()
    void checkFile(file, cancellation.signal).then((result) => {
      if (cancellation.signal.aborted) return
      setUploads((current) =>
        current.map((upload) => (upload.id === id ? { ...upload, ...result } : upload)),
      )
    })
    return () => cancellation.abort()
  }, [uploadBeingChecked])

  const addFiles = (files: File[]) => {
    const addedUploads = toUploads(files, () => ++lastIdRef.current)
    setUploads((current) => addOrReplace(current, addedUploads))
    setSelectedId(addedUploads[0].id)
  }

  const showResult = (uploadId: number) => {
    setSelectedId(uploadId)
    // Waits until the heading names the newly selected file.
    requestAnimationFrame(() => {
      const heading = document.getElementById(SELECTED_FILE_HEADING_ID)
      heading?.focus()
      heading?.scrollIntoView({ block: 'start' })
    })
  }

  const removeAll = () => {
    setUploads([])
    document.getElementById(FILE_PICKER_ID)?.focus()
  }

  return (
    <section className="isp-page isp-page--wide isp-upload">
      <h1>Upload mill reports</h1>
      <InlineNotification
        kind="info"
        lowContrast
        hideCloseButton
        title="Files you add are uploaded to ISP to be checked, but they are not saved or submitted."
        subtitle="Keep submitting your mill reports the way you do now."
      />
      <div className="isp-upload__band">
        <section className="isp-upload__panel" aria-labelledby="mill-report-files-title">
          <h2 id="mill-report-files-title">Mill report files</h2>
          <p id={PICKER_HELP_ID} className="isp-upload__help">
            Choose one or more XML files, up to 1 MB each. Each file holds one mill&rsquo;s report
            for one month.
          </p>
          <FileDropZone
            id={FILE_PICKER_ID}
            label="Drag and drop files here or click to choose them"
            accept=".xml"
            describedBy={PICKER_HELP_ID}
            onFilesSelected={addFiles}
          />
          {selectedUpload && (
            <>
              <UploadList
                uploads={uploads}
                selectedId={selectedUpload.id}
                beingCheckedId={uploadBeingChecked?.id}
                onSelect={showResult}
                onRemove={(uploadId) =>
                  setUploads((current) => current.filter((upload) => upload.id !== uploadId))
                }
              />
              {/* One message for all the files. It stays on the page while its text changes, so a
                screen reader hears the progress and the outcome. */}
              <InlineNotification lowContrast hideCloseButton {...summarizeChecks(uploads)} />
              <p className="isp-upload__help">
                Select a file name to see its result. Adding a file with the same name replaces it,
                unless several files in the list share that name.
              </p>
            </>
          )}
        </section>
        {selectedUpload && (
          <Button className="isp-upload__clear" kind="tertiary" size="md" onClick={removeAll}>
            {uploads.length > 1 ? 'Clear all' : 'Clear'}
          </Button>
        )}
        {selectedUpload && (
          <SelectedFileResult
            // Each file starts on the first page of its own tables, in the file's order.
            key={selectedUpload.id}
            upload={selectedUpload}
            isBeingChecked={selectedUpload === uploadBeingChecked}
          />
        )}
      </div>
    </section>
  )
}

/**
 * Where a submitter checks mill report files before they are submitted. Keyed by account, so the
 * files and results of one account, and any answer still on its way, are gone when it changes.
 */
const UploadMillReports = () => {
  const { user } = useAuth()
  return <AccountUploads key={user?.username} />
}

export default UploadMillReports
