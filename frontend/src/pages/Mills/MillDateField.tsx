import { DatePicker, DatePickerInput } from '@carbon/react'
import type { ReactNode } from 'react'
import { toIsoLocalDate } from '@/utils/dateFormatter'

type MillDateFieldProps = {
  id: string
  label: ReactNode
  helperText: string
  /** YYYY-MM-DD or empty. Read once: the field keeps its own text after that. */
  initialValue: string
  isRequired: boolean
  isReadOnly: boolean
  error?: string
  onChange: (value: string) => void
}

/**
 * A date that can be typed or picked. Typing reports the text as it stands. Leaving the field
 * reports what it then shows, because the picker rewrites the text, for example 2026-1-5 as
 * 2026-01-05, without saying so when the user leaves with a mouse click.
 */
const MillDateField = ({
  id,
  label,
  helperText,
  initialValue,
  isRequired,
  isReadOnly,
  error,
  onChange,
}: MillDateFieldProps) => (
  <DatePicker
    datePickerType="single"
    dateFormat="Y-m-d"
    value={initialValue}
    readOnly={isReadOnly}
    onChange={(dates: Date[]) => onChange(dates[0] ? toIsoLocalDate(dates[0]) : '')}
  >
    <DatePickerInput
      id={id}
      labelText={label}
      aria-required={isRequired}
      placeholder="YYYY-MM-DD"
      helperText={helperText}
      invalid={!!error}
      invalidText={error}
      onChange={(event) => onChange(event.target.value)}
      onBlur={(event) => onChange(event.target.value)}
    />
  </DatePicker>
)

export default MillDateField
