import { expect, test } from '@playwright/test'
import type { APIRequestContext, Page } from '@playwright/test'
import { API, PASSWORD, auth, exerciseId, registerViaApi } from './helpers.js'
import type { ApiUser } from './helpers.js'

async function login(page: Page, user: ApiUser) {
  await page.addInitScript(() => localStorage.setItem('gymtrack.lang', 'en'))
  await page.goto('/login')
  await page.getByLabel('Email').fill(user.email)
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Log in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
}

async function startFreeForm(page: Page, request: APIRequestContext, user: ApiUser) {
  const response = await request.post(`${API}/api/workout-sessions`, auth(user))
  expect(response.status()).toBe(201)
  await login(page, user)
  await page.goto('/workout')
  await expect(page.getByLabel('Exercise')).toBeVisible()
}

test('the picker-area trigger follows the selected exercise and is muscles-only for a custom one', async ({
  page,
  request,
}) => {
  const user = await registerViaApi(request, 'tech-picker')
  const custom = `Tech Custom ${Date.now()}`
  const created = await request.post(`${API}/api/exercises`, {
    ...auth(user),
    data: { name: custom, primaryMuscleGroup: 'BICEPS', secondaryMuscleGroups: [] },
  })
  expect(created.ok()).toBe(true)
  const customId = (await created.json()).id as string
  const bench = await exerciseId(request, user, 'Barbell Bench Press')
  const incline = await exerciseId(request, user, 'Incline Dumbbell Press')
  await startFreeForm(page, request, user)

  const anyTrigger = page.getByRole('button', { name: /^How to do/ })
  await expect(anyTrigger).toHaveCount(0)

  await page.getByLabel('Exercise').selectOption(bench)
  const benchTrigger = page.getByRole('button', { name: 'How to do Barbell Bench Press' })
  await expect(benchTrigger).toBeVisible()
  await benchTrigger.click()
  await expect(page.getByRole('tooltip')).toContainText('Lie back with your eyes under the bar')

  await page.getByLabel('Exercise').selectOption(incline)
  const inclineTrigger = page.getByRole('button', { name: 'How to do Incline Dumbbell Press' })
  await expect(inclineTrigger).toBeVisible()
  await expect(benchTrigger).toHaveCount(0)
  await inclineTrigger.click()
  await expect(page.getByRole('tooltip')).toContainText('Set the bench to a 30 to 45 degree incline')
  await expect(page.getByRole('tooltip')).not.toContainText('Lie back with your eyes under the bar')

  await page.getByLabel('Exercise').selectOption(customId)
  await expect(anyTrigger).toHaveCount(0)
  const customTrigger = page.getByRole('button', { name: `Muscles worked: ${custom}` })
  await expect(customTrigger).toBeVisible()
  // The tooltip stays mounted across the switch, so the panel opened for the previous exercise may still be open;
  // clicking with a mouse keeps it open. Either way it must now show the custom exercise's map and no built-in cues.
  await customTrigger.click()
  await expect(page.getByRole('tooltip')).toBeVisible()
  await expect(page.getByRole('tooltip')).not.toContainText('Proper technique')
  await expect(page.getByRole('tooltip').locator('.technique-list')).toHaveCount(0)
})

test('substitute suggestions expose the trigger for built-in exercises', async ({ page, request }) => {
  const user = await registerViaApi(request, 'tech-subs')
  const bench = await exerciseId(request, user, 'Barbell Bench Press')
  await startFreeForm(page, request, user)

  await page.getByLabel('Exercise').selectOption(bench)
  await page.getByRole('button', { name: 'Find substitute' }).click()
  const panel = page.locator('.substitute-panel')
  const items = panel.locator('.substitute-item')
  await expect(items.first()).toBeVisible()
  const triggers = panel.getByRole('button', { name: /^(How to do |Muscles worked: )/ })
  await expect(triggers).toHaveCount(await items.count())

  await triggers.first().click()
  await expect(panel.getByRole('tooltip')).toBeVisible()
  await expect(panel.getByRole('tooltip')).toContainText('Muscles worked')
  // The suggestions are the first few exercises of the muscle group alphabetically, which are mostly catalog
  // additions without technique cues yet (V20), so the cue text itself is asserted in exercises-list.spec.ts.
})

// The panel is taller than the room below a row in a short list, which used to lengthen the page while it was open and
// make everything jump back when it closed.
async function openFirstPanelOnShortList(page: Page, request: APIRequestContext, prefix: string) {
  const user = await registerViaApi(request, prefix)
  await login(page, user)
  await page.goto('/exercises')
  await page.getByLabel('Muscle', { exact: true }).selectOption('LOWER_CHEST')
  const trigger = page.getByRole('button', { name: /^How to do / }).first()
  await expect(trigger).toBeVisible()
  const pageHeight = () => page.evaluate(() => document.documentElement.scrollHeight)
  const heightBefore = await pageHeight()
  await trigger.hover()
  const panel = page.getByRole('tooltip')
  await expect(panel).toBeVisible()
  return { panel, heightBefore, pageHeight }
}

test('opening the panel keeps the page height and the panel inside the viewport', async ({ page, request }) => {
  const { panel, heightBefore, pageHeight } = await openFirstPanelOnShortList(page, request, 'tech-height')
  expect(await pageHeight()).toBe(heightBefore)
  const box = (await panel.boundingBox())!
  const viewport = page.viewportSize()!
  expect(box.y).toBeGreaterThanOrEqual(0)
  expect(box.y + box.height).toBeLessThanOrEqual(viewport.height)

  // Leaving closes it and the page does not move.
  await page.mouse.move(5, 5)
  await expect(panel).toHaveCount(0)
  expect(await pageHeight()).toBe(heightBefore)
})

test.describe('short viewport', () => {
  test.use({ viewport: { width: 1280, height: 500 } })

  test('a panel taller than the viewport scrolls inside itself instead of moving the page', async ({
    page,
    request,
  }) => {
    const { panel, heightBefore, pageHeight } = await openFirstPanelOnShortList(page, request, 'tech-short')
    const box = (await panel.boundingBox())!
    expect(box.y).toBeGreaterThanOrEqual(0)
    expect(box.y + box.height).toBeLessThanOrEqual(500)
    expect(await panel.evaluate((element) => element.scrollHeight > element.clientHeight)).toBe(true)

    // The trigger stays uncovered (the panel opens beside it), so it can still be clicked.
    const trigger = page.getByRole('button', { name: /^How to do / }).first()
    const triggerBox = (await trigger.boundingBox())!
    expect(box.x + box.width <= triggerBox.x || box.x >= triggerBox.x + triggerBox.width).toBe(true)

    await panel.hover()
    const scrollYBefore = await page.evaluate(() => window.scrollY)
    await page.mouse.wheel(0, 400)
    await expect.poll(() => panel.evaluate((element) => element.scrollTop)).toBeGreaterThan(0)
    expect(await page.evaluate(() => window.scrollY)).toBe(scrollYBefore)
    expect(await pageHeight()).toBe(heightBefore)
    await expect(panel).toBeVisible()
  })
})

test.describe('touch', () => {
  test.use({ hasTouch: true, isMobile: true })

  test('tapping the trigger toggles the cues', async ({ page, request }) => {
    const user = await registerViaApi(request, 'tech-touch')
    const bench = await exerciseId(request, user, 'Barbell Bench Press')
    await startFreeForm(page, request, user)

    await page.getByLabel('Exercise').selectOption(bench)
    const button = page.getByRole('button', { name: 'How to do Barbell Bench Press' })
    await button.tap()
    await expect(page.getByRole('tooltip')).toBeVisible()
    await button.tap()
    await expect(page.getByRole('tooltip')).toHaveCount(0)
  })
})
