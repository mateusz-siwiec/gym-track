import { expect, test } from '@playwright/test'
import type { Page } from '@playwright/test'
import {
  API,
  PASSWORD,
  auth,
  registerUnverifiedViaApi,
  registerViaApi,
  tokenFromLink,
  uniqueEmail,
  waitForMailLink,
} from './helpers.js'

const NEW_PASSWORD = 'N3w-passw0rd-e2e!'

async function useEnglish(page: Page) {
  await page.addInitScript(() => localStorage.setItem('gymtrack.lang', 'en'))
}

async function logIn(page: Page, email: string, password: string) {
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Log in', exact: true }).click()
}

test('a new account is locked out until its address is confirmed with the link and the password', async ({
  page,
  request,
}) => {
  const email = uniqueEmail('mail-verify')
  await useEnglish(page)

  await page.goto('/register')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Register', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Check your inbox' })).toBeVisible()
  await expect(page.getByText(email)).toBeVisible()
  const link = await waitForMailLink(request, email, 'verify-email')

  await page.goto('/login')
  await logIn(page, email, PASSWORD)
  await expect(page.getByText('Confirm your email address before logging in.')).toBeVisible()
  await expect(page).toHaveURL(/\/login/)

  // The registration mail counts against the one-per-minute limit, so no second mail is expected here:
  // only the neutral message, and the first link must keep working.
  await page.getByRole('button', { name: 'Resend the confirmation email' }).click()
  await expect(
    page.getByText('If this address is waiting for confirmation, a new link is on its way.'),
  ).toBeVisible()
  await expect(page.getByRole('button', { name: /^You can resend in/ })).toBeDisabled()

  await page.goto(link)
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Confirm and log in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
})

test('a password reset logs out the existing session and only the new password works', async ({
  page,
  request,
  browser,
}) => {
  const user = await registerViaApi(request, 'mail-reset')
  await useEnglish(page)
  await page.goto('/login')
  await logIn(page, user.email, PASSWORD)
  await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible()

  // The reset happens in a separate browser context: in the same one, the reset page would clear the
  // stored token itself and hide whether the backend revoked the session.
  const otherContext = await browser.newContext()
  try {
    const other = await otherContext.newPage()
    await useEnglish(other)
    await other.goto('/login')
    await other.getByRole('link', { name: 'Forgot your password?' }).click()
    await other.getByLabel('Email').fill(user.email)
    await other.getByRole('button', { name: 'Send the link', exact: true }).click()
    await expect(other.getByText('If an account with this address exists')).toBeVisible()

    await other.goto(await waitForMailLink(request, user.email, 'reset-password'))
    await other.getByLabel('New password').fill(NEW_PASSWORD)
    await other.getByRole('button', { name: 'Set password', exact: true }).click()
    await expect(other.getByText('Your password has been changed.')).toBeVisible()

    expect((await request.get(`${API}/api/users/me`, auth(user))).status()).toBe(401)
    // Client-side navigation: the next API call gets the 401 and sends the open app to /login.
    await page.getByRole('link', { name: 'History' }).click()
    await expect(page).toHaveURL(/\/login/)

    await logIn(other, user.email, PASSWORD)
    await expect(other.getByText('Invalid email or password.')).toBeVisible()
    await logIn(other, user.email, NEW_PASSWORD)
    await expect(other.getByRole('heading', { name: 'Dashboard' })).toBeVisible()
  } finally {
    await otherContext.close()
  }
})

test('a used confirmation link shows an error', async ({ page, request }) => {
  const email = uniqueEmail('mail-used-verify')
  await registerUnverifiedViaApi(request, email)
  const link = await waitForMailLink(request, email, 'verify-email')
  const verified = await request.post(`${API}/api/auth/verify-email`, {
    data: { token: tokenFromLink(link), password: PASSWORD },
  })
  expect(verified.status()).toBe(200)

  await useEnglish(page)
  await page.goto(link)
  await page.getByLabel('Password').fill(PASSWORD)
  await page.getByRole('button', { name: 'Confirm and log in', exact: true }).click()
  await expect(page.getByRole('alert')).toHaveText('This link is invalid or has expired.')
})

test('a used reset link shows an error', async ({ page, request }) => {
  const user = await registerViaApi(request, 'mail-used-reset')
  const requested = await request.post(`${API}/api/auth/forgot-password`, { data: { email: user.email } })
  expect(requested.status()).toBe(202)
  const link = await waitForMailLink(request, user.email, 'reset-password')
  const reset = await request.post(`${API}/api/auth/reset-password`, {
    data: { token: tokenFromLink(link), password: NEW_PASSWORD },
  })
  expect(reset.status()).toBe(204)

  await useEnglish(page)
  await page.goto(link)
  await page.getByLabel('New password').fill(NEW_PASSWORD)
  await page.getByRole('button', { name: 'Set password', exact: true }).click()
  await expect(page.getByRole('alert')).toHaveText('This link is invalid or has expired.')
  await expect(page.getByRole('link', { name: 'Request a new link' })).toBeVisible()
})
