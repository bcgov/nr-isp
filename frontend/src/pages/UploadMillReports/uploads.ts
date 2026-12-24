import type { MillReportPreview } from '@/interfaces/MillReportPreview'
import { ApiError } from '@/service/api-service'
import { previewMillReport } from '@/service/mill-report-submission-service'

/** The API's own limit (isp.mill-report-xml.max-file-size). It refuses anything larger. */
export const MAX_FILE_BYTES = 1_048_576

/** One file the submitter chose. It is waiting for its check until it has one of the two results. */
export type Upload = {
  id: number
  file: File
  /** The file name, numbered when another listed file has the same one. */
  label: string
  /** What the API found in the file. */
  preview?: MillReportPreview
  /** Why the file has no preview: it was refused before sending, or the API did not look at it. */
  notCheckedReason?: string
}

export const isWaitingForCheck = (upload: Upload): boolean =>
  !upload.preview && !upload.notCheckedReason

/** Why a file is not worth sending, or undefined when it is. */
const reasonNotToSend = (file: File): string | undefined => {
  if (!/\.xml$/i.test(file.name)) return 'This is not an XML file. Choose a file ending in .xml.'
  if (file.size === 0) return 'This file is empty. Choose a file that contains a mill report.'
  if (file.size > MAX_FILE_BYTES) {
    return 'This file is too large. A mill report file can be at most 1 MB (1,048,576 bytes).'
  }
  return undefined
}

/** Turns one selection into uploads, each still labelled with its plain file name. */
export const toUploads = (selectedFiles: File[], nextId: () => number): Upload[] =>
  selectedFiles.map((file) => ({
    id: nextId(),
    file,
    label: file.name,
    notCheckedReason: reasonNotToSend(file),
  }))

const isSameName = (oneName: string, otherName: string): boolean =>
  oneName.toLowerCase() === otherName.toLowerCase()

/** The file name, or the first numbered form of it that no listed file has. */
const unusedLabel = (fileName: string, uploads: Upload[]): string => {
  let label = fileName
  for (let number = 2; uploads.some((upload) => isSameName(upload.label, label)); number++) {
    label = `${fileName} (${number})`
  }
  return label
}

/**
 * Adds uploads to those already listed. A file replaces the listed one of the same name, which is
 * how a corrected file takes the place of the one it corrects. Files that share a name within one
 * selection come from different folders, so all of them are listed. Once several listed files share
 * a name, nothing says which of them a new one corrects, so none is replaced.
 */
export const addOrReplace = (currentUploads: Upload[], addedUploads: Upload[]): Upload[] => {
  const countSameName = (uploads: Upload[], { file }: Upload): number =>
    uploads.filter((upload) => isSameName(upload.file.name, file.name)).length
  const keptUploads = currentUploads.filter(
    (upload) =>
      countSameName(addedUploads, upload) === 0 || countSameName(currentUploads, upload) > 1,
  )
  return addedUploads.reduce(
    (uploads, added) => [...uploads, { ...added, label: unusedLabel(added.file.name, uploads) }],
    keptUploads,
  )
}

/** Sends one file to be checked. A failure is a result too, so one file never stops the others. */
export const checkFile = async (
  file: File,
  signal: AbortSignal,
): Promise<Pick<Upload, 'preview' | 'notCheckedReason'>> => {
  try {
    return { preview: await previewMillReport(file, signal) }
  } catch (error) {
    return {
      notCheckedReason:
        error instanceof ApiError
          ? error.message
          : 'ISP could not be reached. Check your connection, then add the file again.',
    }
  }
}
