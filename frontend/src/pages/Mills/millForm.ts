import type { MillModel, MillUpdate, NewMill } from '@/interfaces/Mill'
import { validateDateRange, validateNoDuplicate } from '@/utils/validations'

const OPEN_EXPIRY_DATE = '9999-12-31'

/** What the form fields hold. An empty field is an empty string. */
export type MillFormValues = {
  millNumber: string
  millName: string
  ispSellPriceZoneCode: string
  clientNumber: string
  clientLocnCode: string
  /** YYYY-MM-DD */
  effectiveDate: string
  /** YYYY-MM-DD */
  expiryDate: string
  comments: string
}

export type MillFormErrors = Partial<Record<keyof MillFormValues, string>>

export const MILL_FIELD_LABELS: Record<keyof MillFormValues, string> = {
  millNumber: 'Mill number',
  millName: 'Mill name',
  ispSellPriceZoneCode: 'Zone',
  clientNumber: 'Client number',
  clientLocnCode: 'Client location',
  effectiveDate: 'Effective date',
  expiryDate: 'Expiry date',
  comments: 'Comments',
}

export const EMPTY_MILL_FORM: MillFormValues = {
  millNumber: '',
  millName: '',
  ispSellPriceZoneCode: '',
  clientNumber: '',
  clientLocnCode: '',
  effectiveDate: '',
  expiryDate: '',
  comments: '',
}

export const millFormValuesFrom = (mill: MillModel): MillFormValues => ({
  millNumber: String(mill.millNumber),
  millName: mill.millName,
  ispSellPriceZoneCode: mill.ispSellPriceZoneCode ?? '',
  clientNumber: mill.clientNumber ?? '',
  clientLocnCode: mill.clientLocnCode ?? '',
  effectiveDate: mill.effectiveDate ?? '',
  expiryDate: mill.expiryDate ?? '',
  comments: mill.comments ?? '',
})

const REQUIRED_FIELDS: Record<'add' | 'edit', (keyof MillFormValues)[]> = {
  add: [
    'millNumber',
    'millName',
    'ispSellPriceZoneCode',
    'clientNumber',
    'clientLocnCode',
    'effectiveDate',
    'comments',
  ],
  edit: [
    'millName',
    'ispSellPriceZoneCode',
    'clientNumber',
    'clientLocnCode',
    'effectiveDate',
    'expiryDate',
    'comments',
  ],
}

export const isRequired = (field: keyof MillFormValues, editedMill?: MillModel): boolean =>
  REQUIRED_FIELDS[editedMill ? 'edit' : 'add'].includes(field)

const normalizedName = (millName: string) => millName.trim().toLowerCase()

/** Accept a full calendar date, including unpadded months and days, without date rollover. */
export const parseMillDate = (text: string): Date | false => {
  const parts = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec(text)
  if (!parts || parts[1] === '0000') return false
  const [, year, month, day] = parts
  const isoDate = `${year}-${month.padStart(2, '0')}-${day.padStart(2, '0')}`
  const date = new Date(`${isoDate}T00:00:00`)
  return date.getDate() === Number(day) ? date : false
}

/**
 * The problems this page can find without asking the API. Whether a mill number already exists is
 * for the API to say: someone else may have added or deleted it since the page loaded its mills.
 *
 * @param editedMill the mill being edited, or undefined when adding one
 */
export const validateMillForm = (
  values: MillFormValues,
  mills: MillModel[],
  editedMill?: MillModel,
): MillFormErrors => {
  const errors: MillFormErrors = {}
  for (const field of REQUIRED_FIELDS[editedMill ? 'edit' : 'add']) {
    // The API refuses a value of only spaces too.
    if (!values[field].trim()) {
      errors[field] = `${MILL_FIELD_LABELS[field]} ${field === 'comments' ? 'are' : 'is'} required.`
    }
  }

  const keepsItsName =
    editedMill && normalizedName(values.millName) === normalizedName(editedMill.millName)
  if (values.millName.trim() && !keepsItsName) {
    // Versions of one mill number may share a name.
    const millNumber = editedMill?.millNumber ?? Number(values.millNumber)
    const namesOfOtherMillNumbers = mills
      .filter((mill) => mill.millNumber !== millNumber)
      .map((mill) => mill.millName)
    const duplicateError = validateNoDuplicate(
      values.millName,
      namesOfOtherMillNumbers,
      'mill name',
    )
    if (duplicateError) errors.millName = duplicateError
  }

  for (const field of ['effectiveDate', 'expiryDate'] as const) {
    if (values[field] && !parseMillDate(values[field])) {
      errors[field] =
        `Enter a valid ${MILL_FIELD_LABELS[field].toLowerCase()} in YYYY-MM-DD format.`
    }
  }
  if (!errors.effectiveDate && !errors.expiryDate) {
    const dateError = validateDateRange(values.effectiveDate, values.expiryDate)
    if (dateError) errors.effectiveDate = dateError
  }

  return errors
}

export const toNewMill = (values: MillFormValues): NewMill => ({
  millNumber: Number(values.millNumber),
  millName: values.millName,
  ispSellPriceZoneCode: values.ispSellPriceZoneCode,
  clientNumber: values.clientNumber,
  clientLocnCode: values.clientLocnCode,
  effectiveDate: values.effectiveDate,
  expiryDate: values.expiryDate || OPEN_EXPIRY_DATE,
  comments: values.comments,
})

/**
 * The edit to send. It carries the revision the mill had when the editor opened, so the API refuses
 * it if the mill has changed since.
 */
export const toMillUpdate = (values: MillFormValues, editedMill: MillModel): MillUpdate => ({
  millName: values.millName,
  ispSellPriceZoneCode: values.ispSellPriceZoneCode,
  clientNumber: values.clientNumber,
  clientLocnCode: values.clientLocnCode,
  comments: values.comments,
  effectiveDate: values.effectiveDate,
  expiryDate: values.expiryDate,
  revisionCount: editedMill.revisionCount,
})
