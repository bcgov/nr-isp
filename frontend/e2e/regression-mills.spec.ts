import { firstListedMill } from './regression/mills'
import { expect, test } from './support/test'

test('the staff regression waits for a mill number and name after loading', async ({ page }) => {
  const showRows = (rows: string) =>
    page.setContent(`<main><table><tbody>${rows}</tbody></table></main>`)
  const mill = firstListedMill(page)

  await showRows('<tr aria-hidden="true"><td>…</td><td>…</td></tr>')
  await expect(mill).toHaveCount(0)
  await showRows('<tr><td colspan="10">No results found</td></tr>')
  await expect(mill).toHaveCount(0)
  await showRows('<tr><td>123</td><td> </td></tr><tr><td></td><td>Example Mill</td></tr>')
  await expect(mill).toHaveCount(0)

  await showRows('<tr><td>0</td><td>Example Mill</td></tr>')
  await expect(mill).toBeVisible()
})
