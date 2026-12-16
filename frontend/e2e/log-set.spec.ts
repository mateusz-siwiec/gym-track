import { expect, test } from '@playwright/test'
import { registerViaUi, uniqueEmail } from './helpers.js'

test('register, log a set in a workout, and see it in history', async ({ page, request }) => {
  await page.addInitScript(() => {
    localStorage.setItem('gymtrack.lang', 'en')
  })

  // Register a brand new user.
  await registerViaUi(page, request, uniqueEmail('e2e'))

  // Start a free-form workout.
  await page.goto('/workout')
  await page.getByRole('button', { name: 'Start workout' }).click()

  // Log one set on a preloaded exercise.
  await page.getByLabel('Exercise').selectOption({ label: 'Barbell Bench Press — Mid chest' })
  await page.getByLabel('Reps').fill('8')
  await page.getByLabel('Weight (kg)').fill('60')
  await page.getByRole('button', { name: 'Log set' }).click()

  const sessionSets = page.getByRole('list').filter({ hasText: 'Barbell Bench Press' })
  await expect(sessionSets.getByText('8 × 60 kg')).toBeVisible()
  await expect(sessionSets.getByRole('img', { name: 'Set taken to failure' })).toHaveCount(0)

  // A set logged with "To failure" ticked gets the badge, and the checkbox resets.
  const toFailure = page.getByRole('checkbox', { name: 'To failure' })
  await toFailure.check()
  await page.getByLabel('Reps').fill('6')
  await page.getByRole('button', { name: 'Log set' }).click()
  await expect(sessionSets.getByText('6 × 60 kg')).toBeVisible()
  await expect(sessionSets.getByRole('img', { name: 'Set taken to failure' })).toHaveCount(1)
  await expect(toFailure).not.toBeChecked()

  // End the session.
  await page.getByRole('button', { name: 'End workout' }).click()
  await page.getByRole('button', { name: 'Confirm' }).click()
  await expect(page.getByRole('button', { name: 'Start workout' })).toBeVisible()

  // The set shows up in history.
  await page.getByRole('link', { name: 'History' }).click()
  await page.locator('a.history-row').first().click()
  await expect(page.getByRole('heading', { name: 'Barbell Bench Press' })).toBeVisible()
  await expect(page.getByText('Set 1: 8 × 60 kg')).toBeVisible()
})
