import { render, screen } from '@testing-library/react'
import { expect, it } from 'vitest'
import NotPorted from '@/pages/NotPorted'

it('keeps the name of the page and says it is under construction', () => {
  render(<NotPorted title="Unit of measure" />)

  expect(screen.getByRole('heading', { level: 1, name: 'Unit of measure' })).toBeInTheDocument()
  expect(screen.getByRole('heading', { level: 2, name: 'Under construction' })).toBeInTheDocument()
})
