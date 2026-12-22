---
change_id: previous-workouts-history
title: Show the last three workouts of an exercise in the workout hint
status: implemented
created: 2026-12-22
updated: 2026-12-22
archived_at: null
---

## Notes

Small change, done without research/plan/review at the user's request; this file is the record.

Request: while training, be able to read 3 workouts back for the selected exercise, with each workout's date visible.

What was built:

- `GET /api/exercises/{id}/previous-workout?planId=` keeps the latest session at the top level and adds
  `earlier`: up to 2 sessions before it, newest first (`sessionId`, `endedAt`, `sets`). No migration.
- `PreviousWorkoutHint` shows one workout at a time with its date and "n of 3". Arrows (or a horizontal swipe)
  page between them; left is older. It returns to the latest workout after switching exercise. The year is added
  when it is not the current one. A first version with an expandable list was rejected by the user as ugly.
- Tests: `PreviousWorkoutControllerTest`, `frontend/e2e/previous-workouts.spec.ts`.

Assumptions not explicitly confirmed by the user: "3 workouts" counts the latest one (1 + 2 older), and only
workouts of the same plan count, as before (free-form workouts have no hint).
