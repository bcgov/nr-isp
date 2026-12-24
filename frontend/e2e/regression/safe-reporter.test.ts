import type { FullConfig, FullResult, Suite, TestCase, TestResult } from '@playwright/test/reporter'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import SafeReporter from './safe-reporter'

const testCase = (status: TestResult['status'], errors: TestResult['errors'] = []) =>
  ({
    title: 'lists mills',
    location: { file: '/workspace/frontend/e2e/regression/staff.regression.spec.ts', line: 111 },
    results: [
      {
        status,
        errors,
        stdout: ['private-output'],
        attachments: [{ name: 'private-attachment', contentType: 'text/plain' }],
      },
    ],
  }) as unknown as TestCase

const report = async (test: TestCase, runStatus: FullResult['status']) => {
  const reporter = new SafeReporter()
  reporter.onBegin({} as FullConfig, { allTests: () => [test] } as Suite)
  reporter.onTestEnd(test, test.results[0])
  return reporter.onEnd({ status: runStatus } as FullResult)
}

describe('safe reporter', () => {
  let output: string[]

  beforeEach(() => {
    output = []
    vi.spyOn(console, 'log').mockImplementation((line: string) => void output.push(line))
  })

  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllEnvs()
  })

  it('prints where and how a test failed, and nothing the error contains', async () => {
    const failed = testCase('failed', [
      {
        message:
          'expect(locator).toBeVisible() failed\nExpected: private-mill\nAuthorization: Bearer private-token',
        stack:
          'Error: private-mill\n    at openFromMenu (/workspace/frontend/e2e/regression/staff.regression.spec.ts:20:55)\n    at https://private-host.example.test/private.ts:1:1',
        snippet: 'private-snippet',
        value: 'private-value',
      },
    ])

    await report(failed, 'failed')

    expect(output).toEqual([
      'Running 1 regression tests',
      '[1/1] failed: staff.regression.spec.ts:111 lists mills',
      '  Expected page content did not render',
      '    at e2e/regression/staff.regression.spec.ts:20:55',
      'Regression failed: 1 failed',
    ])
  })

  it.each([
    ['page.goto: net::ERR_CONNECTION_REFUSED at https://private', 'ERR_CONNECTION_REFUSED'],
    ['The regression IDIR signed in but has no ISP access', 'Signed in without ISP access'],
    ['IDIR login was rejected by the identity provider.', 'Login did not complete'],
    ['must hold ISP_APPROVER and no other role', 'Account does not hold ISP_APPROVER alone'],
    ['ISP API call failed\n+ "403 GET /api/private"', 'ISP API call failed'],
    ['ISP API write was blocked\n+ "PUT /api/private"', 'Blocked a write to TEST'],
    ['Test timeout of 180000ms exceeded. private', 'Operation timed out'],
    ['expected private to equal private', 'Assertion or application error'],
  ])('puts "%s" in a category', (message, category) => {
    new SafeReporter().onError({ message })

    expect(output).toHaveLength(1)
    expect(output[0]).toContain(category)
    expect(output[0]).not.toContain('private')
  })

  it('fails a CI run in which no test passed', async () => {
    vi.stubEnv('CI', 'true')
    expect(await report(testCase('skipped'), 'passed')).toEqual({ status: 'failed' })
    expect(output.at(-1)).toBe('Regression failed: 1 skipped')
    expect(await report(testCase('passed'), 'passed')).toBeUndefined()
  })
})
