import { useRef, useState, type DragEvent } from 'react'
import './FileDropZone.scss'

interface FileDropZoneProps {
  /** The button's text, which is also its accessible name. */
  label: string
  /**
   * File extensions the picker offers, such as ".xml". A dropped file skips the picker, so the page
   * still has to check every file it receives.
   */
  accept: string
  onFilesSelected: (files: File[]) => void
  id?: string
  /** The id of the text that explains which files to choose. */
  describedBy?: string
}

/**
 * A button that opens the file picker for one or more files and also takes files dropped on it. It
 * is a real button, so the keyboard and screen readers reach the same picker a click does.
 */
const FileDropZone = ({ label, accept, onFilesSelected, id, describedBy }: FileDropZoneProps) => {
  const fileInputRef = useRef<HTMLInputElement>(null)
  const [isDraggingOver, setIsDraggingOver] = useState(false)

  const passOn = (files: FileList | null) => {
    if (files?.length) onFilesSelected(Array.from(files))
  }

  const onDragOver = (event: DragEvent) => {
    // Without this the browser opens a dropped file in place of the app.
    event.preventDefault()
    setIsDraggingOver(true)
  }

  const onDrop = (event: DragEvent) => {
    event.preventDefault()
    setIsDraggingOver(false)
    passOn(event.dataTransfer.files)
  }

  return (
    <div
      className={
        isDraggingOver ? 'isp-file-drop-zone isp-file-drop-zone--dragging' : 'isp-file-drop-zone'
      }
      onDragOver={onDragOver}
      onDragLeave={() => setIsDraggingOver(false)}
      onDrop={onDrop}
    >
      <button
        id={id}
        type="button"
        className="isp-file-drop-zone__button"
        aria-describedby={describedBy}
        onClick={() => fileInputRef.current?.click()}
      >
        {label}
      </button>
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept={accept}
        hidden
        onChange={(event) => {
          passOn(event.target.files)
          // The browser reports no change when the same file is chosen again unless this is cleared.
          event.target.value = ''
        }}
      />
    </div>
  )
}

export default FileDropZone
