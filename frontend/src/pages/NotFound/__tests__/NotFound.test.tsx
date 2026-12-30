import { screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderWithProviders } from '@/__tests__/test-utils'
import NotFound from '@/pages/NotFound'

describe('NotFound', () => {
  it.each([
    ['inside the signed-in layout, which has the main landmark', true, 0],
    ['on its own', false, 1],
  ])('says what happened and offers the way home %s', (_case, inLayout, mainLandmarks) => {
    renderWithProviders(<NotFound inLayout={inLayout} />, { path: '/unknown' })

    expect(screen.getByRole('heading', { level: 1, name: '404' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 2, name: 'Page not found' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Back home' })).toBeInTheDocument()
    expect(screen.queryAllByRole('main')).toHaveLength(mainLandmarks)
  })
})
