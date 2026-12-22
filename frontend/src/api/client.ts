import i18n from '../i18n'

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080'

const TOKEN_STORAGE_KEY = 'gymtrack_token'

export interface AuthResponse {
  token: string
  id: string
  email: string
}

/** Registration on a backend that requires email verification: no session until the address is confirmed. */
export interface VerificationPendingResponse {
  email: string
  verificationRequired: true
}

export type RegisterResponse = AuthResponse | VerificationPendingResponse

export interface CurrentUser {
  id: string
  email: string
}

/**
 * Error from a non-OK API response. `message` is the server's English text; `code` (plus `field`
 * and `rule` for validation failures) is the stable key the UI translates by.
 */
export class ApiError extends Error {
  status: number
  code?: string
  field?: string
  rule?: string
  /** Constraint bounds for Size/Min/Max/DecimalMin/DecimalMax validation failures. */
  min?: number | string
  max?: number | string

  constructor(
    message: string,
    status: number,
    details: {
      code?: string
      field?: string
      rule?: string
      min?: number | string
      max?: number | string
    } = {},
  ) {
    super(message)
    this.status = status
    this.code = details.code
    this.field = details.field
    this.rule = details.rule
    this.min = details.min
    this.max = details.max
  }
}

function bound(value: unknown): number | string | undefined {
  return typeof value === 'number' || typeof value === 'string' ? value : undefined
}

async function parseError(res: Response): Promise<ApiError> {
  try {
    const body = await res.json()
    if (body && typeof body.error === 'string') {
      return new ApiError(body.error, res.status, {
        code: typeof body.code === 'string' ? body.code : undefined,
        field: typeof body.field === 'string' ? body.field : undefined,
        rule: typeof body.rule === 'string' ? body.rule : undefined,
        min: bound(body.min),
        max: bound(body.max),
      })
    }
  } catch {
    // response body wasn't JSON — fall through to the generic message
  }
  return new ApiError(`Request failed with status ${res.status}`, res.status, { code: 'REQUEST_FAILED' })
}

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY)
}

export function setStoredToken(token: string): void {
  localStorage.setItem(TOKEN_STORAGE_KEY, token)
}

/** Also drops the exercise cache, which holds per-user data, so no path that signs a user out can leave it behind. */
export function clearStoredToken(): void {
  localStorage.removeItem(TOKEN_STORAGE_KEY)
  invalidateExercises()
}

/**
 * POST to a public auth endpoint. Deliberately not `authFetch`: a 401 from these (a wrong password) says nothing
 * about the stored session and must not clear it.
 */
async function publicPost(path: string, body: unknown): Promise<Response> {
  const res = await fetch(`${API_BASE_URL}${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
  if (!res.ok) {
    throw await parseError(res)
  }
  return res
}

/** Language of the mail the backend may send in response to a request. */
function mailLang(): string {
  return i18n.resolvedLanguage ?? i18n.language
}

export async function register(email: string, password: string): Promise<RegisterResponse> {
  const res = await publicPost('/api/auth/register', { email, password, lang: mailLang() })
  return res.json()
}

export async function login(email: string, password: string): Promise<AuthResponse> {
  const res = await publicPost('/api/auth/login', { email, password })
  return res.json()
}

export async function verifyEmail(token: string, password: string): Promise<AuthResponse> {
  const res = await publicPost('/api/auth/verify-email', { token, password })
  return res.json()
}

/** Resolves on 202 with an empty body, whether or not a mail was sent. */
export async function resendVerification(email: string): Promise<void> {
  await publicPost('/api/auth/resend-verification', { email, lang: mailLang() })
}

/** Resolves on 202 with an empty body, whether or not the account exists. */
export async function forgotPassword(email: string): Promise<void> {
  await publicPost('/api/auth/forgot-password', { email, lang: mailLang() })
}

/** Resolves on 204 No Content. */
export async function resetPassword(token: string, password: string): Promise<void> {
  await publicPost('/api/auth/reset-password', { token, password })
}

export async function getMe(token: string): Promise<CurrentUser> {
  const res = await fetch(`${API_BASE_URL}/api/users/me`, {
    headers: { Authorization: `Bearer ${token}` },
  })
  if (!res.ok) {
    throw await parseError(res)
  }
  return res.json()
}

/**
 * Reads the user behind the stored token; null when there is no usable session. The token is dropped only when the
 * server rejects it (401), so a network failure or a 5xx does not sign the user out. A response that arrives after
 * the stored token has changed is ignored.
 */
export async function restoreSession(): Promise<CurrentUser | null> {
  const token = getStoredToken()
  if (!token) {
    return null
  }
  try {
    const me = await getMe(token)
    return getStoredToken() === token ? me : null
  } catch (err) {
    if (err instanceof ApiError && err.status === 401 && getStoredToken() === token) {
      clearStoredToken()
    }
    return null
  }
}

const sessionExpiredListeners = new Set<() => void>()

/** Subscribes to the session being rejected by the server during an `authFetch`. Returns the unsubscribe function. */
export function onSessionExpired(listener: () => void): () => void {
  sessionExpiredListeners.add(listener)
  return () => {
    sessionExpiredListeners.delete(listener)
  }
}

/**
 * Generic fetch wrapper for authenticated requests. Reads the stored token
 * from localStorage and attaches it as a Bearer Authorization header.
 * Future slices should use this for any call to a protected endpoint. A 401 ends the session, unless the stored
 * token has changed since the request was made (a late answer to an old token must not sign out a newer one).
 */
export async function authFetch(path: string, options: RequestInit = {}): Promise<Response> {
  const token = getStoredToken()
  const headers = new Headers(options.headers)
  if (token) {
    headers.set('Authorization', `Bearer ${token}`)
  }
  const res = await fetch(`${API_BASE_URL}${path}`, { ...options, headers })
  if (res.status === 401 && getStoredToken() === token) {
    clearStoredToken()
    sessionExpiredListeners.forEach((listener) => listener())
  }
  if (!res.ok) {
    throw await parseError(res)
  }
  return res
}

export type WeightMode = 'REQUIRED' | 'OPTIONAL' | 'NONE'

/** What a set counts: repetitions or a duration in seconds. */
export type Measure = 'REPS' | 'DURATION'

export interface Exercise {
  id: string
  slug: string
  name: string
  primaryMuscleGroup: string
  secondaryMuscleGroups: string[]
  custom: boolean
  favorite: boolean
  weightMode: WeightMode
  measure: Measure
  lastLoggedAt: string | null
}

export interface WorkoutSet {
  id: string
  exerciseId: string
  /** Exactly one of reps / durationSeconds is set, by the exercise's measure. */
  reps: number | null
  durationSeconds: number | null
  weightKg: number
  loggedAt: string
  personalRecord: boolean
  toFailure: boolean
}

export interface WorkoutSession {
  id: string
  startedAt: string
  endedAt: string | null
  planId: string | null
  sets: WorkoutSet[]
}

export interface LogSetInput {
  exerciseId: string
  /** Send reps for REPS exercises, durationSeconds for DURATION exercises. */
  reps?: number
  durationSeconds?: number
  /** Omit for exercises without added weight. */
  weightKg?: number
  toFailure?: boolean
}

export interface ProgressionPoint {
  sessionId: string
  date: string
  topWeightKg: number
  metric: 'WEIGHT' | 'REPS' | 'DURATION'
  value: number
}

const EXERCISES_TTL_MS = 5 * 60 * 1000

let exercisesCache: { promise: Promise<Exercise[]>; expiresAt: number } | null = null

/**
 * The visible exercise list, shared in memory so pages stop refetching it. Callers get a copy and
 * cannot mutate the cache. A rejected fetch is not cached; entries expire after 5 minutes.
 */
export async function getExercises(): Promise<Exercise[]> {
  if (!exercisesCache || exercisesCache.expiresAt <= Date.now()) {
    const promise = authFetch('/api/exercises').then((res) => res.json() as Promise<Exercise[]>)
    const entry = { promise, expiresAt: Date.now() + EXERCISES_TTL_MS }
    exercisesCache = entry
    promise.catch(() => {
      if (exercisesCache === entry) exercisesCache = null
    })
  }
  const list = await exercisesCache.promise
  return list.map((e) => ({ ...e, secondaryMuscleGroups: [...e.secondaryMuscleGroups] }))
}

/** Drops the cached exercise list; call after anything that changes it or the per-user fields on it. */
export function invalidateExercises(): void {
  exercisesCache = null
}

export interface CreateExerciseInput {
  name: string
  primaryMuscleGroup: string
  secondaryMuscleGroups: string[]
  weightMode?: WeightMode
  measure?: Measure
}

// The mutations below drop the exercise cache in `finally`: a request that fails on the client may still have
// been committed by the server, so the cached list cannot be trusted after any attempt.
export async function createExercise(input: CreateExerciseInput): Promise<Exercise> {
  let res: Response
  try {
    res = await authFetch('/api/exercises', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
  } finally {
    invalidateExercises()
  }
  return res.json()
}

export async function updateExercise(id: string, input: CreateExerciseInput): Promise<Exercise> {
  let res: Response
  try {
    res = await authFetch(`/api/exercises/${id}`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
  } finally {
    invalidateExercises()
  }
  return res.json()
}

/** Resolves on 204 No Content; there is no body to parse. */
export async function deleteExercise(id: string): Promise<void> {
  try {
    await authFetch(`/api/exercises/${id}`, { method: 'DELETE' })
  } finally {
    invalidateExercises()
  }
}

/** Idempotent: PUT marks the exercise as a favourite, DELETE clears it. Resolves on 204 No Content. */
export async function setExerciseFavorite(id: string, favorite: boolean): Promise<void> {
  try {
    await authFetch(`/api/exercises/${id}/favorite`, { method: favorite ? 'PUT' : 'DELETE' })
  } finally {
    invalidateExercises()
  }
}

export async function startSession(planId?: string): Promise<WorkoutSession> {
  const res = await authFetch('/api/workout-sessions', {
    method: 'POST',
    ...(planId
      ? { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ planId }) }
      : {}),
  })
  return res.json()
}

/** Returns null when the user has no active session (204 No Content). */
export async function getCurrentSession(): Promise<WorkoutSession | null> {
  const res = await authFetch('/api/workout-sessions/current')
  if (res.status === 204) {
    return null
  }
  return res.json()
}

export async function endSession(id: string): Promise<WorkoutSession> {
  const res = await authFetch(`/api/workout-sessions/${id}/end`, { method: 'POST' })
  return res.json()
}

export async function logSet(sessionId: string, input: LogSetInput): Promise<WorkoutSet> {
  let res: Response
  try {
    res = await authFetch(`/api/workout-sessions/${sessionId}/sets`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(input),
    })
  } finally {
    invalidateExercises()
  }
  return res.json()
}

export async function deleteSet(sessionId: string, setId: string): Promise<void> {
  try {
    await authFetch(`/api/workout-sessions/${sessionId}/sets/${setId}`, { method: 'DELETE' })
  } finally {
    invalidateExercises()
  }
}

export async function getProgression(exerciseId: string): Promise<ProgressionPoint[]> {
  const res = await authFetch(`/api/exercises/${exerciseId}/progression`)
  return res.json()
}

export async function getSubstitutes(exerciseId: string): Promise<Exercise[]> {
  const res = await authFetch(`/api/exercises/${exerciseId}/substitutes`)
  return res.json()
}

export interface ProgressionRecommendation {
  exerciseId: string
  currentWeightKg: number
  recommendedWeightKg: number
  workouts: number
  targetSets: number
  targetReps: number
}

/** Returns null when there is no recommendation for the exercise (204 No Content). */
export async function getProgressionRecommendation(
  exerciseId: string,
): Promise<ProgressionRecommendation | null> {
  const res = await authFetch(`/api/exercises/${exerciseId}/progression-recommendation`)
  if (res.status === 204) {
    return null
  }
  return res.json()
}

export interface PreviousSession {
  sessionId: string
  endedAt: string
  sets: { reps: number | null; durationSeconds: number | null; weightKg: number; toFailure: boolean }[]
}

export interface PreviousWorkout extends PreviousSession {
  exerciseId: string
  /** Up to two sessions before the latest one, newest first. */
  earlier: PreviousSession[]
}

/** Returns null when the exercise has no earlier workout in this plan (204 No Content). */
export async function getPreviousWorkout(
  exerciseId: string,
  planId: string,
): Promise<PreviousWorkout | null> {
  const res = await authFetch(
    `/api/exercises/${exerciseId}/previous-workout?planId=${encodeURIComponent(planId)}`,
  )
  if (res.status === 204) {
    return null
  }
  return res.json()
}

export interface PeriodTotals {
  workoutCount: number
  totalDurationSeconds: number
  totalVolumeKg: number
}

export interface DashboardStats {
  /** null for the unbounded "all" window. */
  days: number | null
  workoutCount: number
  totalDurationSeconds: number
  totalVolumeKg: number
  /** Totals for the equally long preceding window; null for "all". */
  previous: PeriodTotals | null
}

export type StatsWindow = 7 | 30 | 90 | 'all'

export async function getDashboardStats(days: StatsWindow): Promise<DashboardStats> {
  const res = await authFetch(`/api/dashboard/stats?days=${days}`)
  return res.json()
}

export interface MuscleGroupStats {
  /** null for the unbounded "all" window. */
  days: number | null
  totalSets: number
  /** Every muscle group, zeros included. */
  groups: { muscleGroup: string; sets: number; secondarySets: number; failureSets: number }[]
  parents: { parent: string; sets: number; secondarySets: number; failureSets: number }[]
}

export async function getMuscleGroupStats(days: StatsWindow): Promise<MuscleGroupStats> {
  const res = await authFetch(`/api/dashboard/muscle-groups?days=${days}`)
  return res.json()
}

export interface WeeklyVolume {
  weekStart: string
  workoutCount: number
  volumeKg: number
}

export interface Streak {
  goal: number | null
  weeks: number
  currentWeekWorkouts: number
}

export interface RecentPersonalRecord {
  sessionId: string
  exerciseId: string
  exerciseName: string
  reps: number | null
  durationSeconds: number | null
  weightKg: number
  achievedAt: string
}

export interface DashboardInsights {
  /** 12 items, oldest first. */
  weeklyVolume: WeeklyVolume[]
  streak: Streak
  /** At most 5, newest first. */
  recentPersonalRecords: RecentPersonalRecord[]
}

export async function getDashboardInsights(): Promise<DashboardInsights> {
  const res = await authFetch('/api/dashboard/insights')
  return res.json()
}

/** `weeklyGoal` is 1-14, or null to clear the goal. */
export async function setWeeklyGoal(weeklyGoal: number | null): Promise<{ weeklyGoal: number | null }> {
  const res = await authFetch('/api/dashboard/weekly-goal', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ weeklyGoal }),
  })
  return res.json()
}

export interface PlanSummary {
  id: string
  name: string
  exerciseCount: number
  updatedAt: string
}

export interface PlanEntry {
  exerciseId: string
  exerciseName: string
  exerciseSlug: string
  position: number
  sets: number
  /** Exactly one of reps / targetDurationSeconds is set, by the exercise's measure. */
  reps: number | null
  targetDurationSeconds: number | null
}

export interface Plan {
  id: string
  name: string
  createdAt: string
  updatedAt: string
  exercises: PlanEntry[]
}

/** sets/reps are sent as typed; null (empty field) is left for the server to reject. */
export interface PlanEntryInput {
  exerciseId: string
  sets: number | null
  reps?: number | null
  targetDurationSeconds?: number | null
}

export interface PlanInput {
  name: string
  entries: PlanEntryInput[]
}

export async function listPlans(): Promise<PlanSummary[]> {
  const res = await authFetch('/api/training-plans')
  return res.json()
}

export async function getPlan(id: string): Promise<Plan> {
  const res = await authFetch(`/api/training-plans/${id}`)
  return res.json()
}

export async function createPlan(input: PlanInput): Promise<Plan> {
  const res = await authFetch('/api/training-plans', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  return res.json()
}

export async function updatePlan(id: string, input: PlanInput): Promise<Plan> {
  const res = await authFetch(`/api/training-plans/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  return res.json()
}

/** Deletes a workout together with its sets. Resolves on 204 No Content. */
export async function deleteWorkout(id: string): Promise<void> {
  try {
    await authFetch(`/api/workout-sessions/${id}`, { method: 'DELETE' })
  } finally {
    invalidateExercises()
  }
}

/** Resolves on 204 No Content; there is no body to parse. */
export async function deletePlan(id: string): Promise<void> {
  await authFetch(`/api/training-plans/${id}`, { method: 'DELETE' })
}

export interface HistoryItem {
  id: string
  startedAt: string
  endedAt: string
  planId: string | null
  planName: string | null
  durationSeconds: number
  setCount: number
  volumeKg: number
}

export interface HistoryPage {
  items: HistoryItem[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** `page` is 0-based, matching the backend. */
export async function getHistory(
  page: number,
  plan: { planId?: string; noPlan?: boolean },
): Promise<HistoryPage> {
  const params = new URLSearchParams({ page: String(page) })
  if (plan.planId) {
    params.set('planId', plan.planId)
  } else if (plan.noPlan) {
    params.set('noPlan', 'true')
  }
  const res = await authFetch(`/api/workout-sessions?${params.toString()}`)
  return res.json()
}

export interface HistoryDetail {
  id: string
  startedAt: string
  endedAt: string
  planId: string | null
  planName: string | null
  durationSeconds: number
  volumeKg: number
  exercises: { exerciseId: string; sets: { reps: number | null; durationSeconds: number | null; weightKg: number; personalRecord: boolean; toFailure: boolean }[] }[]
}

export async function getHistorySession(id: string): Promise<HistoryDetail> {
  const res = await authFetch(`/api/workout-sessions/${encodeURIComponent(id)}`)
  return res.json()
}

export interface BodyMeasurement {
  id: string
  /** Calendar date, YYYY-MM-DD. */
  measuredOn: string
  weightKg: number | null
  waistCm: number | null
  chestCm: number | null
  hipsCm: number | null
  armLeftCm: number | null
  armRightCm: number | null
  thighLeftCm: number | null
  thighRightCm: number | null
  calfLeftCm: number | null
  calfRightCm: number | null
  createdAt: string
  updatedAt: string
}

/** Full representation of an entry: a null value clears that measurement. */
export interface BodyMeasurementInput {
  measuredOn: string
  weightKg: number | null
  waistCm: number | null
  chestCm: number | null
  hipsCm: number | null
  armLeftCm: number | null
  armRightCm: number | null
  thighLeftCm: number | null
  thighRightCm: number | null
  calfLeftCm: number | null
  calfRightCm: number | null
}

export interface BodyMeasurementsResponse {
  targetWeightKg: number | null
  entries: BodyMeasurement[]
}

export async function listBodyMeasurements(): Promise<BodyMeasurementsResponse> {
  const res = await authFetch('/api/body-measurements')
  return res.json()
}

export async function createBodyMeasurement(input: BodyMeasurementInput): Promise<BodyMeasurement> {
  const res = await authFetch('/api/body-measurements', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  return res.json()
}

export async function updateBodyMeasurement(id: string, input: BodyMeasurementInput): Promise<BodyMeasurement> {
  const res = await authFetch(`/api/body-measurements/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
  })
  return res.json()
}

/** Resolves on 204 No Content. */
export async function deleteBodyMeasurement(id: string): Promise<void> {
  await authFetch(`/api/body-measurements/${id}`, { method: 'DELETE' })
}

/** Sets the target weight (20-500 kg) or clears it with null; resolves with the stored value. */
export async function setTargetWeight(targetWeightKg: number | null): Promise<number | null> {
  const res = await authFetch('/api/body-measurements/target-weight', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ targetWeightKg }),
  })
  const body: { targetWeightKg: number | null } = await res.json()
  return body.targetWeightKg
}
