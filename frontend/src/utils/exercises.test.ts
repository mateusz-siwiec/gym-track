import { afterEach, describe, expect, it } from 'vitest'
import i18n from '../i18n'
import {
  exerciseTechnique,
  groupPickerExercises,
  matchesExerciseSearch,
  matchesMuscleFilter,
  muscleAreaValue,
} from './exercises'

describe('matchesExerciseSearch', () => {
  afterEach(async () => {
    await i18n.changeLanguage('en')
  })

  const bench = { slug: 'barbell-bench-press', name: 'Barbell Bench Press' }

  it('ignores case', async () => {
    await i18n.changeLanguage('en')
    expect(matchesExerciseSearch(bench, 'BENCH')).toBe(true)
    expect(matchesExerciseSearch(bench, 'squat')).toBe(false)
  })

  it('matches a substring in the middle of the name', async () => {
    await i18n.changeLanguage('en')
    expect(matchesExerciseSearch(bench, 'bell ben')).toBe(true)
  })

  it('matches everything for an empty or whitespace-only query', () => {
    expect(matchesExerciseSearch(bench, '')).toBe(true)
    expect(matchesExerciseSearch(bench, '   ')).toBe(true)
  })

  it('trims the query', async () => {
    await i18n.changeLanguage('en')
    expect(matchesExerciseSearch(bench, '  bench ')).toBe(true)
  })

  it('ignores Polish diacritics in both name and query', () => {
    const custom = { slug: 'custom-1', name: 'Zażółć gęślą jaźń ćwiczenie' }
    expect(matchesExerciseSearch(custom, 'zazolc gesla jazn cwiczenie')).toBe(true)
    expect(matchesExerciseSearch({ slug: 'custom-2', name: 'Zazolc' }, 'ZAŻÓŁĆ')).toBe(true)
    for (const letter of ['ą', 'ę', 'ó', 'ś', 'ć', 'ż', 'ź', 'ń']) {
      expect(matchesExerciseSearch({ slug: 'custom-3', name: `x${letter}y` }, `x${letter}`)).toBe(true)
    }
  })

  it('maps ł to l', () => {
    expect(matchesExerciseSearch({ slug: 'custom-4', name: 'Łydki' }, 'lyd')).toBe(true)
    expect(matchesExerciseSearch({ slug: 'custom-5', name: 'Lydki' }, 'łyd')).toBe(true)
  })

  it('matches the displayed name in the active language', async () => {
    await i18n.changeLanguage('pl')
    expect(matchesExerciseSearch(bench, 'wyciskanie')).toBe(true)
    expect(matchesExerciseSearch(bench, 'bench')).toBe(false)
    await i18n.changeLanguage('en')
    expect(matchesExerciseSearch(bench, 'bench')).toBe(true)
    expect(matchesExerciseSearch(bench, 'wyciskanie')).toBe(false)
  })

  it('matches a custom exercise by the name as typed', () => {
    expect(matchesExerciseSearch({ slug: 'custom-abc', name: 'My Cable Curl' }, 'cable')).toBe(true)
  })
})

describe('exerciseTechnique', () => {
  afterEach(async () => {
    await i18n.changeLanguage('en')
  })

  it('returns the cue list of a seeded exercise in the active language', async () => {
    await i18n.changeLanguage('en')
    const en = exerciseTechnique({ slug: 'barbell-bench-press' })
    expect(en).toBeInstanceOf(Array)
    expect(en!.length).toBeGreaterThanOrEqual(3)

    await i18n.changeLanguage('pl')
    const pl = exerciseTechnique({ slug: 'barbell-bench-press' })
    expect(pl).toBeInstanceOf(Array)
    expect(pl).not.toEqual(en)
  })

  it('returns null for a custom exercise', () => {
    expect(exerciseTechnique({ slug: 'custom-123' })).toBeNull()
  })
})

describe('matchesMuscleFilter', () => {
  const bench = { primaryMuscleGroup: 'MID_CHEST', secondaryMuscleGroups: ['TRICEPS', 'FRONT_DELTS'] }

  it('matches everything for an empty filter', () => {
    expect(matchesMuscleFilter(bench, '')).toBe(true)
  })

  it('matches a specific muscle by primary group only', () => {
    expect(matchesMuscleFilter(bench, 'MID_CHEST')).toBe(true)
    expect(matchesMuscleFilter(bench, 'UPPER_CHEST')).toBe(false)
    expect(matchesMuscleFilter(bench, 'TRICEPS')).toBe(false)
  })

  it('matches an area when the primary muscle belongs to it', () => {
    expect(matchesMuscleFilter(bench, muscleAreaValue('CHEST'))).toBe(true)
    expect(matchesMuscleFilter(bench, muscleAreaValue('ARMS'))).toBe(false)
    expect(matchesMuscleFilter(bench, muscleAreaValue('UNKNOWN'))).toBe(false)
  })

  it('never matches on secondary muscles', () => {
    expect(matchesMuscleFilter(bench, 'TRICEPS')).toBe(false)
    expect(matchesMuscleFilter(bench, muscleAreaValue('ARMS'))).toBe(false)
  })
})

describe('groupPickerExercises', () => {
  const make = (id: string, over: Partial<{ favorite: boolean; lastLoggedAt: string | null }> = {}) => ({
    id,
    slug: `custom-${id}`,
    name: id,
    favorite: false,
    lastLoggedAt: null as string | null,
    ...over,
  })
  const ids = (list: { id: string }[]) => list.map((e) => e.id)
  const matched = (list: { id: string }[]) => new Set(ids(list))

  it('is flat when nothing is a favourite and nothing was logged', () => {
    const all = [make('a'), make('b')]
    const groups = groupPickerExercises(all, all, matched(all))
    expect(groups.flat).toBe(true)
    expect(ids(groups.others)).toEqual(['a', 'b'])
  })

  it('lists favourites first and keeps a favourite out of Recent', () => {
    const all = [
      make('fav', { favorite: true, lastLoggedAt: '2026-01-05T10:00:00Z' }),
      make('rec', { lastLoggedAt: '2026-01-04T10:00:00Z' }),
      make('plain'),
    ]
    const groups = groupPickerExercises(all, all, matched(all))
    expect(groups.flat).toBe(false)
    expect(ids(groups.favorites)).toEqual(['fav'])
    expect(ids(groups.recent)).toEqual(['rec'])
    expect(ids(groups.others)).toEqual(['plain'])
  })

  it('keeps at most 5 recent, newest first with ties broken by name, each exercise once', () => {
    const times = ['2026-01-01', '2026-01-02', '2026-01-03', '2026-01-03', '2026-01-04', '2026-01-05', '2026-01-06']
    const all = times.map((day, i) => make(`e${i}`, { lastLoggedAt: `${day}T10:00:00Z` }))
    const groups = groupPickerExercises(all, all, matched(all))
    expect(ids(groups.recent)).toEqual(['e6', 'e5', 'e4', 'e2', 'e3'])
    expect(ids(groups.others)).toEqual(['e0', 'e1'])
    const listed = [...groups.favorites, ...groups.recent, ...groups.others]
    expect(new Set(ids(listed)).size).toBe(all.length)
  })

  it('draws Recent only from matching exercises but keeps the selected one listed', () => {
    const logged = make('logged', { lastLoggedAt: '2026-01-05T10:00:00Z' })
    const selected = make('selected', { lastLoggedAt: '2026-01-06T10:00:00Z' })
    const all = [logged, selected, make('plain')]
    const groups = groupPickerExercises(all, [logged, selected], new Set(['logged']))
    expect(ids(groups.recent)).toEqual(['logged'])
    expect(ids(groups.others)).toEqual(['selected'])
  })
})
