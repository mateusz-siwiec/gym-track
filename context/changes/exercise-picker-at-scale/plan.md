# Exercise Picker at Scale Implementation Plan

## Overview

The catalog grew from 50 to 460 exercises, but the picker, the list endpoint and the Exercises page were built for 50. This plan makes the picker usable at that size (a grouped muscle filter and a Recent group), makes loading the list cheap (gzip and a shared client cache), caps custom exercises at 100 per user, and makes the Exercises page less tedious to browse. It ships as three phases, one PR each.

## Current State Analysis

- `ExercisePicker` (`frontend/src/components/ExercisePicker.tsx`) is the single picker, used by `WorkoutPage.tsx:338` and `PlanEditorPage.tsx:212`. It has a text search and a Favourites / Other exercises grouping, no muscle filter and no Recent group. It renders a native `<select>` of every exercise and keeps the selected exercise listed even when it no longer matches the search.
- The Exercises page already filters by muscle with a flat 20-item select that matches primary **or** secondary groups (`ExercisesPage.tsx:153-157`) and pages at `PAGE_SIZE = 10` (`ExercisesPage.tsx:26`), i.e. 46 pages for 460 exercises.
- `GET /api/exercises` returns every visible exercise: 113 KB of JSON, **no compression configured** (gzip measures 18.6 KB). Seven pages each call `getExercises()` (`Dashboard`, `ExerciseForm`, `Exercises`, `HistoryDetail`, `PlanEditor`, `Plans`, `Workout`) with no shared copy.
- The N+1 on `secondaryMuscleGroups` is already fixed (`@BatchSize` on `Exercise.java`); the endpoint takes about 22 ms warm locally.
- There is no "last logged" information on exercises. `workout_sets` has `exercise_id`, `session_id`, `logged_at` and `workout_sessions` has `user_id` (`V4`), so it can be derived per user.
- Custom exercises are unlimited: `ExerciseService.create` (`ExerciseService.java:72`) only checks name uniqueness. Errors are code-driven: an `ErrorCode` value plus an `errors.<CODE>` string in both locale files, delivered through `ExerciseConflictException` and `ExerciseExceptionHandler` as a 409.
- Muscle data to reuse: `MUSCLE_PARENTS` (six body areas and their groups) and `muscleGroupLabel` in `frontend/src/utils/muscleGroups.ts`.

## Desired End State

On the workout page and the plan editor, the picker has a "Muscle group" dropdown (default "All muscles") listing the six body areas, each with an "all of this area" entry and its specific muscles. It filters by primary muscle, combines with the text search, and never drops the currently selected exercise. Favourites come first, then up to five Recent exercises, then the rest; each exercise appears once. Opening any page that needs exercises costs one compressed request per cache window instead of 113 KB each time. A user cannot create a 101st custom exercise and gets a clear message in English and Polish. The Exercises page shows 25 per page and uses the same grouped muscle dropdown (matching the primary muscle only).

Verified by: backend, unit and e2e suites green in CI; the manual checks listed per phase; and a re-measurement of the list payload recorded in `CLAUDE.md`.

### Key Discoveries:

- One shared picker means one change covers both the workout page and the plan editor (`WorkoutPage.tsx:338`, `PlanEditorPage.tsx:212`).
- `getExercises()` is the only fetch entry point, so a cache can live in `frontend/src/api/client.ts:191` without touching the seven callers, but the callers must treat the returned list as read-only.
- Per-user data in a module-level cache is a data-isolation hazard: it must be cleared on logout and login (`AuthContext.tsx:75`), and `e2e/data-isolation.spec.ts` must stay green.
- Exercise specs already reach rows through the search box and anchored name matches (see `CLAUDE.md`, exercise catalog notes); new specs must follow that.
- Linux visual baselines for `workout-ui` have been refreshed separately before (commits `994ca8c`, `f09a3d7`); the same procedure applies when the picker layout changes.

## What We're NOT Doing

- No server-side filtering, searching or paging of `/api/exercises`. 19 KB gzipped does not justify a contract change touching every page.
- No custom combobox or visible list replacing the native `<select>`.
- No infinite scroll on the Exercises page.
- No cap on favourites, plans or history, and no limit on the built-in catalog.
- No new database index or Flyway migration (the last-logged value is derived from existing tables; V22 stays free).
- No change to which muscles an exercise works, to technique cues, or to exercise names.

## Implementation Approach

Back end first, so the front end builds on a stable contract: compression, the `lastLoggedAt` field, the custom-exercise cap and the client cache (phase 1). Then the visible picker work, which depends on `lastLoggedAt` and on the cached list (phase 2). Last, the Exercises page, which reuses the muscle dropdown built in phase 2 (phase 3). Each phase is independently green in CI and mergeable.

## Critical Implementation Details

- **Cache and user switching**: the exercise cache holds per-user data, so it must be dropped on logout and on login as a different user, and a failed fetch must never be cached. Stale reads are bounded by invalidation on every mutation that changes an exercise's name, favourite flag or last-logged time, plus a short time limit (5 minutes) for changes made in another tab or device.
- **Single listing**: with Favourites, Recent and Other groups an exercise must appear in exactly one group (Favourites wins over Recent), and the selected exercise must stay in the list even when it does not match the filter. The existing favourites e2e specs assert both.
- **Visual baselines**: the active-workout screenshots include the picker, so the added filter changes them on every platform; refresh them with an explained delta, following the earlier `994ca8c` Linux refresh.

## Phase 1: Backend and data layer

### Overview

Make the list cheap to load and add the two server-side rules: the last-logged field and the custom-exercise cap.

### Changes Required:

#### 1. Response compression

**File**: `src/main/resources/application.properties`

**Intent**: Turn on HTTP response compression so the 113 KB exercise list travels as roughly 19 KB. JSON is already in Spring's default compressible types and the default 2 KB threshold is fine.

**Contract**: `server.compression.enabled=true`. A response to a request with `Accept-Encoding: gzip` carries `Content-Encoding: gzip`.

#### 2. Last-logged time on exercises

**Files**: `src/main/java/com/example/gymtrack/exercise/ExerciseResponse.java`, `ExerciseService.java` (`toResponses`), the workout set repository in `src/main/java/com/example/gymtrack/workout/`

**Intent**: Let the client know when the caller last logged each exercise, so the picker can offer a Recent group without a second request. Computed per user with one grouped query over their sets, not per exercise.

**Contract**: `ExerciseResponse` gains `Instant lastLoggedAt` (nullable, ISO-8601 in JSON). The repository exposes "max `logged_at` per `exercise_id` for sets of this user's sessions", including sets of a session still in progress, and `toResponses` joins it by exercise id. `create`/`update` responses and `substitutes` pass the same value or null; the field is additive, so existing consumers are unaffected.

#### 3. Cap on custom exercises

**Files**: `ExerciseService.java`, `ExerciseRepository.java`, `common/ErrorCode.java`, `frontend/src/i18n/locales/en.json`, `pl.json`

**Intent**: Stop one account from growing its own list and the table without bound, with a clear, translated error.

**Contract**: `MAX_CUSTOM_EXERCISES = 100` as a named constant in `ExerciseService`. `create` counts the caller's custom exercises (`owner_id = userId`) and, at 100 or more, throws `ExerciseConflictException(ErrorCode.EXERCISE_LIMIT_REACHED, ...)`, which the existing handler maps to 409. New `ErrorCode.EXERCISE_LIMIT_REACHED`; new `errors.EXERCISE_LIMIT_REACHED` in both locale files ("You can have at most 100 custom exercises. Delete one to add another." and the Polish equivalent). Deleting a custom exercise frees a slot. The check is a count-then-insert, so two simultaneous creates can overshoot by one or two; that is accepted for a soft cap.

#### 4. Shared exercise cache on the client

**Files**: `frontend/src/api/client.ts`, `frontend/src/auth/AuthContext.tsx`, `frontend/src/api/` (new unit test)

**Intent**: Keep one in-memory copy of the exercise list so pages stop refetching it, without changing the seven callers.

**Contract**: `getExercises()` returns the cached list (a copy, so callers cannot mutate the cache) or fetches and stores it; an exported `invalidateExercises()` drops it. A rejected fetch clears itself rather than being cached. Entries expire after 5 minutes. `invalidateExercises()` is called after `createExercise`, `updateExercise`, `deleteExercise`, `setExerciseFavorite`, `logSet`, `deleteSet` and `deleteWorkout`, and on logout and login. The `Exercise` type gains `lastLoggedAt: string | null`.

### Success Criteria:

#### Automated Verification:

- Backend tests pass, including the new cap, last-logged and compression tests: `./mvnw test`
- A request with `Accept-Encoding: gzip` to `/api/exercises` is answered with `Content-Encoding: gzip` (backend test)
- The 101st custom exercise is rejected with 409 and `EXERCISE_LIMIT_REACHED`; another user and a deleted slot are unaffected (backend test)
- `lastLoggedAt` is the newest set time per exercise for the caller only, and null when never logged (backend test)
- Cache unit tests pass: one fetch for repeated calls, refetch after invalidation, no caching of a failed fetch, cleared on logout: `cd frontend && npx vitest run`
- Type check, lint and token check pass: `npx tsc -b`, `npm run lint`, `npm run check:tokens`
- The e2e suite (including `data-isolation.spec.ts`) stays green: `npm run test:e2e`

#### Manual Verification:

- Creating the 101st custom exercise in the form shows the limit message, in English and in Polish, and deleting one lets the next create succeed
- In the browser network panel `/api/exercises` is gzip-compressed (about 19 KB) and moving between pages within a few minutes does not refetch it
- After starring an exercise or logging a set, the next page shows the new state (no stale data)

**Implementation Note**: After completing this phase and all automated verification passes, pause here for manual confirmation from the human that the manual testing was successful before proceeding to the next phase.

---

## Phase 2: Picker filter and Recent group

### Overview

Add the grouped muscle filter and the Recent group to the shared picker, so both the workout page and the plan editor get them.

### Changes Required:

#### 1. Grouped muscle dropdown component

**Files**: `frontend/src/components/MuscleFilter.tsx` (new), `frontend/src/utils/exercises.ts`, `frontend/src/utils/muscleGroups.ts`, `frontend/src/styles/page.css` (only if a new class is needed)

**Intent**: One reusable control for choosing a muscle, built from the existing `MUSCLE_PARENTS`, so the picker (this phase) and the Exercises page (phase 3) behave the same.

**Contract**: A labelled native `<select>` whose first option is "All muscles"; then one `<optgroup>` per body area containing an "all of this area" option followed by that area's specific muscles. Value is a string: empty for all, a muscle group key, or an area key prefixed so it cannot collide with a muscle key. A pure helper in `utils/exercises.ts` matches an exercise's primary muscle against a filter value (secondary muscles never match, in the picker and on the Exercises page). Styling uses the existing `.field` and `.workout-select` classes and design tokens only.

#### 2. Filter and Recent in the picker

**File**: `frontend/src/components/ExercisePicker.tsx` (and a pure grouping helper in `utils/exercises.ts`)

**Intent**: Narrow the list by primary muscle together with the existing text search, and surface the exercises the user actually does.

**Contract**: The picker holds the muscle filter in local state and applies it with the text search; the selected exercise stays listed regardless. Grouping order is Favourites, then Recent (up to 5 non-favourite exercises with a `lastLoggedAt`, newest first, ties broken by name, taken from the exercises that currently pass the filters), then Other exercises; each exercise is listed once and empty groups are omitted. The flat, ungrouped list is kept when no exercise is a favourite and none has been logged. The "no matches" hint also appears when only the muscle filter is active.

#### 3. Translations

**Files**: `frontend/src/i18n/locales/en.json`, `pl.json`

**Intent**: Labels for the dropdown (label, "All muscles", the "all of this area" entry) and for the Recent group, in both languages.

**Contract**: New keys under `exercises.picker.*` (and a muscle-filter block), present in both files with identical key sets (`locales.test.ts` enforces parity).

#### 4. Tests

**Files**: `frontend/src/utils/exercises.test.ts` (new or extended), `frontend/e2e/exercise-picker-filter.spec.ts` (new), `frontend/e2e/exercise-favorites.spec.ts`, `frontend/e2e/workout-ui.spec.ts` and its baselines

**Intent**: Cover the matching rules, the grouping rules and the user-visible behaviour on both pages, and keep visual baselines honest.

**Contract**: Unit tests for the muscle match (area, specific muscle, primary-only) and the grouping (favourites win over recent, at most 5 recent, each exercise once, selected stays). The new e2e spec runs on the workout page and the plan editor: pick an area then a specific muscle, combine with the text search, selection survives the filter, and Recent appears after logging sets through the API (built-in exercises reached through the search box and anchored name matches, per `CLAUDE.md`). Existing picker specs are adjusted only where Recent changes their expectations. The `workout-ui` screenshots are refreshed for Windows locally and for Linux by the procedure used in `994ca8c`, each with an explained visual delta.

### Success Criteria:

#### Automated Verification:

- Unit tests for the muscle match and the grouping pass: `cd frontend && npx vitest run`
- New picker e2e spec passes on the workout page and the plan editor: `npx playwright test e2e/exercise-picker-filter.spec.ts`
- Full e2e suite passes with the updated picker specs: `npm run test:e2e`
- Type check, lint and token check pass: `npx tsc -b`, `npm run lint`, `npm run check:tokens`
- `workout-ui` visual specs pass against refreshed Windows and Linux baselines: `npx playwright test e2e/workout-ui.spec.ts`
- Backend tests still pass: `./mvnw test`

#### Manual Verification:

- On the workout page and the plan editor the dropdown narrows the list by area and by specific muscle, combines with the text search, and keeps the chosen exercise selected
- Recent shows the last 5 logged exercises after Favourites, with no exercise listed twice
- At 375 px width the filter, search and select are usable, and hover, focus-visible and disabled states look right in light and dark mode
- Polish labels read correctly

**Implementation Note**: After completing this phase and all automated verification passes, pause here for manual confirmation from the human that the manual testing was successful before proceeding to the next phase.

---

## Phase 3: Exercises page

### Overview

Make browsing the full catalog less tedious and unify the muscle filter with the picker.

### Changes Required:

#### 1. Page size and shared muscle dropdown

**File**: `frontend/src/pages/ExercisesPage.tsx`

**Intent**: Cut the page count and drop the second, flat muscle filter.

**Contract**: `PAGE_SIZE` becomes 25. The flat 20-item select is replaced by `MuscleFilter` matching the primary muscle only (decided during phase 2: secondary muscles no longer match); the filter state accepts the area values; "Clear filters" and returning to page 1 on any filter change keep working.

#### 2. Specs and documentation

**Files**: `frontend/e2e/exercises-pagination.spec.ts`, `exercises-list.spec.ts`, `exercise-favorites.spec.ts`, `CLAUDE.md`

**Intent**: Update every assertion that depends on 10 per page or on the old select, and record the final picture for future sessions.

**Contract**: Specs use the new page size (including page-count arithmetic and "10 per page" assertions) and select muscles through the new dropdown. `CLAUDE.md` exercise-catalog notes describe the picker filter and Recent group, the 25-per-page list, the shared cache and its invalidation points, the 100-exercise cap and the re-measured payload.

### Success Criteria:

#### Automated Verification:

- Exercises-page e2e specs pass with 25 per page and the shared dropdown: `npx playwright test e2e/exercises-pagination.spec.ts e2e/exercises-list.spec.ts e2e/exercise-favorites.spec.ts`
- Full e2e, unit and backend suites pass: `npm run test:e2e`, `npx vitest run`, `./mvnw test`
- Type check, lint and token check pass: `npx tsc -b`, `npm run lint`, `npm run check:tokens`
- CI is green on the PR

#### Manual Verification:

- The unfiltered list shows 25 per page, Previous and Next work, and filtering by area or by a specific muscle returns to page 1
- A muscle filter on the Exercises page lists only exercises whose primary muscle matches (none that work it only as a secondary one)
- The final `/api/exercises` payload and cold-load time are re-measured and the numbers are recorded in `CLAUDE.md`

---

## Testing Strategy

### Unit Tests:

- Muscle-match helper: all muscles, an area, a specific muscle, primary-only (secondary never matches)
- Picker grouping: favourites win over recent, at most 5 recent, ties by name, each exercise once, selected exercise retained, flat list when no favourites and no logs
- Exercise cache: single fetch, invalidation, expiry, failed fetch not cached, cleared on logout

### Integration Tests:

- Backend: custom-exercise cap (limit, per-user, delete frees a slot), `lastLoggedAt` per user, gzip response header
- e2e: picker filter and Recent on the workout page and the plan editor; data isolation after switching users; Exercises page paging and filters

### Manual Testing Steps:

1. Log sets for six different exercises, then open the workout page: Recent lists the five newest, after Favourites, each once.
2. Choose "Legs", then "Quads", then add a search term: the list narrows each time and the selected exercise stays.
3. Create custom exercises until the limit message appears (in English, then Polish); delete one and create again.
4. Check the network panel for gzip and for no refetch when moving between pages.
5. Switch to another account and confirm no exercises or stars from the first account appear.

## Performance Considerations

The list drops from 113 KB to about 19 KB on the wire and is fetched once per cache window. The per-user last-logged query scans that user's own sets, which is fine at current volumes; if histories grow very large it can be indexed or cached later. Rendering a filtered native select is cheap, and the filter shrinks it further.

## Migration Notes

No Flyway migration. `lastLoggedAt` is derived at read time, and the cap is enforced in code. The new API field is additive, so older cached clients keep working.

## References

- Related change: the exercise catalog and technique-cue work in PRs #73 and #74 (`context/changes/` has no research for this change)
- Picker: `frontend/src/components/ExercisePicker.tsx`; callers `WorkoutPage.tsx:338`, `PlanEditorPage.tsx:212`
- Exercises page filter and paging: `frontend/src/pages/ExercisesPage.tsx:26`, `:153-157`
- Create path for the cap: `src/main/java/com/example/gymtrack/exercise/ExerciseService.java:72`
- Muscle areas: `frontend/src/utils/muscleGroups.ts`

## Progress

> Convention: `- [ ]` pending, `- [x]` done. Append ` — <commit sha>` when a step lands. Do not rename step titles. See `references/progress-format.md`.

### Phase 1: Backend and data layer

#### Automated

- [x] 1.1 Backend tests pass, including the new cap, last-logged and compression tests — 582bbe4
- [x] 1.2 A gzip request to /api/exercises is answered with Content-Encoding gzip — 582bbe4
- [x] 1.3 The 101st custom exercise is rejected with 409 EXERCISE_LIMIT_REACHED, other users and deleted slots unaffected — 582bbe4
- [x] 1.4 lastLoggedAt is the newest set time per exercise for the caller only, null when never logged — 582bbe4
- [x] 1.5 Cache unit tests pass (single fetch, invalidation, failed fetch not cached, cleared on logout) — 582bbe4
- [x] 1.6 Type check, lint and token check pass — 582bbe4
- [x] 1.7 The e2e suite, including data-isolation, stays green — 582bbe4

#### Manual

- [x] 1.8 The 101st custom exercise shows the limit message in English and Polish, and deleting one lets the next create succeed — 582bbe4
- [x] 1.9 /api/exercises is gzip-compressed (about 19 KB) and moving between pages does not refetch within the cache window — 582bbe4
- [x] 1.10 After starring an exercise or logging a set the next page shows the new state — 582bbe4

### Phase 2: Picker filter and Recent group

#### Automated

- [x] 2.1 Unit tests for the muscle match and the picker grouping pass — 308eaed
- [x] 2.2 The new picker e2e spec passes on the workout page and the plan editor — 308eaed
- [x] 2.3 The full e2e suite passes with the updated picker specs — 308eaed
- [x] 2.4 Type check, lint and token check pass — 308eaed
- [x] 2.5 The workout-ui visual specs pass against refreshed Windows and Linux baselines — d8a9380
- [x] 2.6 Backend tests still pass — 308eaed

#### Manual

- [x] 2.7 The dropdown narrows the list by area and by specific muscle, combines with the text search and keeps the chosen exercise — 308eaed
- [x] 2.8 Recent shows the last 5 logged exercises after Favourites with no duplicates — 308eaed
- [x] 2.9 At 375 px width the controls are usable and hover, focus-visible and disabled states look right in light and dark mode — 308eaed
- [x] 2.10 Polish labels read correctly — 308eaed

### Phase 3: Exercises page

#### Automated

- [x] 3.1 Exercises-page e2e specs pass with 25 per page and the shared dropdown — 0b9d9a9
- [x] 3.2 Full e2e, unit and backend suites pass — 0b9d9a9
- [x] 3.3 Type check, lint and token check pass — 0b9d9a9
- [x] 3.4 CI is green on the PR — d8a9380

#### Manual

- [x] 3.5 The unfiltered list shows 25 per page, the pager works and filtering returns to page 1 — 0b9d9a9
- [x] 3.6 The Exercises page muscle filter lists only exercises with that primary muscle — 0b9d9a9
- [x] 3.7 The final payload and cold-load time are re-measured and recorded in CLAUDE.md — 0b9d9a9
