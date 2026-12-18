import type { MillModel, MillUpdate, NewMill } from '@/interfaces/Mill'
import { validateDateRange, validateNoDuplicate } from '@/utils/validations'

export const OPEN_EXPIRY_DATE = '9999-12-31'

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

const FIELDS_REFUSED_WHEN_EMPTY: Record<'add' | 'edit', (keyof MillFormValues)[]> = {
  add: ['millNumber', 'millName', 'clientNumber', 'clientLocnCode', 'effectiveDate', 'comments'],
  edit: ['millName', 'clientNumber', 'clientLocnCode', 'effectiveDate', 'expiryDate'],
}

/**
 * Whether the label carries the required mark. The zone carries it although neither this page nor
 * the API refuses a mill without one.
 */
export const isMarkedRequired = (field: keyof MillFormValues, editedMill?: MillModel): boolean =>
  field === 'ispSellPriceZoneCode' ||
  FIELDS_REFUSED_WHEN_EMPTY[editedMill ? 'edit' : 'add'].includes(field)

const normalizedName = (millName: string) => millName.trim().toLowerCase()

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
  for (const field of FIELDS_REFUSED_WHEN_EMPTY[editedMill ? 'edit' : 'add']) {
    if (!values[field]) errors[field] = `${MILL_FIELD_LABELS[field]} is required.`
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

  const dateError = validateDateRange(values.effectiveDate, values.expiryDate)
  if (dateError) errors.effectiveDate = dateError

  return errors
}

export const toNewMill = (values: MillFormValues): NewMill => ({
  millNumber: Number(values.millNumber),
  millName: values.millName,
  ispSellPriceZoneCode: values.ispSellPriceZoneCode || undefined,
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
  ispSellPriceZoneCode: values.ispSellPriceZoneCode || editedMill.ispSellPriceZoneCode,
  clientNumber: values.clientNumber,
  clientLocnCode: values.clientLocnCode,
  // A mill that never had comments goes back without any, rather than with an empty text.
  comments: values.comments || editedMill.comments ? values.comments : editedMill.comments,
  effectiveDate: values.effectiveDate,
  expiryDate: values.expiryDate,
  revisionCount: editedMill.revisionCount,
})
