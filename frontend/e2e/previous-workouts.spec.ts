import { expect, test } from '@playwright/test'
import { API, PASSWORD, auth, exerciseId, registerViaApi } from './helpers.js'

// The workout hint shows the latest workout of the plan and lets the user page back to the two before it.
test('older workouts of an exercise can be paged through in the workout hint', async ({ page, request }) => {
  const user = await registerViaApi(request, 'older-workouts')
  const bench = await exerciseId(request, user, 'Barbell Bench Press')
  const created = await request.post(`${API}/api/training-plans`, {
    ...auth(user),
    data: { name: 'Push day', entries: [{ exerciseId: bench, sets: 3, reps: 8 }] },
  })
  const planId = (await created.json()).id

  // Four ended workouts, oldest first; only the last three may show up.
  for (const weightKg of [40, 50, 55, 60]) {
    const session = await request.post(`${API}/api/workout-sessions`, { ...auth(user), data: { planId } })
    const sessionId = (await session.json()).id
    const logged = await request.post(`${API}/api/workout-sessions/${sessionId}/sets`, {
      ...auth(user),
      data: { exerciseId: bench, reps: 8, weightKg },
    })
    expect(logged.status()).toBe(201)
    await request.post(`${API}/api/workout-sessions/${sessionId}/end`, auth(user))
  }

  await page.addInitScript(() => localStorage.setItem('gymtrack.lang', 'en'))
  await page.goto('/login')
  await page.getByLabel('Email').fill(user.email)
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Log in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()

  await page.goto('/workout')
  await page.getByRole('button', { name: 'Start plan Push day' }).click()
  await page.getByLabel('Exercise').selectOption({ label: 'Barbell Bench Press — Mid chest' })

  const hint = page.locator('.previous-workout-hint')
  const older = hint.getByRole('button', { name: 'Older workout' })
  const newer = hint.getByRole('button', { name: 'Newer workout' })
  await expect(hint).toContainText('8 × 60 kg')
  await expect(newer).toBeDisabled()

  await older.click()
  await expect(hint).toContainText('2 of 3')
  await expect(hint).toContainText('8 × 55 kg')
  await expect(hint).not.toContainText('8 × 60 kg')

  await older.click()
  await expect(hint).toContainText('8 × 50 kg')
  // The fourth workout back (40 kg) is out of reach.
  await expect(older).toBeDisabled()

  await newer.click()
  await expect(hint).toContainText('8 × 55 kg')
})
