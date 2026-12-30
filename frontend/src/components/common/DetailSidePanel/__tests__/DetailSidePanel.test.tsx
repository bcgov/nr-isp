import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import DetailSidePanel from '@/components/common/DetailSidePanel/DetailSidePanel'

const renderPanel = ({ isBusy = false, isMenuOpen = false } = {}) => {
  const onClose = vi.fn()
  render(
    <DetailSidePanel
      title="Edit record"
      isBusy={isBusy}
      onClose={onClose}
      actions={<button type="button">Save</button>}
    >
      <input aria-label="Name" />
      <button type="button" aria-expanded={isMenuOpen}>
        Menu
      </button>
    </DetailSidePanel>,
  )
  return onClose
}

const pressEscape = () => fireEvent.keyDown(screen.getByLabelText('Name'), { key: 'Escape' })

describe('DetailSidePanel', () => {
  it('is named by its title and closes from its button or with Escape', () => {
    const onClose = renderPanel()

    expect(screen.getByRole('complementary', { name: 'Edit record' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Save' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Close' }))
    pressEscape()
    expect(onClose).toHaveBeenCalledTimes(2)
  })

  it('ignores other keys', () => {
    const onClose = renderPanel()
    fireEvent.keyDown(screen.getByLabelText('Name'), { key: 'a' })
    expect(onClose).not.toHaveBeenCalled()
  })

  it('leaves Escape to a menu that is open in it', () => {
    const onClose = renderPanel({ isMenuOpen: true })
    pressEscape()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('leaves Escape to an open calendar, which is drawn outside it', () => {
    const calendar = document.createElement('div')
    calendar.className = 'flatpickr-calendar open'
    document.body.append(calendar)
    const onClose = renderPanel()
    pressEscape()
    calendar.remove()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('stays open while busy', () => {
    const onClose = renderPanel({ isBusy: true })
    pressEscape()
    expect(screen.getByRole('button', { name: 'Close' })).toBeDisabled()
    expect(onClose).not.toHaveBeenCalled()
  })
})
