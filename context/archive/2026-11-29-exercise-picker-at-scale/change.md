---
change_id: exercise-picker-at-scale
title: Exercise picker UX and performance for a 460-exercise catalog
status: archived
created: 2026-11-29
updated: 2026-11-30
archived_at: 2026-11-30T11:25:44Z
---

## Notes

Exercise picker UX and performance for the ~460-exercise catalog. Scope discussed with the user: (1) primary-muscle dropdown filter in the shared ExercisePicker (used by WorkoutPage and PlanEditorPage), options grouped by body area (MuscleParent) listing the specific muscle groups, default "All muscles", combined with the existing text search, selected exercise always stays in the list, EN+PL labels; (2) favourites first (already exists) plus a "recent" group of recently logged exercises; (3) better picker control than a native select with 460 options, e.g. searchable combobox, especially on phones; (4) Exercises list page size / paging review (currently 10 per page); (5) performance: avoid every page refetching the full /api/exercises list (shared client cache), measure payload size and cold load on a throttled connection first, decide whether server-side filtering is needed; (6) cap on custom (user-created) exercises per user, suggested 100, backend rejects the 101st with a clear error, form shows message. Constraints from CLAUDE.md: design tokens only (no literal colours/arbitrary values), npm run check:tokens, new interactive controls need hover/focus-visible/disabled states, e2e specs must reach built-in exercises via the search box and match names anchored at the start, catalog-size assertions in tests, next Flyway migration is V22, both locale files need every key. Open questions to resolve in the plan: filter granularity (20 muscles vs 6 areas), cap number, whether recent group is in scope now.
