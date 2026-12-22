import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import i18n from '../i18n'
import {
  authFetch,
  forgotPassword,
  getStoredToken,
  login,
  onSessionExpired,
  register,
  resendVerification,
  resetPassword,
  restoreSession,
  setStoredToken,
  verifyEmail,
} from './client'

function response(status: number, body?: unknown) {
  return new Response(body === undefined ? null : JSON.stringify(body), { status })
}

let fetchMock: ReturnType<typeof vi.fn>

beforeEach(() => {
  const store = new Map<string, string>()
  vi.stubGlobal('localStorage', {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => void store.set(key, value),
    removeItem: (key: string) => void store.delete(key),
  })
  fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('401 handling in authFetch', () => {
  let expired: ReturnType<typeof vi.fn<() => void>>
  let unsubscribe: () => void

  beforeEach(() => {
    expired = vi.fn<() => void>()
    unsubscribe = onSessionExpired(expired)
    setStoredToken('old')
  })

  afterEach(() => unsubscribe())

  it('clears the token and notifies on 401', async () => {
    fetchMock.mockResolvedValue(response(401))
    await expect(authFetch('/api/x')).rejects.toMatchObject({ status: 401 })
    expect(getStoredToken()).toBeNull()
    expect(expired).toHaveBeenCalledTimes(1)
  })

  it('notifies when another tab has already removed the token', async () => {
    localStorage.removeItem('gymtrack_token')
    fetchMock.mockResolvedValue(response(401))
    await expect(authFetch('/api/x')).rejects.toThrow()
    expect(expired).toHaveBeenCalledTimes(1)
  })

  it('does not clear a newer token on a late 401', async () => {
    let resolve!: (res: Response) => void
    fetchMock.mockReturnValue(new Promise<Response>((r) => (resolve = r)))
    const request = authFetch('/api/x')
    setStoredToken('new')
    resolve(response(401))
    await expect(request).rejects.toThrow()
    expect(getStoredToken()).toBe('new')
    expect(expired).not.toHaveBeenCalled()
  })

  it.each([403, 404, 500])('keeps the session on %i', async (status) => {
    fetchMock.mockResolvedValue(response(status))
    await expect(authFetch('/api/x')).rejects.toThrow()
    expect(getStoredToken()).toBe('old')
    expect(expired).not.toHaveBeenCalled()
  })

  it.each([
    ['login', () => login('a@b.c', 'x')],
    ['register', () => register('a@b.c', 'x')],
    ['verify-email', () => verifyEmail('t', 'x')],
    ['resend-verification', () => resendVerification('a@b.c')],
    ['forgot-password', () => forgotPassword('a@b.c')],
    ['reset-password', () => resetPassword('t', 'x')],
  ])('keeps the session on a 401 from %s', async (_name, call) => {
    fetchMock.mockResolvedValue(response(401, { error: 'nope', code: 'INVALID_CREDENTIALS' }))
    await expect(call()).rejects.toMatchObject({ code: 'INVALID_CREDENTIALS' })
    expect(getStoredToken()).toBe('old')
    expect(expired).not.toHaveBeenCalled()
  })
})

describe('restoreSession', () => {
  beforeEach(() => setStoredToken('old'))

  it('returns the user for a valid token', async () => {
    fetchMock.mockResolvedValue(response(200, { id: '1', email: 'a@b.c' }))
    await expect(restoreSession()).resolves.toEqual({ id: '1', email: 'a@b.c' })
  })

  it('drops the token on 401', async () => {
    fetchMock.mockResolvedValue(response(401))
    await expect(restoreSession()).resolves.toBeNull()
    expect(getStoredToken()).toBeNull()
  })

  it.each([500, 502, 503])('keeps the token on %i', async (status) => {
    fetchMock.mockResolvedValue(response(status))
    await expect(restoreSession()).resolves.toBeNull()
    expect(getStoredToken()).toBe('old')
  })

  it('keeps the token on a network error', async () => {
    fetchMock.mockRejectedValue(new TypeError('network down'))
    await expect(restoreSession()).resolves.toBeNull()
    expect(getStoredToken()).toBe('old')
  })

  it.each([
    ['401', () => response(401)],
    ['success', () => response(200, { id: '1', email: 'a@b.c' })],
  ])('ignores a late %s for a token that has been replaced', async (_name, answer) => {
    let resolve!: (res: Response) => void
    fetchMock.mockReturnValue(new Promise<Response>((r) => (resolve = r)))
    const restoring = restoreSession()
    setStoredToken('new')
    resolve(answer())
    await expect(restoring).resolves.toBeNull()
    expect(getStoredToken()).toBe('new')
  })
})

describe('auth endpoints', () => {
  const sentBody = () => JSON.parse((fetchMock.mock.calls[0][1] as RequestInit).body as string)

  it('returns a session from register when the gate is off', async () => {
    fetchMock.mockResolvedValue(response(201, { token: 'jwt', id: '1', email: 'a@b.c' }))
    await expect(register('a@b.c', 'password')).resolves.toEqual({ token: 'jwt', id: '1', email: 'a@b.c' })
    expect(getStoredToken()).toBeNull()
  })

  it('returns a token-less response from register when the gate is on', async () => {
    fetchMock.mockResolvedValue(response(201, { email: 'a@b.c', verificationRequired: true }))
    const result = await register('a@b.c', 'password')
    expect(result).toEqual({ email: 'a@b.c', verificationRequired: true })
    expect('token' in result).toBe(false)
  })

  describe.each(['pl', 'en'])('with the UI in %s', (lang) => {
    beforeEach(() => i18n.changeLanguage(lang))

    it.each([
      ['register', () => register('a@b.c', 'password'), () => response(201, { email: 'a@b.c', verificationRequired: true })],
      ['forgot-password', () => forgotPassword('a@b.c'), () => response(202)],
      ['resend-verification', () => resendVerification('a@b.c'), () => response(202)],
    ])('sends lang with %s', async (_name, call, answer) => {
      fetchMock.mockResolvedValue(answer())
      await call()
      expect(sentBody()).toMatchObject({ lang })
    })
  })

  it('resolves reset-password on an empty 204', async () => {
    fetchMock.mockResolvedValue(response(204))
    await expect(resetPassword('t', 'password')).resolves.toBeUndefined()
  })
})
