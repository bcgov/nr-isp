import type { Page, Route } from '@playwright/test'

export type MockMill = {
  millId: number
  millNumber: number
  millName: string
  ispSellPriceZoneCode: string | null
  clientNumber: string
  clientLocnCode: string
  effectiveDate: string
  expiryDate: string
  comments: string | null
  revisionCount: number
  updateUserid: string
  updateTimestamp: string
}

export type MillRequest = { method: string; path: string; search: string; body: unknown }

const ZONES = [
  ['01', 'Southern Interior'],
  ['02', 'Northern Interior'],
].map(([ispSellPriceZoneCode, description]) => ({
  ispSellPriceZoneCode,
  description,
  effectiveDate: '1990-01-01',
  expiryDate: '9999-12-31',
  updateTimestamp: '2024-01-01T00:00:00Z',
}))

const mill = (
  millId: number,
  millNumber: number,
  millName: string,
  overrides: Partial<MockMill> = {},
): MockMill => ({
  millId,
  millNumber,
  millName,
  ispSellPriceZoneCode: '01',
  clientNumber: '00012345',
  clientLocnCode: '00',
  effectiveDate: '2015-04-01',
  expiryDate: '9999-12-31',
  comments: null,
  revisionCount: 1,
  updateUserid: 'IDIR\\JSMITH',
  updateTimestamp: '2025-03-04T10:20:30Z',
  ...overrides,
})

const json = (route: Route, status: number, body: unknown) =>
  route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) })

const refusal = (route: Route, status: number, message: string) =>
  route.fulfill({ status, contentType: 'text/plain;charset=UTF-8', body: message })

/**
 * A stand-in for the mills endpoints that keeps its mills in memory. Like the API, it refuses an edit
 * or a delete sent with an old revision count, and a new version that shares a day with another
 * version of its mill number. Install it after MockSso, whose own catch-all for the API answers 404
 * here.
 */
export class MockMillsApi {
  mills: MockMill[] = [
    mill(50, 101, 'Alder Creek Sawmill', { comments: 'Two shifts' }),
    mill(100, 102, 'Birch Valley Lumber', {
      expiryDate: '2022-03-31',
      ispSellPriceZoneCode: null,
    }),
    mill(150, 102, 'Birch Valley Lumber', {
      clientNumber: '00067890',
      effectiveDate: '2022-04-01',
      ispSellPriceZoneCode: '02',
    }),
    mill(200, 103, 'Cedar Flats Chipping', { ispSellPriceZoneCode: '02' }),
  ]
  readonly writes: MillRequest[] = []
  /** Mills with sales summary reports, which cannot be deleted. */
  readonly millIdsWithReports = new Set([200])

  static async install(page: Page): Promise<MockMillsApi> {
    const api = new MockMillsApi()
    await page.route(
      (url) => /^\/api\/mills(\/|$)/.test(url.pathname),
      (route) => api.handle(route),
    )
    await page.route(
      (url) => url.pathname === '/api/isp-sell-price-zone-codes',
      (route) => json(route, 200, ZONES),
    )
    return api
  }

  /** Saves a change to a mill as another user would, after the page has read it. */
  changeAsAnotherUser(millId: number, change: Partial<MockMill>) {
    this.mills = this.mills.map((current) =>
      current.millId === millId
        ? {
            ...current,
            ...change,
            revisionCount: current.revisionCount + 1,
            updateUserid: 'IDIR\\MBROWN',
          }
        : current,
    )
  }

  private handle(route: Route) {
    const request = route.request()
    const url = new URL(request.url())
    if (request.method() === 'GET') return json(route, 200, this.mills)

    const body = request.postDataJSON() as Partial<MockMill> | null
    this.writes.push({
      method: request.method(),
      path: url.pathname,
      search: url.search,
      body,
    })
    if (request.method() === 'POST') return this.add(route, url.pathname, body ?? {})

    const millId = Number(url.pathname.split('/').at(-1))
    const current = this.mills.find((candidate) => candidate.millId === millId)
    if (!current) return refusal(route, 409, `The mill you edited (ID ${millId}) no longer exists.`)
    const isDelete = request.method() === 'DELETE'
    const readRevision = isDelete
      ? Number(url.searchParams.get('revisionCount'))
      : body?.revisionCount
    if (readRevision !== current.revisionCount) {
      return refusal(
        route,
        409,
        `Mill ${current.millNumber} was changed by ${current.updateUserid} after you opened it, ` +
          (isDelete
            ? 'so it was not deleted. Review the current values before deleting it.'
            : 'so your change was not saved. Review the current values and make your change again.'),
      )
    }
    return isDelete ? this.delete(route, current) : this.edit(route, current, body ?? {})
  }

  private add(route: Route, path: string, body: Partial<MockMill>) {
    const isNewVersion = path.endsWith('/versions')
    const exists = this.mills.some((candidate) => candidate.millNumber === body.millNumber)
    if (exists && !isNewVersion) {
      return refusal(
        route,
        400,
        `Mill number ${body.millNumber} already exists. To record a new owner or period for it, ` +
          'add a new version of that mill number instead.',
      )
    }
    const added = {
      ...mill(1000 + this.mills.length, body.millNumber ?? 0, body.millName ?? ''),
      ...body,
      revisionCount: 0,
    }
    const overlapped = this.mills.find(
      (other) =>
        other.millNumber === added.millNumber &&
        added.effectiveDate <= other.expiryDate &&
        other.effectiveDate <= added.expiryDate,
    )
    if (overlapped) {
      return refusal(
        route,
        400,
        `These dates overlap the version of mill ${overlapped.millNumber} in effect from ` +
          `${overlapped.effectiveDate} to ${overlapped.expiryDate}.`,
      )
    }
    this.mills = [...this.mills, added]
    return json(route, 201, added)
  }

  private edit(route: Route, current: MockMill, body: Partial<MockMill>) {
    const edited = { ...current, ...body, revisionCount: current.revisionCount + 1 }
    this.mills = this.mills.map((candidate) =>
      candidate.millId === current.millId ? edited : candidate,
    )
    return json(route, 200, edited)
  }

  private delete(route: Route, current: MockMill) {
    if (this.millIdsWithReports.has(current.millId)) {
      return refusal(
        route,
        400,
        `Mill ${current.millNumber} has sales summary reports, so it cannot be deleted.`,
      )
    }
    this.mills = this.mills.filter((candidate) => candidate.millId !== current.millId)
    return route.fulfill({ status: 204 })
  }
}
