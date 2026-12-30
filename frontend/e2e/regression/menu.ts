import type { Locator } from '@playwright/test'
import { NAVIGATION } from '../../src/routes/navigation'

/** Chooses a page in the open side navigation, first opening the group that holds it. */
export const chooseFromMenu = async (menu: Locator, label: string): Promise<void> => {
  const group = NAVIGATION.find(
    (entry) => 'items' in entry && entry.items.some((item) => item.label === label),
  )
  if (group) {
    const groupButton = menu.getByRole('button', { name: group.label, exact: true })
    if ((await groupButton.getAttribute('aria-expanded')) === 'false') await groupButton.click()
  }
  await menu.getByRole('link', { name: label, exact: true }).click()
}
