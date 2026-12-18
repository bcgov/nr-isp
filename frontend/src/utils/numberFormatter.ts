/**
 * Formats a number with thousands separators and at least the given number of decimals, or a dash
 * when there is no value. It never rounds: a submitted value with too many decimals is an error the
 * submitter has to find, so it must show exactly as the file gives it.
 *
 * @example formatDecimal(33330, 0) // "33,330"
 * @example formatDecimal(8.95, 3) // "8.950"
 * @example formatDecimal(1.23456, 3) // "1.23456"
 */
export const formatDecimal = (value: number | null, minimumDecimals: number): string =>
  value === null
    ? '—'
    : value.toLocaleString('en-CA', {
        minimumFractionDigits: minimumDecimals,
        maximumFractionDigits: 20,
      })
