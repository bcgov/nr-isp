import { guardApiCalls } from './regression/api-guard'
import { MockSso, staffApprover } from './support/mock-sso'
import { expect, test } from './support/test'

test('the TEST regression stops writes in the browser and notices refused reads', async ({
  baseURL,
  context,
  page,
}) => {
  const sso = await MockSso.install(context, staffApprover)
  const apiCalls = await guardApiCalls(context, baseURL!)
  await page.goto('/')
  const statusOf = (path: string, method: string) =>
    page.evaluate(
      ([requestPath, requestMethod]) =>
        fetch(requestPath, { method: requestMethod }).then(
          (response) => response.status,
          () => 'not sent',
        ),
      [path, method],
    )

  for (const method of ['POST', 'PUT', 'PATCH', 'DELETE']) {
    expect(await statusOf('/api/mills/1?revisionCount=2', method)).toBe('not sent')
  }
  expect(sso.apiRequests).toEqual([])
  expect(apiCalls.blockedWrites).toEqual([
    'POST /api/mills/1',
    'PUT /api/mills/1',
    'PATCH /api/mills/1',
    'DELETE /api/mills/1',
  ])
  expect(apiCalls.failures).toEqual([])

  expect(await statusOf('/api/status', 'GET')).toBe(200)
  // The mocked API answers 401 without a token.
  expect(await statusOf('/api/session/me', 'GET')).toBe(401)
  expect(apiCalls.failures).toEqual(['401 GET /api/session/me'])
  await expect.poll(() => apiCalls.pending.size).toBe(0)
})
