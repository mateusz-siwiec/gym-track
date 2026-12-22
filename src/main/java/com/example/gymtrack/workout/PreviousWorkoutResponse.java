package com.example.gymtrack.workout;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The latest session at the top level; {@code earlier} holds the ones before it, newest first. */
public record PreviousWorkoutResponse(UUID exerciseId, UUID sessionId, Instant endedAt, List<SetEntry> sets,
		List<SessionEntry> earlier) {

	public record SessionEntry(UUID sessionId, Instant endedAt, List<SetEntry> sets) {
	}

	public record SetEntry(Integer reps, Integer durationSeconds, BigDecimal weightKg, boolean toFailure) {
	}

}
