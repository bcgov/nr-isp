import { Close } from '@carbon/icons-react'
import { useRef } from 'react'
import { FILE_PICKER_ID } from './elementIds'
import UploadStatus from './UploadStatus'
import type { Upload } from './uploads'

interface UploadListProps {
  uploads: Upload[]
  selectedId: number
  beingCheckedId?: number
  onSelect: (uploadId: number) => void
  onRemove: (uploadId: number) => void
}

const UploadList = ({
  uploads,
  selectedId,
  beingCheckedId,
  onSelect,
  onRemove,
}: UploadListProps) => {
  const listRef = useRef<HTMLUListElement>(null)

  // The focused button goes away with its file, so focus moves to the nearest one left.
  const removeAndMoveFocus = (uploadId: number, index: number) => {
    const removeButtons =
      listRef.current?.querySelectorAll<HTMLButtonElement>('.isp-upload__remove')
    const nextFocus =
      removeButtons?.[index + 1] ??
      removeButtons?.[index - 1] ??
      document.getElementById(FILE_PICKER_ID)
    onRemove(uploadId)
    nextFocus?.focus()
  }

  return (
    <ul ref={listRef} className="isp-upload__files" aria-label="Chosen files">
      {uploads.map((upload, index) => (
        <li
          key={upload.id}
          className={upload.id === selectedId ? 'isp-upload__file--selected' : undefined}
        >
          <button
            type="button"
            className="isp-upload__link isp-upload__file-name"
            aria-pressed={upload.id === selectedId}
            onClick={() => onSelect(upload.id)}
          >
            {upload.label}
          </button>
          <UploadStatus upload={upload} isBeingChecked={upload.id === beingCheckedId} />
          <button
            type="button"
            className="isp-upload__remove"
            aria-label={`Remove ${upload.label}`}
            onClick={() => removeAndMoveFocus(upload.id, index)}
          >
            <Close aria-hidden />
          </button>
        </li>
      ))}
    </ul>
  )
}

export default UploadList
