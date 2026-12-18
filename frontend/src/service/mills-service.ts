import type { IspSellPriceZoneCode, MillModel, MillUpdate, NewMill } from '@/interfaces/Mill'
import {
  ApiError,
  apiDownload,
  apiFetch,
  apiGetJson,
  readErrorMessage,
} from '@/service/api-service'

export const getMills = (): Promise<MillModel[]> => apiGetJson<MillModel[]>('/mills')

export const getIspSellPriceZoneCodes = (): Promise<IspSellPriceZoneCode[]> =>
  apiGetJson<IspSellPriceZoneCode[]>('/isp-sell-price-zone-codes')

const sendMill = async (
  path: string,
  method: 'POST' | 'PUT',
  body: NewMill | MillUpdate,
): Promise<MillModel> => {
  const response = await apiFetch(path, {
    method,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response, 'Failed to save mill.'))
  }
  return (await response.json()) as MillModel
}

/** Adds a mill number that has no versions yet. */
export const createMill = (mill: NewMill): Promise<MillModel> => sendMill('/mills', 'POST', mill)

/** Adds a version of an existing mill number, for example for its owner from a given date. */
export const addMillVersion = (mill: NewMill): Promise<MillModel> =>
  sendMill(`/mills/${mill.millNumber}/versions`, 'POST', mill)

/**
 * Edits one mill version. Fails with an ApiError of status 409 when the version changed or was
 * deleted after update.revisionCount was read.
 */
export const updateMill = (millId: number, update: MillUpdate): Promise<MillModel> =>
  sendMill(`/mills/${millId}`, 'PUT', update)

/**
 * Deletes one mill version. Fails with an ApiError of status 409 when the version changed after
 * revisionCount was read, and of status 404 when it no longer exists.
 */
export const deleteMill = async (millId: number, revisionCount: number): Promise<void> => {
  const response = await apiFetch(`/mills/${millId}?revisionCount=${revisionCount}`, {
    method: 'DELETE',
  })
  if (!response.ok) {
    throw new ApiError(response.status, await readErrorMessage(response, 'Failed to delete mill.'))
  }
}

export const exportMills = (format: 'csv' | 'pdf'): Promise<void> =>
  apiDownload(`/mills/export/${format}`, `mills.${format}`)
