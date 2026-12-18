import { Checkbox, TextArea, TextInput } from '@carbon/react'
import { useEffect, useRef, useState } from 'react'
import Dropdown from '@/components/common/Dropdown/Dropdown'
import RequiredFieldsLegend from '@/components/common/RequiredLabel/RequiredFieldsLegend'
import RequiredLabel from '@/components/common/RequiredLabel/RequiredLabel'
import type { MillModel } from '@/interfaces/Mill'
import MillDateField from '@/pages/Mills/MillDateField'
import {
  isMarkedRequired,
  MILL_FIELD_LABELS,
  type MillFormErrors,
  type MillFormValues,
} from '@/pages/Mills/millForm'
import { filterIntegerInput } from '@/utils/validations'

export type Zone = { code: string; description?: string }

const NO_ZONE: Zone = { code: '', description: 'Select...' }

const zoneText = ({ code, description }: Zone): string =>
  [code, description].filter(Boolean).join(' - ')

type MillFormFieldsProps = {
  /** The mill being edited, or undefined when adding one. */
  editedMill?: MillModel
  values: MillFormValues
  errors: MillFormErrors
  zones: Zone[]
  isNewVersionOfExistingNumber: boolean
  isReadOnly: boolean
  onChange: (change: Partial<MillFormValues>) => void
  onNewVersionChange: (isNewVersion: boolean) => void
}

/** The fields of one mill version, to add or to edit. */
const MillFormFields = ({
  editedMill,
  values,
  errors,
  zones,
  isNewVersionOfExistingNumber,
  isReadOnly,
  onChange,
  onNewVersionChange,
}: MillFormFieldsProps) => {
  const fieldsRef = useRef<HTMLDivElement>(null)
  const [initialDates] = useState({
    effectiveDate: values.effectiveDate,
    expiryDate: values.expiryDate,
  })

  useEffect(() => {
    fieldsRef.current?.querySelector<HTMLElement>('input:not([readonly])')?.focus()
  }, [])

  // Each attempt to save makes a new errors object, so every refused attempt moves focus to the
  // first field to correct, where its message is read out with it.
  useEffect(() => {
    fieldsRef.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [errors])

  const labelFor = (field: keyof MillFormValues) =>
    isMarkedRequired(field, editedMill) ? (
      <RequiredLabel>{MILL_FIELD_LABELS[field]}</RequiredLabel>
    ) : (
      MILL_FIELD_LABELS[field]
    )

  const textField = (field: keyof MillFormValues, maxLength: number, helperText?: string) => ({
    id: `mill-${field}`,
    labelText: labelFor(field),
    'aria-required': isMarkedRequired(field, editedMill),
    value: values[field],
    maxLength,
    readOnly: isReadOnly,
    ...(errors[field]
      ? {
          invalid: true,
          invalidText: errors[field],
          // Carbon points to the message with aria-errormessage alone, which some screen readers
          // ignore. This is the ID it gives the message.
          'aria-describedby': `mill-${field}-error-msg`,
        }
      : { helperText }),
  })

  const zoneItems = editedMill ? zones : [NO_ZONE, ...zones]

  return (
    <>
      <RequiredFieldsLegend />
      <div ref={fieldsRef} className="form-fields">
        {!editedMill && (
          <Checkbox
            id="mill-is-new-version"
            labelText="New version of an existing mill number"
            helperText="For a mill that already has a number, such as one with a new owner from a given date."
            checked={isNewVersionOfExistingNumber}
            readOnly={isReadOnly}
            onChange={(_, { checked }) => onNewVersionChange(checked)}
          />
        )}
        <TextInput
          {...textField('millNumber', 10, editedMill ? undefined : 'It cannot be changed later.')}
          readOnly={isReadOnly || !!editedMill}
          onChange={(event) => onChange({ millNumber: filterIntegerInput(event.target.value) })}
        />
        <TextInput
          {...textField('millName', 100, 'Up to 100 characters')}
          onChange={(event) => onChange({ millName: event.target.value })}
        />
        <Dropdown
          id="mill-ispSellPriceZoneCode"
          titleText={labelFor('ispSellPriceZoneCode')}
          label="Select..."
          items={zoneItems}
          itemToString={(zone) => (zone ? zoneText(zone) : '')}
          // A zone that is no longer offered still shows by its code.
          selectedItem={
            zoneItems.find((zone) => zone.code === values.ispSellPriceZoneCode) ??
            (values.ispSellPriceZoneCode ? { code: values.ispSellPriceZoneCode } : null)
          }
          disabled={isReadOnly}
          onChange={({ selectedItem }) =>
            onChange({ ispSellPriceZoneCode: selectedItem?.code ?? '' })
          }
        />
        <TextInput
          {...textField('clientNumber', 8, 'Up to 8 characters')}
          onChange={(event) => onChange({ clientNumber: event.target.value })}
        />
        <TextInput
          {...textField('clientLocnCode', 2, 'Up to 2 characters')}
          onChange={(event) => onChange({ clientLocnCode: event.target.value })}
        />
        <MillDateField
          id="mill-effectiveDate"
          label={labelFor('effectiveDate')}
          helperText="year-month-day"
          initialValue={initialDates.effectiveDate}
          isRequired
          isReadOnly={isReadOnly}
          error={errors.effectiveDate}
          onChange={(effectiveDate) => onChange({ effectiveDate })}
        />
        <MillDateField
          id="mill-expiryDate"
          label={labelFor('expiryDate')}
          helperText={
            editedMill ? 'year-month-day' : 'year-month-day. Leave empty for a mill with no expiry.'
          }
          initialValue={initialDates.expiryDate}
          isRequired={isMarkedRequired('expiryDate', editedMill)}
          isReadOnly={isReadOnly}
          error={errors.expiryDate}
          onChange={(expiryDate) => onChange({ expiryDate })}
        />
        <TextArea
          {...textField('comments', 4000, 'Up to 4000 characters')}
          rows={3}
          onChange={(event) => onChange({ comments: event.target.value })}
        />
      </div>
    </>
  )
}

export default MillFormFields
