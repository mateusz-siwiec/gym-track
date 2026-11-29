package com.example.gymtrack.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@Testcontainers
@TestPropertySource(properties = "JWT_SECRET=integration-test-signing-key-at-least-256-bits-long")
class ExerciseSeedTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private ExerciseRepository exerciseRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void seedHasExpectedExercisesWithUniqueSlugs() {
		List<Exercise> exercises = exerciseRepository.findAll();

		// 50 original catalog exercises + 410 added by V20 (atlas seed).
		assertThat(exercises).hasSize(460);
		assertThat(exercises.stream().map(Exercise::getSlug).distinct()).hasSize(460);
	}

	@Test
	void everyMuscleGroupHasAtLeastThreePrimaryExercises() {
		var countsByGroup = exerciseRepository.findAll().stream()
				.collect(Collectors.groupingBy(Exercise::getPrimaryMuscleGroup, Collectors.counting()));

		// LOWER_BACK, TRAPS, FOREARMS and OBLIQUES were introduced by V10 (split of BACK and CORE) and have no
		// dedicated catalog exercises yet; V12 (split of SHOULDERS, new adductor/abductor groups) leaves
		// SIDE_DELTS, ADDUCTORS and ABDUCTORS with two catalog exercises each; V14 (split of CHEST) leaves
		// UPPER_CHEST with one and LOWER_CHEST with two. Every other group has at least three.
		Set<MuscleGroup> belowThree = EnumSet.of(MuscleGroup.LOWER_BACK, MuscleGroup.TRAPS, MuscleGroup.FOREARMS,
				MuscleGroup.OBLIQUES, MuscleGroup.SIDE_DELTS, MuscleGroup.ADDUCTORS, MuscleGroup.ABDUCTORS,
				MuscleGroup.UPPER_CHEST, MuscleGroup.LOWER_CHEST);

		for (MuscleGroup group : MuscleGroup.values()) {
			if (belowThree.contains(group)) {
				continue;
			}
			assertThat(countsByGroup.getOrDefault(group, 0L)).as(group.name()).isGreaterThanOrEqualTo(3);
		}
	}

	@Test
	void noExerciseListsItsPrimaryGroupAsSecondary() {
		for (Exercise exercise : exerciseRepository.findAll()) {
			assertThat(exercise.getSecondaryMuscleGroups()).as(exercise.getSlug())
					.doesNotContain(exercise.getPrimaryMuscleGroup());
		}
	}

	@Test
	void splitBackMigrationRemapsBuiltInExercisesBySlug() {
		assertPrimary("deadlift", MuscleGroup.LOWER_BACK);
		assertPrimary("pull-up", MuscleGroup.LATS);
		assertPrimary("barbell-row", MuscleGroup.LATS);
		assertPrimary("lat-pulldown", MuscleGroup.LATS);

		assertSecondaries("face-pull", MuscleGroup.TRAPS);
		assertSecondaries("romanian-deadlift", MuscleGroup.GLUTES, MuscleGroup.LOWER_BACK);
		assertSecondaries("good-morning", MuscleGroup.GLUTES, MuscleGroup.LOWER_BACK);
		assertSecondaries("hanging-leg-raise", MuscleGroup.FOREARMS);
		assertSecondaries("barbell-row", MuscleGroup.BICEPS, MuscleGroup.TRAPS, MuscleGroup.FOREARMS);
		assertSecondaries("pull-up", MuscleGroup.BICEPS, MuscleGroup.FOREARMS);
		assertSecondaries("deadlift", MuscleGroup.HAMSTRINGS, MuscleGroup.GLUTES, MuscleGroup.TRAPS,
				MuscleGroup.FOREARMS);
		assertSecondaries("hammer-curl", MuscleGroup.FOREARMS);
	}

	@Test
	void splitCoreMigrationRemapsBuiltInExercisesBySlug() {
		assertPrimary("plank", MuscleGroup.ABS);
		assertPrimary("hanging-leg-raise", MuscleGroup.ABS);
		assertPrimary("cable-crunch", MuscleGroup.ABS);
		assertPrimary("ab-wheel-rollout", MuscleGroup.ABS);

		// V15 dropped the FRONT_DELTS secondary that the shoulders split (V12) had given these two.
		assertSecondaries("plank", MuscleGroup.OBLIQUES);
		assertSecondaries("ab-wheel-rollout", MuscleGroup.OBLIQUES);
		assertSecondaries("push-up", MuscleGroup.TRICEPS, MuscleGroup.FRONT_DELTS, MuscleGroup.ABS);
		assertSecondaries("back-squat", MuscleGroup.GLUTES, MuscleGroup.ABS);
		assertSecondaries("front-squat", MuscleGroup.GLUTES, MuscleGroup.ABS);
	}

	@Test
	void splitShouldersMigrationRetagsBuiltInExercisesBySlug() {
		assertPrimary("overhead-press", MuscleGroup.FRONT_DELTS);
		assertPrimary("arnold-press", MuscleGroup.FRONT_DELTS);
		assertPrimary("lateral-raise", MuscleGroup.SIDE_DELTS);
		assertPrimary("face-pull", MuscleGroup.REAR_DELTS);

		assertSecondaries("overhead-press", MuscleGroup.TRICEPS, MuscleGroup.SIDE_DELTS);
		assertSecondaries("arnold-press", MuscleGroup.TRICEPS, MuscleGroup.SIDE_DELTS);
		assertSecondaries("face-pull", MuscleGroup.TRAPS);
		assertSecondaries("barbell-bench-press", MuscleGroup.TRICEPS, MuscleGroup.FRONT_DELTS);
		assertSecondaries("incline-dumbbell-press", MuscleGroup.TRICEPS, MuscleGroup.FRONT_DELTS);
		assertSecondaries("close-grip-bench-press", MuscleGroup.MID_CHEST, MuscleGroup.FRONT_DELTS);
	}

	@Test
	void splitShouldersMigrationAddsNewCatalogExercises() {
		assertPrimary("hip-adduction-machine", MuscleGroup.ADDUCTORS);
		assertPrimary("copenhagen-plank", MuscleGroup.ADDUCTORS);
		assertPrimary("hip-abduction-machine", MuscleGroup.ABDUCTORS);
		assertPrimary("banded-lateral-walk", MuscleGroup.ABDUCTORS);
		assertPrimary("reverse-pec-deck", MuscleGroup.REAR_DELTS);
		assertPrimary("bent-over-rear-delt-fly", MuscleGroup.REAR_DELTS);
		assertPrimary("front-raise", MuscleGroup.FRONT_DELTS);
		assertPrimary("cable-lateral-raise", MuscleGroup.SIDE_DELTS);

		assertSecondaries("hip-adduction-machine");
		assertSecondaries("hip-abduction-machine");
		assertSecondaries("copenhagen-plank", MuscleGroup.ABS, MuscleGroup.OBLIQUES);
		assertSecondaries("banded-lateral-walk", MuscleGroup.GLUTES);
		assertSecondaries("reverse-pec-deck", MuscleGroup.TRAPS);
		assertSecondaries("bent-over-rear-delt-fly", MuscleGroup.TRAPS);
		assertSecondaries("front-raise", MuscleGroup.SIDE_DELTS);
		assertSecondaries("cable-lateral-raise", MuscleGroup.FRONT_DELTS);

		for (String slug : List.of("hip-adduction-machine", "copenhagen-plank", "hip-abduction-machine",
				"banded-lateral-walk", "reverse-pec-deck", "bent-over-rear-delt-fly", "front-raise",
				"cable-lateral-raise")) {
			assertThat(bySlug(slug).getOwnerId()).as(slug).isNull();
		}
	}

	@Test
	void splitChestMigrationRetagsAndAddsCatalogExercises() {
		assertPrimary("incline-dumbbell-press", MuscleGroup.UPPER_CHEST);
		assertPrimary("barbell-bench-press", MuscleGroup.MID_CHEST);
		assertPrimary("chest-fly", MuscleGroup.MID_CHEST);
		assertPrimary("push-up", MuscleGroup.MID_CHEST);
		assertPrimary("decline-bench-press", MuscleGroup.LOWER_CHEST);
		assertPrimary("chest-dip", MuscleGroup.LOWER_CHEST);

		assertSecondaries("decline-bench-press", MuscleGroup.TRICEPS, MuscleGroup.FRONT_DELTS);
		assertSecondaries("chest-dip", MuscleGroup.TRICEPS, MuscleGroup.FRONT_DELTS);
		assertThat(bySlug("decline-bench-press").getOwnerId()).isNull();
		assertThat(bySlug("chest-dip").getOwnerId()).isNull();
	}

	@Test
	void noStoredGroupIsARetiredOne() {
		for (String retired : List.of("BACK", "CORE", "SHOULDERS", "CHEST")) {
			Integer primaries = jdbcTemplate.queryForObject(
					"select count(*) from exercises where primary_muscle_group = ?", Integer.class, retired);
			Integer secondaries = jdbcTemplate.queryForObject(
					"select count(*) from exercise_secondary_muscle_groups where muscle_group = ?", Integer.class,
					retired);

			assertThat(primaries).as(retired + " primary").isZero();
			assertThat(secondaries).as(retired + " secondary").isZero();
		}
	}

	@Test
	void everyStoredGroupStringMapsToAMuscleGroup() {
		List<String> stored = jdbcTemplate.queryForList("""
				select primary_muscle_group from exercises
				union
				select muscle_group from exercise_secondary_muscle_groups
				""", String.class);
		List<String> known = Arrays.stream(MuscleGroup.values()).map(Enum::name).toList();

		assertThat(stored).isNotEmpty().isSubsetOf(known);
	}

	@Test
	void weightModeMigrationClassifiesBuiltInExercisesBySlug() {
		for (String slug : List.of("ab-wheel-rollout", "banded-lateral-walk", "copenhagen-plank")) {
			assertThat(bySlug(slug).getWeightMode()).as(slug).isEqualTo(WeightMode.NONE);
		}
		for (String slug : List.of("pull-up", "chest-dip", "push-up", "hanging-leg-raise", "plank")) {
			assertThat(bySlug(slug).getWeightMode()).as(slug).isEqualTo(WeightMode.OPTIONAL);
		}
		assertThat(bySlug("barbell-row").getWeightMode()).isEqualTo(WeightMode.REQUIRED);
		assertThat(bySlug("back-squat").getWeightMode()).isEqualTo(WeightMode.REQUIRED);
	}

	private void assertPrimary(String slug, MuscleGroup expected) {
		assertThat(bySlug(slug).getPrimaryMuscleGroup()).as(slug).isEqualTo(expected);
	}

	private void assertSecondaries(String slug, MuscleGroup... expected) {
		assertThat(bySlug(slug).getSecondaryMuscleGroups()).as(slug).containsExactlyInAnyOrder(expected);
	}

	private Exercise bySlug(String slug) {
		return exerciseRepository.findAll().stream().filter(e -> e.getSlug().equals(slug)).findFirst()
				.orElseThrow();
	}

	@Test
	void durationMeasureMigrationMarksPlanksAsDurationAndEverythingElseAsReps() {
		for (String slug : List.of("plank", "copenhagen-plank")) {
			assertThat(bySlug(slug).getMeasure()).as(slug).isEqualTo(Measure.DURATION);
		}
		assertThat(exerciseRepository.findAll().stream().filter(e -> e.getMeasure() == Measure.DURATION))
				.extracting(Exercise::getSlug)
				.contains("plank", "copenhagen-plank")
				// V20 adds further timed holds (planks, hollow body, carries); everything else stays in reps.
				.doesNotContain("barbell-bench-press", "deadlift", "pull-up");
		assertThat(bySlug("barbell-bench-press").getMeasure()).isEqualTo(Measure.REPS);
		assertThat(bySlug("deadlift").getMeasure()).isEqualTo(Measure.REPS);
	}

}
