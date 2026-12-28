import { DatePicker, DatePickerInput } from '@carbon/react'
import { useState, type ReactNode } from 'react'
import { parseMillDate } from '@/pages/Mills/millForm'
import { toIsoLocalDate } from '@/utils/dateFormatter'

type MillDateFieldProps = {
  id: string
  label: ReactNode
  helperText: string
  value: string
  isRequired: boolean
  isReadOnly: boolean
  error?: string
  onChange: (value: string) => void
}

const MillDateField = ({
  id,
  label,
  helperText,
  value,
  isRequired,
  isReadOnly,
  error,
  onChange,
}: MillDateFieldProps) => {
  // Keep partial input in the form. Carbon rebuilds the calendar from its value when readOnly
  // changes, so give it the last completed date, including edits made before a refused save.
  const [calendarDate, setCalendarDate] = useState(value)
  const acceptDate = (next: string) => {
    setCalendarDate(next)
    if (value !== next) onChange(next)
  }

  return (
    <DatePicker
      datePickerType="single"
      dateFormat="Y-m-d"
      parseDate={parseMillDate}
      value={calendarDate}
      readOnly={isReadOnly}
      onChange={(_, date, calendar) => {
        // Flatpickr clears an invalid entry on Enter. Keep it visible for correction.
        if (!date && value && !parseMillDate(value)) calendar.input.value = value
        else acceptDate(date)
      }}
    >
      <DatePickerInput
        id={id}
        labelText={label}
        aria-required={isRequired}
        placeholder="YYYY-MM-DD"
        pattern="\d{4}-\d{1,2}-\d{1,2}"
        helperText={helperText}
        invalid={!!error}
        invalidText={error}
        onChange={(event) => onChange(event.target.value)}
        onBlur={(event) => {
          const date = parseMillDate(value)
          if (value && !date) event.currentTarget.value = value
          else acceptDate(date ? toIsoLocalDate(date) : '')
        }}
      />
    </DatePicker>
  )
}

export default MillDateField
