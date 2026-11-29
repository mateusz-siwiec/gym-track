package com.example.gymtrack.exercise;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * Response shape for a catalog or custom exercise; {@code custom} marks the caller's own and
 * {@code favorite} marks one the caller starred;
 * {@code lastLoggedAt} is when the caller last logged a set of it, or null if never.
 */
public record ExerciseResponse(UUID id, String slug, String name, MuscleGroup primaryMuscleGroup,
		Set<MuscleGroup> secondaryMuscleGroups, boolean custom, boolean favorite, WeightMode weightMode,
		Measure measure, Instant lastLoggedAt) {

	static ExerciseResponse from(Exercise exercise, boolean favorite, Instant lastLoggedAt) {
		Set<MuscleGroup> secondary = EnumSet.noneOf(MuscleGroup.class);
		secondary.addAll(exercise.getSecondaryMuscleGroups());
		return new ExerciseResponse(exercise.getId(), exercise.getSlug(), exercise.getName(),
				exercise.getPrimaryMuscleGroup(), secondary, exercise.getOwnerId() != null, favorite,
				exercise.getWeightMode(), exercise.getMeasure(), lastLoggedAt);
	}

}
