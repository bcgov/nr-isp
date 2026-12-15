/**
 * GET /api/mills: one version of a mill number. A mill number can have several versions, each with
 * its own millId, owner and effective period.
 */
export type MillModel = {
  millId?: number
  millNumber: number
  millName: string
  ispSellPriceZoneCode?: string | null
  clientNumber?: string
  clientLocnCode?: string
  /** YYYY-MM-DD */
  effectiveDate?: string
  /** YYYY-MM-DD */
  expiryDate?: string
  comments?: string | null
  revisionCount?: number
  updateUserid?: string
  /** ISO date-time from the API; the page keeps only the date. */
  updateTimestamp?: string
}

/**
 * Body of POST /api/mills, which adds a new mill number, and of POST
 * /api/mills/{millNumber}/versions, which adds a version of an existing one.
 */
export type NewMill = {
  millNumber: number
  millName: string
  ispSellPriceZoneCode?: string | null
  clientNumber: string
  clientLocnCode: string
  /** YYYY-MM-DD */
  effectiveDate?: string
  /** YYYY-MM-DD */
  expiryDate?: string
  comments?: string | null
}

/**
 * Body of PUT /api/mills/{millId}: the edited values of one version and the revision count read
 * before editing it. The mill number cannot change.
 */
export type MillUpdate = {
  millName: string
  ispSellPriceZoneCode?: string | null
  clientNumber?: string
  clientLocnCode?: string
  /** YYYY-MM-DD */
  effectiveDate?: string
  /** YYYY-MM-DD */
  expiryDate?: string
  comments?: string | null
  revisionCount?: number
}

/** A mill as a ReusableDataTable row. */
export type MillRow = MillModel & { id: string }

/** GET /api/isp-sell-price-zone-codes */
export type IspSellPriceZoneCode = {
  ispSellPriceZoneCode: string
  description: string
  effectiveDate: string
  expiryDate: string
  updateTimestamp: string
}
