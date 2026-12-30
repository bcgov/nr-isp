import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import TableEmptyState from '@/components/common/TableEmptyState/TableEmptyState'

describe('TableEmptyState', () => {
  it('renders the initial state prompt', () => {
    render(<TableEmptyState tableState="initial" />)
    expect(screen.getByText('Your search results will appear here.')).toBeInTheDocument()
    expect(screen.getByText('Set your filters, then select Search.')).toBeInTheDocument()
  })

  it('renders the no-results state', () => {
    render(<TableEmptyState tableState="no-results" />)
    expect(screen.getByText('No results found')).toBeInTheDocument()
    expect(screen.getByText('Try adjusting your search criteria.')).toBeInTheDocument()
  })

  it('renders the error state', () => {
    render(<TableEmptyState tableState="error" />)
    expect(screen.getByText('Something went wrong')).toBeInTheDocument()
  })
})
