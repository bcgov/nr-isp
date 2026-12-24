import { screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { approver, authValue, renderWithProviders } from '@/__tests__/test-utils'
import AppRoutes from '@/routes/AppRoutes'

vi.mock('@/service/session-service', () => ({
  fetchApiStatus: vi.fn().mockResolvedValue({ status: 'UP' }),
}))
vi.mock('@/service/mills-service', () => ({
  getMills: vi.fn().mockResolvedValue([]),
  getIspSellPriceZoneCodes: vi.fn().mockResolvedValue([]),
}))
vi.mock('@/service/submission-list-service', () => ({
  getStatusCodes: vi.fn().mockResolvedValue([]),
  getSubmissionListPage: vi.fn().mockResolvedValue({
    content: [],
    page: 0,
    size: 100,
    totalElements: 0,
    totalPages: 0,
  }),
  exportSubmissionList: vi.fn(),
}))

const signedIn = authValue({ status: 'signed-in', user: approver, hasAnyRole: true })

describe('Inbox and Search routes', () => {
  it.each([
    ['/isp-inbox', 'ISP Inbox'],
    ['/isp-search', 'ISP Search'],
  ])('serves %s as a ported page', async (path, heading) => {
    renderWithProviders(<AppRoutes />, { auth: signedIn, path })

    expect(await screen.findByRole('heading', { name: heading })).toBeInTheDocument()
    expect(screen.queryByText(/not been ported/)).not.toBeInTheDocument()
  })
})
