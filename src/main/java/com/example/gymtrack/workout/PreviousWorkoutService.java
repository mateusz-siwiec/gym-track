package com.example.gymtrack.workout;

import com.example.gymtrack.common.ErrorCode;
import com.example.gymtrack.exercise.ExerciseRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The sets of the user's latest ended sessions of a plan that contain the exercise. */
@Service
public class PreviousWorkoutService {

	private static final int SESSION_LIMIT = 3;

	private final WorkoutSessionRepository sessionRepository;

	private final WorkoutSetRepository setRepository;

	private final ExerciseRepository exerciseRepository;

	public PreviousWorkoutService(WorkoutSessionRepository sessionRepository, WorkoutSetRepository setRepository,
			ExerciseRepository exerciseRepository) {
		this.sessionRepository = sessionRepository;
		this.setRepository = setRepository;
		this.exerciseRepository = exerciseRepository;
	}

	@Transactional(readOnly = true)
	public Optional<PreviousWorkoutResponse> find(UUID userId, UUID exerciseId, UUID planId) {
		if (!exerciseRepository.existsVisible(exerciseId, userId)) {
			throw new WorkoutNotFoundException(ErrorCode.EXERCISE_NOT_FOUND, "Exercise not found");
		}
		List<PreviousWorkoutResponse.SessionEntry> sessions = sessionRepository
			.findRecentEndedInPlanWithExercise(userId, planId, exerciseId, PageRequest.of(0, SESSION_LIMIT))
			.stream()
			.map(session -> toEntry(session, exerciseId))
			.toList();
		if (sessions.isEmpty()) {
			return Optional.empty();
		}
		PreviousWorkoutResponse.SessionEntry latest = sessions.get(0);
		return Optional.of(new PreviousWorkoutResponse(exerciseId, latest.sessionId(), latest.endedAt(), latest.sets(),
				sessions.subList(1, sessions.size())));
	}

	private PreviousWorkoutResponse.SessionEntry toEntry(WorkoutSession session, UUID exerciseId) {
		List<PreviousWorkoutResponse.SetEntry> sets = setRepository
			.findBySessionIdOrderByLoggedAtAscIdAsc(session.getId())
			.stream()
			.filter(set -> set.getExerciseId().equals(exerciseId))
			.map(set -> new PreviousWorkoutResponse.SetEntry(set.getReps(), set.getDurationSeconds(), set.getWeightKg(),
					set.isToFailure()))
			.toList();
		return new PreviousWorkoutResponse.SessionEntry(session.getId(), session.getEndedAt(), sets);
	}

}
