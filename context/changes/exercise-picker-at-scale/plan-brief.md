# Exercise Picker at Scale — Plan Brief

> Full plan: `context/changes/exercise-picker-at-scale/plan.md`

## What & Why

The exercise catalog grew from 50 to 460 exercises, but the picker, the list endpoint and the Exercises page were built for 50. This change keeps the app fast and usable at that size: filter the picker by muscle, surface the exercises people actually do, load the list cheaply, cap custom exercises, and make the Exercises page less tedious.

## Starting Point

One shared `ExercisePicker` serves the workout page and the plan editor, with text search and favourites only. `GET /api/exercises` sends 113 KB uncompressed and seven pages each refetch it. The Exercises page already has a flat 20-item muscle select and pages at 10. Custom exercises are unlimited, and nothing records when an exercise was last logged.

## Desired End State

In the picker you choose "All muscles", an area (Chest, Back, Shoulders, Arms, Legs, Core) or a specific muscle, combined with the text search; Favourites come first, then your 5 most recent exercises. The list loads compressed (about 19 KB) and once per few minutes. You can have at most 100 custom exercises, with a clear message in English and Polish. The Exercises page shows 25 per page and uses the same dropdown.

## Key Decisions Made

| Decision | Choice | Why (1 sentence) | Source |
| --- | --- | --- | --- |
| Filter granularity | 20 muscles grouped under 6 areas, plus an "all of this area" entry | Reuses `MUSCLE_PARENTS` and goes from broad to precise in one control | Plan |
| Picker control | Keep the native select | Accessible and phone-friendly, with no new component to build and test | Plan |
| Recent group | Last 5 logged, after Favourites, via a `lastLoggedAt` API field | The few exercises people do matter more than catalog size | Plan |
| Custom exercise cap | 100 per user, 409 `EXERCISE_LIMIT_REACHED` | Stops runaway growth while far above normal use | Plan |
| Exercises list paging | 25 per page | One constant cuts 46 pages to about 19 and keeps the tested pager | Plan |
| Performance | Gzip plus a shared client cache | Cuts bytes and repeat fetches without changing the API contract | Plan |
| Exercises page filter | Share the same grouped dropdown (primary or secondary) | One control, one set of labels and tests | Plan |
| Delivery | Three phases, one PR each | Small, independently green PRs after a slow-CI week | Plan |

## Scope

**In scope:** gzip; `lastLoggedAt` on exercises; the 100-exercise cap; a shared client cache; the grouped muscle dropdown; the Recent group; 25 per page on the Exercises page; tests, translations and visual baselines; `CLAUDE.md` notes.

**Out of scope:** server-side filtering or paging; a custom combobox; infinite scroll; new database indexes or migrations; changes to muscles, cues or names.

## Architecture / Approach

Back end first (compression, the new field, the cap), then the client cache so pages stop refetching. The picker work in phase 2 builds on the new field and the cached list, and builds a reusable `MuscleFilter` that phase 3 drops into the Exercises page. The cache is cleared on logout and login and after every mutation that changes an exercise or when it was last logged.

## Phases at a Glance

| Phase | What it delivers | Key risk |
| --- | --- | --- |
| 1. Backend and data layer | Gzip, `lastLoggedAt`, 100-exercise cap, shared client cache | Stale or cross-user data from the cache |
| 2. Picker filter and Recent | Grouped muscle dropdown and Recent group in the picker, tests, baselines | Visual baselines on Linux; keeping each exercise listed once |
| 3. Exercises page | 25 per page, shared dropdown, spec updates, `CLAUDE.md` notes | Many specs assume 10 per page |

**Prerequisites:** the exercise catalog and technique cues are merged (PRs #73 and #74); a local Postgres for e2e.
**Estimated effort:** about 3 sessions across 3 phases.

## Open Risks & Assumptions

- The cap is count-then-insert, so two simultaneous creates can overshoot by one or two; accepted for a soft cap.
- Linux visual baselines need regenerating; the procedure from commit `994ca8c` is assumed to still work.
- The per-user last-logged query scans that user's sets; fine now, revisit if histories grow very large.

## Success Criteria (Summary)

- Choosing an area or muscle in the picker narrows the list on both the workout page and the plan editor, and your recent exercises are one tap away.
- The exercise list loads in about 19 KB and is not refetched on every page.
- A 101st custom exercise is refused with a clear message, and the Exercises page is quick to browse.
