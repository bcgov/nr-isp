import { createEvent, fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import FileDropZone from '@/components/common/FileDropZone/FileDropZone'

const LABEL = 'Choose files'

const renderDropZone = () => {
  const onFilesSelected = vi.fn()
  const { container } = render(
    <>
      <p id="help">XML files only</p>
      <FileDropZone
        label={LABEL}
        accept=".xml"
        describedBy="help"
        onFilesSelected={onFilesSelected}
      />
    </>,
  )
  return {
    onFilesSelected,
    dropZone: container.querySelector('.isp-file-drop-zone') as HTMLElement,
    fileInput: container.querySelector('input[type=file]') as HTMLInputElement,
  }
}

describe('FileDropZone', () => {
  afterEach(() => vi.restoreAllMocks())

  it('opens the file picker from the keyboard and describes which files to choose', async () => {
    const openPicker = vi.spyOn(HTMLInputElement.prototype, 'click').mockImplementation(() => {})
    renderDropZone()

    await userEvent.tab()
    expect(screen.getByRole('button', { name: LABEL })).toHaveFocus()
    expect(screen.getByRole('button', { name: LABEL })).toHaveAccessibleDescription(
      'XML files only',
    )
    await userEvent.keyboard('{Enter}')

    expect(openPicker).toHaveBeenCalledOnce()
  })

  it('passes on every picked file and lets the same file be picked again', () => {
    const { onFilesSelected, fileInput } = renderDropZone()
    const files = [new File(['a'], 'a.xml'), new File(['b'], 'b.xml')]
    const clearInput = vi.spyOn(fileInput, 'value', 'set')

    fireEvent.change(fileInput, { target: { files } })

    expect(fileInput.multiple).toBe(true)
    expect(fileInput.accept).toBe('.xml')
    expect(onFilesSelected).toHaveBeenCalledExactlyOnceWith(files)
    expect(clearInput).toHaveBeenCalledWith('')
  })

  it('ignores a picker that was closed without a choice', () => {
    const { onFilesSelected, fileInput } = renderDropZone()

    fireEvent.change(fileInput, { target: { files: [] } })

    expect(onFilesSelected).not.toHaveBeenCalled()
  })

  it('passes on every dropped file instead of letting the browser open it', () => {
    const { onFilesSelected, dropZone } = renderDropZone()
    const files = [new File(['a'], 'a.xml'), new File(['b'], 'b.pdf')]
    const drop = createEvent.drop(dropZone, { dataTransfer: { files } })

    fireEvent(dropZone, drop)

    expect(drop.defaultPrevented).toBe(true)
    expect(onFilesSelected).toHaveBeenCalledExactlyOnceWith(files)
  })

  it('shows while files are dragged over it', () => {
    const { dropZone } = renderDropZone()

    fireEvent.dragOver(dropZone)
    expect(dropZone).toHaveClass('isp-file-drop-zone--dragging')

    fireEvent.dragLeave(dropZone)
    expect(dropZone).not.toHaveClass('isp-file-drop-zone--dragging')
  })
})
