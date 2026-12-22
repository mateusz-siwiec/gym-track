---
change_id: visual-polish
title: Visual fixes from a walk through the app, mostly for phones
status: implemented
created: 2026-12-22
updated: 2026-12-22
archived_at: null
---

## Notes

The user asked for nine fixes proposed after a dark-theme walk through the app, to be checked by them on screen.
Done directly, without a separate plan.

1. Workout: the exercise select takes the whole row; the technique and substitute actions sit below it.
2. Phones (<=480px): signed-in views have no card frame and less padding. Auth screens keep the card.
3. Workout: search and muscle filter are behind "Filter list" (`ExercisePicker collapsibleFilters`; closing it
   clears them). The plan editor still shows them. With no sets, only the one "no exercises yet" notice is shown.
4. Plans: a hint explains the row checkbox and arrow. The one-line row layout is unchanged.
5. Set weights use the language's number format and "reps × kg" order, on the dashboard records too.
6. Workout details: sets are label / value rows instead of a doubly numbered list.
7. Measurement form: left and right limbs sit side by side.
8. Window buttons read "7 days", "30 days", "90 days".
9. Under 768px, headings that repeat the top bar title are visually hidden (`.page-title-repeated`).

Adjusted after the user looked at it on screen:

- Workout: "find substitute" and "filter list" share one line, the info icon sits at the end of the "Exercise" label.
- The card frame now goes away up to 768px, the same breakpoint as the hidden headings.
- The skip button stays full width under the selected entry (a small one was rejected); more room around the
  skipped badge and under the plan list.
- "To failure" stays a plain checkbox (a framed row was rejected).
- End-workout and delete-workout confirmations: question on its own line, Cancel left, Confirm right. Plan and set
  deletion still have Confirm on the left.

Screenshot baselines for the dashboard and workout were refreshed for this new look.
