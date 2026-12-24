import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import PageErrorBoundary from '@/components/Layout/PageErrorBoundary'

const BrokenPage = () => {
  throw new Error('Failed to fetch dynamically imported module')
}

describe('PageErrorBoundary', () => {
  beforeEach(() => {
    vi.spyOn(console, 'error').mockImplementation(() => undefined)
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('explains a page that cannot be shown and offers to reload it', async () => {
    const reload = vi.fn()
    vi.stubGlobal('location', { ...window.location, reload })
    render(
      <PageErrorBoundary pathname="/mills">
        <BrokenPage />
      </PageErrorBoundary>,
    )

    expect(screen.getByRole('alert')).toHaveTextContent('This page could not be shown')
    expect(document.title).toBe('Page unavailable - ISP')
    await userEvent.click(screen.getByRole('button', { name: 'Reload' }))

    expect(reload).toHaveBeenCalledOnce()
  })

  it('shows the next page once the user moves on', () => {
    const { rerender } = render(
      <PageErrorBoundary pathname="/mills">
        <BrokenPage />
      </PageErrorBoundary>,
    )

    rerender(
      <PageErrorBoundary pathname="/isp-inbox">
        <p>Inbox page</p>
      </PageErrorBoundary>,
    )

    expect(screen.getByText('Inbox page')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
})
