import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import TableResultsToolbar from '@/components/common/TableResultsToolbar/TableResultsToolbar'

const liveRegion = (container: HTMLElement) => container.querySelector('[aria-live="polite"]')

describe('TableResultsToolbar', () => {
  it.each([
    [0, '0 results found'],
    [1, '1 result found'],
    [3523, '3,523 results found'],
  ])('announces %i rows as "%s"', (totalItems, text) => {
    const { container } = render(<TableResultsToolbar totalItems={totalItems} />)
    expect(liveRegion(container)).toHaveTextContent(text)
  })

  it('keeps the count on screen while the next rows load, and announces only the loading', () => {
    const { container } = render(<TableResultsToolbar totalItems={130} isLoading />)

    expect(screen.getByText('Loading results…')).toHaveClass('cds--visually-hidden')
    expect(screen.getByText('130 results found')).toHaveAttribute('aria-hidden', 'true')
    expect(liveRegion(container)).toContainElement(screen.getByText('Loading results…'))
  })

  it('shows no count until there is one, and no actions area without actions', () => {
    const { container } = render(<TableResultsToolbar />)
    expect(liveRegion(container)).toBeEmptyDOMElement()
    expect(container.querySelector('.table-results-toolbar__actions')).toBeNull()
  })

  it('shows the actions it is given', () => {
    render(
      <TableResultsToolbar totalItems={1}>
        <button type="button">Export table</button>
      </TableResultsToolbar>,
    )
    expect(screen.getByRole('button', { name: 'Export table' })).toBeInTheDocument()
  })
})
