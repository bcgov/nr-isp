import type { Page } from '@playwright/test'
import { MockMillsApi } from './support/mock-mills-api'
import { MockSso, staffApprover, type Persona } from './support/mock-sso'
import { expect, test } from './support/test'

const staffAdministrator: Persona = {
  subject: 'staff-administrator@azureidir',
  session: { ...staffApprover.session, roles: ['ISP_ADMIN'] },
}

const openMills = async (page: Page): Promise<MockMillsApi> => {
  await MockSso.install(page, staffAdministrator)
  const api = await MockMillsApi.install(page)
  await page.goto('/mills')
  await page.getByRole('button', { name: 'Log in with IDIR', exact: true }).click()
  await page.getByRole('button', { name: 'Search', exact: true }).click()
  await expect(millRow(page, 'Alder Creek Sawmill')).toBeVisible()
  return api
}

const logOut = async (page: Page) => {
  await page.getByRole('button', { name: 'My profile' }).click()
  await page.getByRole('button', { name: 'Log out' }).click()
}

const millRow = (page: Page, text: string) => page.getByRole('row').filter({ hasText: text })

const panel = (page: Page) => page.getByRole('complementary')

const field = (page: Page, name: string) => panel(page).getByRole('textbox', { name, exact: true })

const zoneField = (page: Page) => panel(page).getByRole('combobox', { name: 'Zone' })

const chooseZone = async (page: Page, name: string) => {
  await zoneField(page).click()
  await page.getByRole('option', { name }).click()
}

const saveButton = (page: Page) => page.getByRole('button', { name: 'Save mill' })

const discardPrompt = (page: Page) => page.getByRole('dialog', { name: 'Discard changes?' })

const message = (page: Page, title: string) => page.getByRole('status').filter({ hasText: title })

const addMillButton = (page: Page) => page.getByRole('button', { name: 'Add mill' })

test.describe('Mills maintenance with a mocked API', () => {
  test('adds a mill after correcting what is missing', async ({ page }) => {
    const api = await openMills(page)
    await addMillButton(page).click()
    await expect(panel(page).getByText('Required fields')).toBeVisible()

    await saveButton(page).click()
    await expect(page.getByText('Mill number is required.')).toBeVisible()
    await expect(field(page, 'Mill number')).toBeFocused()
    expect(api.writes).toHaveLength(0)

    await field(page, 'Mill number').fill('104')
    await field(page, 'Mill name').fill('Douglas Lake Sawmill')
    await chooseZone(page, '02 - Northern Interior')
    await field(page, 'Client number').fill('00012345')
    await field(page, 'Client location').fill('00')
    await field(page, 'Comments').fill('Opened in spring')
    // Typed and left with a click on Save, which is when a date picker could lose it.
    await field(page, 'Effective date').fill('2026-4-1')
    await saveButton(page).click()

    await expect(message(page, 'Mill 104 added')).toBeVisible()
    await expect(panel(page)).toHaveCount(0)
    await expect(millRow(page, 'Douglas Lake Sawmill')).toBeVisible()
    await expect(addMillButton(page)).toBeFocused()
    expect(api.writes).toEqual([
      {
        method: 'POST',
        path: '/api/mills',
        search: '',
        body: {
          millNumber: 104,
          millName: 'Douglas Lake Sawmill',
          ispSellPriceZoneCode: '02',
          clientNumber: '00012345',
          clientLocnCode: '00',
          effectiveDate: '2026-04-01',
          expiryDate: '9999-12-31',
          comments: 'Opened in spring',
        },
      },
    ])
  })

  test('shows why the API refused a mill, then adds it as a new version', async ({ page }) => {
    const api = await openMills(page)
    // Versions of one mill number cannot share a day, so the current one ends before the new one.
    api.changeAsAnotherUser(50, { expiryDate: '2029-12-31' })
    await addMillButton(page).click()
    await field(page, 'Mill number').fill('101')
    await field(page, 'Mill name').fill('Alder Creek Sawmill')
    await chooseZone(page, '01 - Southern Interior')
    await field(page, 'Client number').fill('00067890')
    await field(page, 'Client location').fill('00')
    await field(page, 'Effective date').fill('2030-01-01')
    await field(page, 'Comments').fill('New owner')
    await saveButton(page).click()

    await expect(
      panel(page).getByRole('alert').filter({ hasText: 'Mill number 101 already exists.' }),
    ).toBeInViewport()
    await panel(page).getByText('New version of an existing mill number').click()
    await saveButton(page).click()

    await expect(message(page, 'New version of mill 101 added')).toBeVisible()
    expect(api.writes.map((write) => write.path)).toEqual(['/api/mills', '/api/mills/101/versions'])
  })

  test('edits a mill with the keyboard and returns focus to its row', async ({ page }) => {
    const api = await openMills(page)
    const editButton = page.getByRole('button', { name: /^Edit mill 101,/ })
    await editButton.focus()
    await page.keyboard.press('Enter')

    await expect(field(page, 'Mill number')).not.toBeEditable()
    await expect(field(page, 'Mill name')).toBeFocused()
    await page.keyboard.press('ControlOrMeta+a')
    await page.keyboard.type('Alder Creek Planer')
    await saveButton(page).focus()
    await page.keyboard.press('Enter')

    await expect(message(page, 'Mill 101 saved')).toBeInViewport()
    await expect(millRow(page, 'Alder Creek Planer')).toBeVisible()
    await expect(editButton).toBeFocused()
    expect(api.writes).toEqual([
      {
        method: 'PUT',
        path: '/api/mills/50',
        search: '',
        body: {
          millName: 'Alder Creek Planer',
          ispSellPriceZoneCode: '01',
          clientNumber: '00012345',
          clientLocnCode: '00',
          effectiveDate: '2015-04-01',
          expiryDate: '9999-12-31',
          comments: 'Two shifts',
          revisionCount: 1,
        },
      },
    ])
  })

  test('shows the whole editor beside the open menu on a small screen', async ({ page }) => {
    await openMills(page)
    const sideNavigation = page.getByRole('navigation', { name: 'Side navigation' })
    const editorOverlap = async () => {
      const [menuBox, editorBox] = [
        await sideNavigation.boundingBox(),
        await panel(page).boundingBox(),
      ]
      return menuBox!.x + menuBox!.width - editorBox!.x
    }

    await page.setViewportSize({ width: 672, height: 900 })
    await addMillButton(page).click()
    await expect(page.getByRole('button', { name: 'Close menu' })).toBeVisible()
    await expect.poll(editorOverlap).toBe(0)

    // Below 672px the menu starts closed, and the user can open it beside the editor.
    await page.setViewportSize({ width: 600, height: 900 })
    await expect.poll(editorOverlap).toBeLessThanOrEqual(0)
    await page.getByRole('button', { name: 'Open menu' }).click()
    await expect.poll(async () => (await sideNavigation.boundingBox())?.width).toBe(256)
    expect(await editorOverlap()).toBe(0)
  })

  test('makes the user choose a zone for a mill recorded without one', async ({ page }) => {
    const api = await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 102, in effect from Apr 1, 2015/ }).click()
    await expect(zoneField(page)).toContainText('Select...')
    await field(page, 'Comments').fill('Zone recorded')
    await saveButton(page).click()

    await expect(panel(page).getByText('Zone is required.')).toBeVisible()
    await expect(zoneField(page)).toBeFocused()
    await expect(zoneField(page)).toHaveAttribute('aria-required', 'true')
    expect(api.writes).toHaveLength(0)

    await chooseZone(page, '02 - Northern Interior')
    await saveButton(page).click()
    await expect(message(page, 'Mill 102 saved')).toBeVisible()
    expect(api.writes).toMatchObject([
      { path: '/api/mills/100', body: { ispSellPriceZoneCode: '02' } },
    ])
  })

  test('keeps both edited dates visible and sends them again after a refused save', async ({
    page,
  }) => {
    const api = await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    await page.route(
      '**/api/mills/50',
      (route) =>
        route.fulfill({ status: 400, contentType: 'text/plain', body: 'Unknown client location' }),
      { times: 1 },
    )
    await field(page, 'Effective date').fill('2024-02-29')
    await field(page, 'Expiry date').fill('2030-01-15')
    await saveButton(page).click()

    await expect(panel(page).getByText('Unknown client location')).toBeVisible()
    await expect(field(page, 'Effective date')).toHaveValue('2024-02-29')
    await expect(field(page, 'Expiry date')).toHaveValue('2030-01-15')
    await field(page, 'Client location').fill('01')
    await saveButton(page).click()

    await expect(message(page, 'Mill 101 saved')).toBeVisible()
    expect(api.writes[0].body).toMatchObject({
      clientLocnCode: '01',
      effectiveDate: '2024-02-29',
      expiryDate: '2030-01-15',
    })
  })

  test('refuses impossible and incomplete dates without rolling them over or clearing them', async ({
    page,
  }) => {
    const api = await openMills(page)
    await addMillButton(page).click()
    await field(page, 'Mill number').fill('104')
    await field(page, 'Mill name').fill('Douglas Lake Sawmill')
    await chooseZone(page, '01 - Southern Interior')
    await field(page, 'Client number').fill('00012345')
    await field(page, 'Client location').fill('00')
    await field(page, 'Comments').fill('New mill')
    const effective = field(page, 'Effective date')
    const expiry = field(page, 'Expiry date')
    for (const date of ['2026-02-29', '2026-13-01']) {
      await effective.fill(date)
      await saveButton(page).click()
      await expect(effective).toHaveAttribute('aria-invalid', 'true')
      await expect(effective).toHaveValue(date)
      expect(api.writes).toHaveLength(0)
    }
    await effective.fill('2028-2-29')
    for (const { date, key } of [
      { date: '2030-02-30' },
      { date: '2030-04', key: 'Enter' },
      { date: 'bad date', key: 'Tab' },
      { date: 'today', key: 'Enter' },
    ]) {
      await expiry.fill(date)
      if (key) await expiry.press(key)
      if (key === 'Tab') await field(page, 'Comments').focus()
      await saveButton(page).click()
      await expect(expiry).toHaveAttribute('aria-invalid', 'true')
      await expect(expiry).toHaveValue(date)
      expect(api.writes).toHaveLength(0)
    }
    await expiry.clear()
    await saveButton(page).click()
    await expect(message(page, 'Mill 104 added')).toBeVisible()
    expect(api.writes[0].body).toMatchObject({
      effectiveDate: '2028-02-29',
      expiryDate: '9999-12-31',
    })
  })

  test('saves the day picked from the calendar after an invalid edit', async ({ page }) => {
    const api = await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    const effective = field(page, 'Effective date')
    await effective.fill('2015-04-31')
    await saveButton(page).click()
    await expect(effective).toHaveValue('2015-04-31')
    expect(api.writes).toHaveLength(0)

    await effective.click()
    await page.locator('.flatpickr-calendar.open [aria-label$="April 20, 2015"]').click()
    await expect(effective).toHaveValue('2015-04-20')
    await saveButton(page).click()
    await expect(message(page, 'Mill 101 saved')).toBeVisible()
    expect(api.writes[0].body).toMatchObject({ effectiveDate: '2015-04-20' })
  })

  test('refuses a stale edit until the mill is refreshed', async ({ page }) => {
    await page.clock.install()
    const api = await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    api.changeAsAnotherUser(50, { clientLocnCode: '07' })
    await field(page, 'Mill name').fill('Alder Creek Planer')
    await saveButton(page).click()

    const refusal = panel(page).getByRole('alert').filter({ hasText: 'This mill was updated' })
    await expect(refusal).toContainText('was changed by IDIR\\MBROWN')
    await expect(refusal).toContainText('Refresh to load the latest version')
    await expect(saveButton(page)).toHaveCount(0)

    await page.getByRole('button', { name: 'Refresh' }).click()
    await expect(refusal).toHaveCount(0)
    await expect(field(page, 'Mill name')).toHaveValue('Alder Creek Sawmill')
    await expect(field(page, 'Client location')).toHaveValue('07')

    await field(page, 'Mill name').fill('Alder Creek Planer')
    await saveButton(page).click()
    await expect(message(page, 'Mill 101 saved')).toBeInViewport()
    // It is still there well after a passing message would have gone, until the next action.
    await page.clock.fastForward('01:00')
    await expect(message(page, 'Mill 101 saved')).toBeVisible()
    await addMillButton(page).click()
    await expect(message(page, 'Mill 101 saved')).toHaveCount(0)
    expect(api.mills.find((mill) => mill.millId === 50)).toMatchObject({
      millName: 'Alder Creek Planer',
      clientLocnCode: '07',
    })
  })

  test('deletes a mill only after it is named and confirmed', async ({ page }) => {
    const api = await openMills(page)
    const deleteButton = page.getByRole('button', {
      name: 'Delete mill 102, in effect from Apr 1, 2022',
    })
    const dialog = page.getByRole('dialog', { name: /delete this mill/ })
    await deleteButton.click()
    await expect(dialog).toContainText(
      'Mill 102 (Birch Valley Lumber), in effect from Apr 1, 2022, will be deleted.',
    )
    await expect(dialog.getByRole('button', { name: 'Cancel' })).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
    await expect(deleteButton).toBeFocused()
    expect(api.writes).toHaveLength(0)

    await page.keyboard.press('Enter')
    await dialog.getByRole('button', { name: 'Delete', exact: true }).click()

    await expect(message(page, 'Mill 102 deleted')).toBeInViewport()
    // The row and its button are gone, so the next Tab continues from the page.
    await expect(page.getByRole('main')).toBeFocused()
    await expect(deleteButton).toHaveCount(0)
    // The other version of the mill number is untouched.
    await expect(millRow(page, 'Birch Valley Lumber')).toHaveCount(1)
    expect(api.writes).toEqual([
      { method: 'DELETE', path: '/api/mills/150', search: '?revisionCount=1', body: null },
    ])
  })

  test('says in the dialog why a mill cannot be deleted', async ({ page }) => {
    await openMills(page)
    await page.getByRole('button', { name: /^Delete mill 103,/ }).click()
    const dialog = page.getByRole('dialog', { name: /delete this mill/ })
    await dialog.getByRole('button', { name: 'Delete', exact: true }).click()

    await expect(dialog.getByRole('alert')).toContainText('it cannot be deleted')
    await dialog.getByRole('button', { name: 'Cancel' }).click()
    await expect(millRow(page, 'Cedar Flats Chipping')).toBeVisible()
  })

  test('asks before unsaved edits are lost by leaving the page', async ({ page }) => {
    const api = await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    await field(page, 'Mill name').fill('Half typed')

    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(discardPrompt(page)).toBeVisible()
    await page.getByRole('button', { name: 'Keep editing' }).click()
    await expect(page).toHaveURL(/\/mills$/)
    await expect(field(page, 'Mill name')).toHaveValue('Half typed')

    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    await page.getByRole('button', { name: 'Discard changes' }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()
    expect(api.writes).toHaveLength(0)
  })

  test('asks before unsaved edits are lost by closing the editor or the tab', async ({ page }) => {
    await openMills(page)
    await addMillButton(page).click()
    await page.keyboard.press('Escape')
    await expect(panel(page)).toHaveCount(0)

    await addMillButton(page).click()
    await field(page, 'Mill name').fill('Half typed')
    const browserPrompt = page.waitForEvent('dialog')
    await page.close({ runBeforeUnload: true })
    const prompt = await browserPrompt
    expect(prompt.type()).toBe('beforeunload')
    await prompt.dismiss()

    await expect(field(page, 'Mill name')).toHaveValue('Half typed')
    await field(page, 'Mill name').press('Escape')
    await page.getByRole('button', { name: 'Discard changes' }).click()
    await expect(panel(page)).toHaveCount(0)
    await expect(addMillButton(page)).toBeFocused()
  })

  test('stays to say that a mill was deleted when the user left during its save', async ({
    page,
  }) => {
    const api = await openMills(page)
    let answerSave = () => {}
    const saveAnswered = new Promise<void>((resolve) => (answerSave = resolve))
    await page.route('**/api/mills/50', async (route) => {
      await saveAnswered
      await route.fallback()
    })
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    await field(page, 'Mill name').fill('Alder Creek Planer')
    api.mills = api.mills.filter((mill) => mill.millId !== 50)
    await saveButton(page).click()
    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    answerSave()

    await expect(page.getByText('Unable to save mill')).toBeVisible()
    await expect(page).toHaveURL(/\/mills$/)
    await expect(panel(page)).toHaveCount(0)

    await page.getByRole('link', { name: 'Inbox', exact: true }).click()
    await expect(page.getByRole('heading', { level: 1, name: 'Inbox' })).toBeVisible()
  })

  test('logging out in another tab clears a dirty mill editor without prompting', async ({
    page,
    context,
  }) => {
    const otherTab = await context.newPage()
    await MockSso.install(otherTab, staffAdministrator)
    await otherTab.goto('/')
    await otherTab.getByRole('button', { name: 'Log in with IDIR', exact: true }).click()
    await expect(otherTab.getByRole('button', { name: 'My profile' })).toBeVisible()
    await openMills(page)
    await page.getByRole('button', { name: /^Edit mill 101,/ }).click()
    await field(page, 'Mill name').fill('Unsaved name')
    const prompts: string[] = []
    page.on('dialog', (dialog) => {
      prompts.push(dialog.type())
      void dialog.dismiss()
    })

    await logOut(otherTab)

    for (const tab of [otherTab, page]) {
      await expect(tab.getByRole('button', { name: 'Log in with IDIR', exact: true })).toBeVisible()
    }
    expect(prompts).toEqual([])
    await expect(panel(page)).toHaveCount(0)
    await expect(millRow(page, 'Alder Creek Sawmill')).toHaveCount(0)
  })

  test('logging out is never held by unsaved edits', async ({ page }) => {
    await openMills(page)
    await addMillButton(page).click()
    await field(page, 'Mill name').fill('Half typed')
    const prompts: string[] = []
    page.on('dialog', (dialog) => {
      prompts.push(dialog.type())
      void dialog.accept()
    })

    await logOut(page)

    await expect(page.getByRole('button', { name: 'Log in with IDIR', exact: true })).toBeVisible()
    expect(prompts).toEqual([])
  })
})
