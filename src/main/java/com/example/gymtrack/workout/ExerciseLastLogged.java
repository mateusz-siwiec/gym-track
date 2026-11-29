package com.example.gymtrack.workout;

import java.time.Instant;
import java.util.UUID;

/** When a user last logged a set of one exercise. */
public record ExerciseLastLogged(UUID exerciseId, Instant lastLoggedAt) {
}
