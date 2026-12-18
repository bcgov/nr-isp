import { CheckmarkFilled, ErrorFilled, WarningAltFilled } from '@carbon/icons-react'
import { InlineLoading } from '@carbon/react'
import type { ReactNode } from 'react'
import { blockingIssues, staffReviewIssues } from './uploadIssues'
import type { Upload } from './uploads'

const countOf = (count: number, noun: string): string => `${count} ${noun}${count === 1 ? '' : 's'}`

const ErrorStatus = ({ children }: { children: ReactNode }) => (
  <span className="isp-upload__status isp-upload__status--error">
    <ErrorFilled aria-hidden />
    {children}
  </span>
)

/**
 * How many errors and staff-review flags were found. Errors and flags keep their own icon, colour
 * and words, so neither colour nor a combined count has to tell them apart.
 */
export const IssueCounts = ({
  errorCount,
  flagCount,
}: {
  errorCount: number
  flagCount: number
}) => (
  <span className="isp-upload__statuses">
    {errorCount > 0 && <ErrorStatus>{countOf(errorCount, 'error')}</ErrorStatus>}
    {flagCount > 0 && (
      <span className="isp-upload__status isp-upload__status--flag">
        <WarningAltFilled aria-hidden />
        {countOf(flagCount, 'flag')} for staff review
      </span>
    )}
    {errorCount === 0 && flagCount === 0 && (
      <span className="isp-upload__status isp-upload__status--clear">
        <CheckmarkFilled aria-hidden />
        No problems found
      </span>
    )}
  </span>
)

const UploadStatus = ({ upload, isBeingChecked }: { upload: Upload; isBeingChecked: boolean }) => {
  if (upload.notCheckedReason) return <ErrorStatus>Not checked</ErrorStatus>
  if (upload.preview) {
    return (
      <IssueCounts
        errorCount={blockingIssues(upload.preview).length}
        flagCount={staffReviewIssues(upload.preview).length}
      />
    )
  }
  // The page announces progress once for all files, so the spinner itself stays silent.
  return isBeingChecked ? (
    <InlineLoading description="Checking…" aria-live="off" />
  ) : (
    <span>Waiting</span>
  )
}

export default UploadStatus
