import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import ExportMenu from '@/components/common/ExportMenu/ExportMenu'

describe('ExportMenu', () => {
  it.each([
    ['Export as CSV', 'csv'],
    ['Export as PDF', 'pdf'],
  ])('offers "%s"', async (label, format) => {
    const onExport = vi.fn()
    render(<ExportMenu onExport={onExport} />)

    fireEvent.click(screen.getByRole('button', { name: 'Export table' }))
    fireEvent.click(await screen.findByRole('menuitem', { name: label }))

    expect(onExport).toHaveBeenCalledExactlyOnceWith(format)
  })

  it('opens the menu inside its own container, which follows the theme', async () => {
    const { container } = render(<ExportMenu onExport={vi.fn()} />)

    fireEvent.click(screen.getByRole('button', { name: 'Export table' }))

    expect(container).toContainElement(await screen.findByRole('menu'))
  })
})
