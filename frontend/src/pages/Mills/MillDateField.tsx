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
  const parsedDate = parseMillDate(value)
  const invalidDate = value !== '' && !parsedDate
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
        // Picking a day returns focus to the input. Leave changes on blur to the typed text.
        if (date && document.activeElement === calendar.input) acceptDate(date)
      }}
      onClose={(_, __, calendar) => {
        // Tabbing into the calendar can clear the text after the input has already blurred.
        if (invalidDate) calendar.input.value = value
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
        onKeyDownCapture={(event) => {
          // Flatpickr handles shortcuts such as "today" before it calls the date parser.
          if (event.key === 'Enter' && invalidDate) {
            event.preventDefault()
            event.stopPropagation()
          }
        }}
        onBlur={(event) => {
          if (invalidDate) event.currentTarget.value = value
          else acceptDate(parsedDate ? toIsoLocalDate(parsedDate) : '')
        }}
      />
    </DatePicker>
  )
}

export default MillDateField
