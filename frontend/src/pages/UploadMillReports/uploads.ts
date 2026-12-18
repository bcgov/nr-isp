import type { MillReportPreview } from '@/interfaces/MillReportPreview'
import { ApiError } from '@/service/api-service'
import { previewMillReport } from '@/service/mill-report-submission-service'

/** The API's own limit (isp.mill-report-xml.max-file-size). It refuses anything larger. */
export const MAX_FILE_BYTES = 1_048_576

/** One file the submitter chose. It is waiting for its check until it has one of the two results. */
export type Upload = {
  id: number
  file: File
  /** The file name, numbered when one selection holds several files of the same name. */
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

const nameKey = (file: File): string => file.name.toLowerCase()

/**
 * Turns one selection into uploads. Files that share a name within one selection come from
 * different folders, so all of them are kept and the later ones are numbered.
 */
export const toUploads = (selectedFiles: File[], nextId: () => number): Upload[] => {
  const countByName = new Map<string, number>()
  return selectedFiles.map((file) => {
    const occurrence = (countByName.get(nameKey(file)) ?? 0) + 1
    countByName.set(nameKey(file), occurrence)
    return {
      id: nextId(),
      file,
      label: occurrence === 1 ? file.name : `${file.name} (${occurrence})`,
      notCheckedReason: reasonNotToSend(file),
    }
  })
}

/**
 * Adds uploads to those already listed. A file replaces an earlier one of the same name, which is
 * how a corrected file takes the place of the one it corrects.
 */
export const addOrReplace = (currentUploads: Upload[], addedUploads: Upload[]): Upload[] => {
  const addedNames = new Set(addedUploads.map(({ file }) => nameKey(file)))
  return [...currentUploads.filter(({ file }) => !addedNames.has(nameKey(file))), ...addedUploads]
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
