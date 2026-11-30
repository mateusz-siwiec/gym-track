import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { clearStoredToken, getExercises, invalidateExercises, setExerciseFavorite } from './client'

function exercise(id: string) {
  return {
    id,
    slug: id,
    name: id,
    primaryMuscleGroup: 'BICEPS',
    secondaryMuscleGroups: ['ABS'],
    custom: false,
    favorite: false,
    weightMode: 'REQUIRED',
    measure: 'REPS',
    lastLoggedAt: null,
  }
}

function okResponse(body: unknown) {
  return { ok: true, status: 200, json: () => Promise.resolve(body) } as Response
}

describe('exercise cache', () => {
  let fetchMock: ReturnType<typeof vi.fn>

  beforeEach(() => {
    invalidateExercises()
    fetchMock = vi.fn().mockImplementation(() => Promise.resolve(okResponse([exercise('a')])))
    vi.stubGlobal('fetch', fetchMock)
    vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} })
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
    invalidateExercises()
  })

  it('fetches once for repeated and concurrent calls', async () => {
    await Promise.all([getExercises(), getExercises()])
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('refetches after invalidation', async () => {
    await getExercises()
    invalidateExercises()
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('refetches after a mutation that invalidates the cache', async () => {
    await getExercises()
    fetchMock.mockImplementationOnce(() => Promise.resolve({ ok: true, status: 204 } as Response))
    await setExerciseFavorite('a', true)
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('is cleared when the stored token is cleared (logout, failed session check)', async () => {
    await getExercises()
    clearStoredToken()
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('invalidates even when the mutation request fails', async () => {
    await getExercises()
    fetchMock.mockImplementationOnce(() => Promise.reject(new TypeError('network down')))
    await expect(setExerciseFavorite('a', true)).rejects.toThrow()
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('does not cache a failed fetch', async () => {
    fetchMock.mockImplementationOnce(() =>
      Promise.resolve({ ok: false, status: 500, json: () => Promise.resolve({}) } as Response),
    )
    await expect(getExercises()).rejects.toThrow()
    await expect(getExercises()).resolves.toHaveLength(1)
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('returns copies so callers cannot mutate the cache', async () => {
    const first = await getExercises()
    first[0].name = 'changed'
    first[0].secondaryMuscleGroups.push('CHEST')
    first.pop()
    const second = await getExercises()
    expect(second).toHaveLength(1)
    expect(second[0].name).toBe('a')
    expect(second[0].secondaryMuscleGroups).toEqual(['ABS'])
  })

  it('expires entries after 5 minutes', async () => {
    vi.useFakeTimers()
    await getExercises()
    vi.advanceTimersByTime(5 * 60 * 1000 - 1)
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(1)
    vi.advanceTimersByTime(2)
    await getExercises()
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })
})
