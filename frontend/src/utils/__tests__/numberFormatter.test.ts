import { describe, expect, it } from 'vitest'
import { formatDecimal } from '@/utils/numberFormatter'

describe('formatDecimal', () => {
  it.each([
    [1234567.5, 2, '1,234,567.50'],
    [8.95, 3, '8.950'],
    [0, 2, '0.00'],
    [33330, 0, '33,330'],
  ])('formats %s with at least %s decimals', (value, minimumDecimals, expected) => {
    expect(formatDecimal(value, minimumDecimals)).toBe(expected)
  })

  it('shows every decimal that was submitted instead of rounding', () => {
    expect(formatDecimal(-10.12345, 3)).toContain('10.12345')
  })

  it('shows a dash for no value', () => {
    expect(formatDecimal(null, 2)).toBe('—')
  })
})
