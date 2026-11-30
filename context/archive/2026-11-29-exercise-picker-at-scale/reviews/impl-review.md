<!-- IMPL-REVIEW-REPORT -->
# Implementation Review: Exercise Picker at Scale

- **Plan**: context/changes/exercise-picker-at-scale/plan.md
- **Scope**: Full plan (phases 1-3 of 3)
- **Reviewed phases**: 1, 2, 3
- **Date**: 2026-11-30
- **Verdict**: NEEDS ATTENTION
- **Findings**: 0 critical, 3 warnings, 1 observation

Success criteria: not re-run here; PR #75 merged with backend, frontend and e2e CI green on the final commit (392f2d8).
Intentional deviation (not a finding): the muscle filter matches the primary muscle only, also on the Exercises page (user decision during phase 2; recorded in plan.md and CLAUDE.md).

## Verdicts

| Dimension | Verdict |
|-----------|---------|
| Plan Adherence | PASS |
| Scope Discipline | PASS |
| Safety & Quality | WARNING |
| Architecture | PASS |
| Pattern Consistency | PASS |
| Success Criteria | PASS |

## Findings

### F1 — Exercise cache is invalidated only after a mutation succeeds

- **Severity**: ⚠️ WARNING
- **Impact**: 🔎 MEDIUM — real tradeoff; pause to reason through it
- **Dimension**: Safety & Quality
- **Location**: frontend/src/api/client.ts (createExercise, updateExercise, deleteExercise, setExerciseFavorite, logSet, deleteSet, deleteWorkout)
- **Detail**: invalidateExercises() runs only on success. If the request fails client-side (network drop) after the server committed it, the stale list stays cached for up to 5 minutes (e.g. a star or a logged set not reflected in Favourites/Recent).
- **Fix**: Invalidate in a finally block (or also before awaiting) so any attempted mutation drops the cache.
  - Strength: Cheap, removes the stale-after-ambiguous-failure window.
  - Tradeoff: One extra refetch after failed mutations.
  - Confidence: HIGH — the cache is cheap to rebuild (19 KB gzip).
  - Blind spot: Seven call sites to change consistently.
- **Decision**: FIXED — invalidateExercises() moved into finally in all 7 mutations; new unit test "invalidates even when the mutation request fails" (red without the fix).

### F2 — lastLoggedAt aggregate runs for the whole user on every list and on update

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: src/main/java/com/example/gymtrack/exercise/ExerciseService.java (lastLoggedByExercise, update)
- **Detail**: GET /api/exercises groups all of the caller's sets (expected, accepted in the plan's Performance section). updateExercise runs the same full aggregate just to read one exercise's value.
- **Fix**: Add a repository query for max(loggedAt) by userId and exerciseId and use it in update.
- **Decision**: FIXED — WorkoutSetRepository.findLastLoggedAt(userId, exerciseId) used by update; new test updateReturnsTheCallersLastLoggedAtForThatExerciseOnly.

### F3 — Token cleared on failed getMe without invalidating the exercise cache

- **Severity**: ⚠️ WARNING
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Safety & Quality
- **Location**: frontend/src/auth/AuthContext.tsx:41
- **Detail**: Harmless today (the cache is empty at startup and login/register invalidate), but isolation depends on call order.
- **Fix**: Call invalidateExercises() wherever the token is cleared.
- **Decision**: FIXED — clearStoredToken() now also invalidates the exercise cache (covers the failed getMe path); redundant call removed from logout().

### F4 — No test for "cache cleared on logout"

- **Severity**: 💬 OBSERVATION
- **Impact**: 🏃 LOW — quick decision; fix is obvious and narrowly scoped
- **Dimension**: Plan Adherence
- **Location**: frontend/src/api/client.exercises.test.ts
- **Detail**: Plan item 1.5 lists "cleared on logout"; the unit tests cover single fetch, invalidation, failed fetch, copies and TTL, but logout is only covered indirectly by data-isolation.spec.ts.
- **Fix**: Add a test that drives AuthContext logout/login and asserts a refetch.
- **Decision**: FIXED — unit test "is cleared when the stored token is cleared" (red without the F3 fix).
