import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from '@/App'

vi.mock('@/routes/AppRoutes', () => ({
  default: () => {
    throw new Error('internal detail')
  },
}))

describe('App', () => {
  afterEach(() => vi.restoreAllMocks())

  it('explains an error outside the layout without showing its details', () => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
    render(<App />)

    expect(screen.getByRole('alert')).toHaveTextContent('This page could not be shown')
    expect(screen.queryByText(/internal detail/)).not.toBeInTheDocument()
  })
})
