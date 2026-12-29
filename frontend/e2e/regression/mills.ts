import type { Page } from '@playwright/test'

/** Loading placeholders also have cells. Require a mill number and name in the same data row. */
export const firstListedMill = (page: Page) =>
  page
    .getByRole('main')
    .getByRole('row')
    .filter({ has: page.locator('td:first-child', { hasText: /^\d+$/ }) })
    .filter({ has: page.locator('td:nth-child(2)', { hasText: /\S/ }) })
    .first()
