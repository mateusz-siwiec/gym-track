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

async function openWorkout(page: Page, user: ApiUser) {
  await login(page, user)
  await page.goto('/workout')
  await page.waitForLoadState('networkidle')
  await page.getByRole('button', { name: 'Start workout' }).click()
  await expect(page.locator('#exercise-select')).toBeVisible()
  await page.getByRole('button', { name: 'Filter list' }).click()
}

async function openPlanEditor(page: Page, user: ApiUser) {
  await login(page, user)
  await page.goto('/plans/new')
  await expect(page.locator('#exercise-select')).toBeVisible()
}

async function logSet(request: APIRequestContext, user: ApiUser, name: string) {
  const exercise = await exerciseId(request, user, name)
  const session = await request.post(`${API}/api/workout-sessions`, auth(user))
  const sessionId = (await session.json()).id
  const logged = await request.post(`${API}/api/workout-sessions/${sessionId}/sets`, {
    ...auth(user),
    data: { exerciseId: exercise, reps: 8, weightKg: 40 },
  })
  expect(logged.ok()).toBe(true)
  await request.post(`${API}/api/workout-sessions/${sessionId}/end`, auth(user))
}

const pages = [
  ['workout page', openWorkout],
  ['plan editor', openPlanEditor],
] as const

for (const [label, open] of pages) {
  test(`${label}: picking an area and then a muscle narrows the list, combined with the name search`, async ({
    page,
    request,
  }) => {
    const user = await registerViaApi(request, 'expick-filter')
    await open(page, user)
    const select = page.locator('#exercise-select')
    const muscle = page.locator('#exercise-muscle')
    const total = await select.locator('option').count()

    await muscle.selectOption({ label: 'All: Chest' })
    await expect(select.locator('option', { hasText: /^Barbell Bench Press —/ })).toHaveCount(1)
    await expect(select.locator('option', { hasText: /^Barbell Row —/ })).toHaveCount(0)
    expect(await select.locator('option').count()).toBeLessThan(total)

    await muscle.selectOption({ label: 'Lower chest' })
    await expect(select.locator('option', { hasText: /^Barbell Bench Press —/ })).toHaveCount(0)
    await expect(select.locator('option:not([disabled])').first()).toContainText('Lower chest')

    await muscle.selectOption({ label: 'Mid chest' })
    await page.locator('#exercise-search').fill('bench')
    await expect(select.locator('option', { hasText: /^Barbell Bench Press —/ })).toHaveCount(1)
    await page.locator('#exercise-search').fill('zzzzzz')
    await expect(page.getByText('No exercises match your search.')).toBeVisible()

    await page.locator('#exercise-search').fill('')
    await muscle.selectOption({ label: 'All muscles' })
    await expect(select.locator('option')).toHaveCount(total)
  })

  test(`${label}: the selected exercise stays listed when the filter excludes it`, async ({ page, request }) => {
    const user = await registerViaApi(request, 'expick-keep')
    await open(page, user)
    const select = page.locator('#exercise-select')

    await page.locator('#exercise-search').fill('barbell bench press')
    await select.selectOption({ label: 'Barbell Bench Press — Mid chest' })
    await page.locator('#exercise-search').fill('')
    await page.locator('#exercise-muscle').selectOption({ label: 'Biceps' })
    await expect(select.locator('option:checked')).toHaveText('Barbell Bench Press — Mid chest')
  })

  test(`${label}: recently logged exercises appear in a Recent group, listed once`, async ({ page, request }) => {
    const user = await registerViaApi(request, 'expick-recent')
    await logSet(request, user, 'Barbell Row')
    await open(page, user)
    const select = page.locator('#exercise-select')

    const groups = select.locator('optgroup')
    await expect(groups).toHaveCount(2)
    await expect(groups.nth(0)).toHaveAttribute('label', 'Recent')
    await expect(groups.nth(1)).toHaveAttribute('label', 'Other exercises')
    await expect(groups.nth(0).locator('option')).toHaveText(['Barbell Row — Lats'])
    await expect(select.locator('option', { hasText: /^Barbell Row —/ })).toHaveCount(1)

    // The filter applies to Recent too: a non-matching muscle drops the group.
    await page.locator('#exercise-muscle').selectOption({ label: 'Biceps' })
    await expect(select.locator('optgroup[label="Recent"]')).toHaveCount(0)
  })
}
