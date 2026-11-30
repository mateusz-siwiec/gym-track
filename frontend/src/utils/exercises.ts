import i18n from '../i18n'
import { MUSCLE_PARENTS } from './muscleGroups'

// Keys are built at runtime from the exercise slug, so they cannot satisfy the generated key types.
const translate = i18n.t.bind(i18n) as unknown as (key: string) => string

export interface NamedExercise {
  slug: string
  name: string
}

/**
 * Display name of an exercise in the active language. Seeded exercises have an `exercises.<slug>`
 * translation; custom ones (slug `custom-<uuid>`) never match a key and keep the name as typed.
 * Reads the i18n instance at call time, so callers must re-render on language change.
 */
export function exerciseName({ slug, name }: NamedExercise): string {
  const key = `exercises.${slug}`
  return i18n.exists(key) ? translate(key) : name
}

const translateObject = i18n.t.bind(i18n) as unknown as (key: string, options: { returnObjects: true }) => unknown

/**
 * Technique cues of a seeded exercise in the active language, or null when the slug has no
 * `exerciseTechnique.<slug>` entry (custom exercises, slug `custom-<uuid>`).
 * Reads the i18n instance at call time, so callers must re-render on language change.
 */
export function exerciseTechnique({ slug }: { slug: string }): string[] | null {
  const key = `exerciseTechnique.${slug}`
  if (!i18n.exists(key)) return null
  const cues = translateObject(key, { returnObjects: true })
  return Array.isArray(cues) && cues.every((cue) => typeof cue === 'string') ? cues : null
}

/** Lowercases, strips diacritics (NFD marks plus the non-decomposing ł). */
function normalizeSearch(text: string): string {
  return text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/ł/g, 'l')
}

/**
 * True when the exercise's displayed name (active language) contains the query, ignoring case and
 * diacritics. An empty or whitespace-only query matches everything.
 */
export function matchesExerciseSearch(exercise: NamedExercise, query: string): boolean {
  const needle = normalizeSearch(query.trim())
  if (needle === '') return true
  return normalizeSearch(exerciseName(exercise)).includes(needle)
}

/** Returns a copy sorted alphabetically by display name under the active language's rules. */
export function sortExercisesByName<T extends NamedExercise>(list: readonly T[]): T[] {
  return [...list].sort((a, b) => exerciseName(a).localeCompare(exerciseName(b), i18n.language))
}

/** Prefix of an area value in the muscle filter, so it cannot collide with a muscle group key. */
export const MUSCLE_AREA_PREFIX = 'AREA:'

export function muscleAreaValue(parentKey: string): string {
  return `${MUSCLE_AREA_PREFIX}${parentKey}`
}

/**
 * True when the exercise falls under a muscle filter value: empty (everything), a muscle group key,
 * or an area value (any muscle of that body area). Matches the primary muscle only.
 */
export function matchesMuscleFilter(exercise: { primaryMuscleGroup: string }, filter: string): boolean {
  if (filter === '') return true
  let accepted: readonly string[] = [filter]
  if (filter.startsWith(MUSCLE_AREA_PREFIX)) {
    const area = MUSCLE_PARENTS.find((parent) => parent.key === filter.slice(MUSCLE_AREA_PREFIX.length))
    accepted = area ? area.groups : []
  }
  return accepted.includes(exercise.primaryMuscleGroup)
}

export const RECENT_EXERCISE_LIMIT = 5

export interface PickerExercise extends NamedExercise {
  id: string
  favorite: boolean
  lastLoggedAt: string | null
}

export interface PickerGroups<T> {
  /** True when nothing is a favourite and nothing was ever logged: the picker shows a plain list. */
  flat: boolean
  favorites: T[]
  recent: T[]
  others: T[]
}

/**
 * Splits the picker's listed exercises into Favourites, Recent and Other. `all` decides whether any
 * grouping applies; `listed` is what the picker shows; `matchedIds` are the ids passing the filters.
 * Recent holds up to RECENT_EXERCISE_LIMIT matching non-favourites with a `lastLoggedAt`, newest
 * first (ties by name). Every exercise lands in exactly one group.
 */
export function groupPickerExercises<T extends PickerExercise>(
  all: readonly T[],
  listed: readonly T[],
  matchedIds: ReadonlySet<string>,
): PickerGroups<T> {
  const sorted = sortExercisesByName(listed)
  const flat = !all.some((exercise) => exercise.favorite || exercise.lastLoggedAt !== null)
  const favorites = sorted.filter((exercise) => exercise.favorite)
  // sorted is already by name and Array.sort is stable, so equal timestamps keep name order.
  const recent = sorted
    .filter((exercise) => !exercise.favorite && exercise.lastLoggedAt !== null && matchedIds.has(exercise.id))
    .sort((a, b) => Date.parse(b.lastLoggedAt!) - Date.parse(a.lastLoggedAt!))
    .slice(0, RECENT_EXERCISE_LIMIT)
  const recentIds = new Set(recent.map((exercise) => exercise.id))
  const others = sorted.filter((exercise) => !exercise.favorite && !recentIds.has(exercise.id))
  return { flat, favorites, recent, others }
}
