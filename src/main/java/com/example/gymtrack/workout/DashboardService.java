package com.example.gymtrack.workout;

import com.example.gymtrack.common.ErrorCode;
import com.example.gymtrack.common.ResourceNotFoundException;
import com.example.gymtrack.exercise.Exercise;
import com.example.gymtrack.exercise.ExerciseRepository;
import com.example.gymtrack.exercise.MuscleGroup;
import com.example.gymtrack.exercise.MuscleParent;
import com.example.gymtrack.user.User;
import com.example.gymtrack.user.UserRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Aggregates over the user's ended workouts in a rolling window (now minus N days). Active
 * sessions never count. Data volume per user is small, so count and duration are derived in
 * memory from the session list.
 */
@Service
public class DashboardService {

	static final Set<Integer> ALLOWED_DAYS = Set.of(7, 30, 90);

	static final String ALL = "all";

	static final int MIN_WEEKLY_GOAL = 1;

	static final int MAX_WEEKLY_GOAL = 14;

	private static final Duration WEEK = Duration.ofDays(7);

	private static final int WEEKS = 12;

	private static final int RECENT_RECORDS = 5;

	private static final String UNKNOWN_EXERCISE = "Unknown exercise";

	private final WorkoutSessionRepository sessionRepository;

	private final WorkoutSetRepository setRepository;

	private final UserRepository userRepository;

	private final ExerciseRepository exerciseRepository;

	private final PersonalRecordService personalRecordService;

	public DashboardService(WorkoutSessionRepository sessionRepository, WorkoutSetRepository setRepository,
			UserRepository userRepository, ExerciseRepository exerciseRepository,
			PersonalRecordService personalRecordService) {
		this.sessionRepository = sessionRepository;
		this.setRepository = setRepository;
		this.userRepository = userRepository;
		this.exerciseRepository = exerciseRepository;
		this.personalRecordService = personalRecordService;
	}

	/** Sets (or clears, with null) the weekly workout goal; only integers 1..14 are accepted. */
	@Transactional
	public Integer setWeeklyGoal(UUID userId, Object value) {
		Integer goal = null;
		if (value != null) {
			if (!(value instanceof Integer number) || number < MIN_WEEKLY_GOAL || number > MAX_WEEKLY_GOAL) {
				throw new InvalidWeeklyGoalException(ErrorCode.INVALID_WEEKLY_GOAL,
						"weeklyGoal must be an integer from " + MIN_WEEKLY_GOAL + " to " + MAX_WEEKLY_GOAL + " or null");
			}
			goal = number;
		}
		if (userRepository.updateWeeklyGoal(userId, goal) == 0) {
			throw new ResourceNotFoundException(ErrorCode.USER_NOT_FOUND, "User not found");
		}
		return goal;
	}

	/**
	 * Twelve weekly blocks (block k is {@code [now - (k+1)*7d, now - k*7d)}, k=0 current), the
	 * streak and the latest personal records, all anchored on one {@code now} and on session
	 * endedAt. The streak counts consecutive full blocks before the current one that met the goal,
	 * plus one if the current block already does.
	 */
	@Transactional(readOnly = true)
	public DashboardInsightsResponse insights(UUID userId) {
		Instant now = Instant.now();
		Map<Long, List<WorkoutSession>> byBlock = sessionRepository.findEndedBetween(userId, Instant.EPOCH, now)
			.stream()
			// minusNanos(1) keeps the block's lower edge inclusive: an age of exactly k weeks falls in block k-1.
			.collect(Collectors.groupingBy(
					session -> Duration.between(session.getEndedAt(), now).minusNanos(1).dividedBy(WEEK)));

		List<UUID> recentSessionIds = new ArrayList<>();
		for (long k = 0; k < WEEKS; k++) {
			byBlock.getOrDefault(k, List.of()).forEach(session -> recentSessionIds.add(session.getId()));
		}
		Map<UUID, BigDecimal> volumeBySession = new HashMap<>();
		if (!recentSessionIds.isEmpty()) {
			for (SessionAggregate aggregate : setRepository.aggregateBySession(recentSessionIds)) {
				volumeBySession.put(aggregate.sessionId(), aggregate.volumeKg());
			}
		}
		List<DashboardInsightsResponse.WeeklyVolume> weeklyVolume = new ArrayList<>();
		for (long k = WEEKS - 1; k >= 0; k--) {
			List<WorkoutSession> sessions = byBlock.getOrDefault(k, List.of());
			BigDecimal volume = sessions.stream()
				.map(session -> volumeBySession.getOrDefault(session.getId(), BigDecimal.ZERO))
				.reduce(BigDecimal.ZERO, BigDecimal::add);
			weeklyVolume.add(new DashboardInsightsResponse.WeeklyVolume(now.minus(WEEK.multipliedBy(k + 1)),
					sessions.size(), volume));
		}

		Integer goal = userRepository.findById(userId).map(User::getWeeklyGoal).orElse(null);
		long currentWeekWorkouts = byBlock.getOrDefault(0L, List.of()).size();
		int streakWeeks = 0;
		if (goal != null) {
			for (long k = 1; byBlock.getOrDefault(k, List.of()).size() >= goal; k++) {
				streakWeeks++;
			}
			if (currentWeekWorkouts >= goal) {
				streakWeeks++;
			}
		}

		List<PersonalRecordEntry> records = personalRecordService.recentRecords(userId, RECENT_RECORDS);
		Map<UUID, String> names = records.isEmpty() ? Map.of()
				: exerciseRepository
					.findVisibleByIdIn(records.stream().map(PersonalRecordEntry::exerciseId).distinct().toList(), userId)
					.stream()
					.collect(Collectors.toMap(Exercise::getId, Exercise::getName));
		List<DashboardInsightsResponse.RecentPersonalRecord> recent = records.stream()
			.map(record -> new DashboardInsightsResponse.RecentPersonalRecord(record.sessionId(),
					record.exerciseId(), names.getOrDefault(record.exerciseId(), UNKNOWN_EXERCISE), record.reps(),
					record.durationSeconds(), record.weightKg(), record.achievedAt()))
			.toList();

		return new DashboardInsightsResponse(weeklyVolume,
				new DashboardInsightsResponse.Streak(goal, streakWeeks, currentWeekWorkouts), recent);
	}

	@Transactional(readOnly = true)
	public DashboardStatsResponse stats(UUID userId, String window) {
		Instant now = Instant.now();
		if (ALL.equals(window)) {
			DashboardPeriodTotals current = totals(userId, Instant.EPOCH, now);
			return new DashboardStatsResponse(null, current.workoutCount(), current.totalDurationSeconds(),
					current.totalVolumeKg(), null);
		}
		int days = parseDays(window);
		Duration length = Duration.ofDays(days);
		DashboardPeriodTotals current = totals(userId, now.minus(length), now);
		DashboardPeriodTotals previous = totals(userId, now.minus(length.multipliedBy(2)), now.minus(length));
		return new DashboardStatsResponse(days, current.workoutCount(), current.totalDurationSeconds(),
				current.totalVolumeKg(), previous);
	}

	/**
	 * Sets per muscle group and per parent over ended workouts with {@code endedAt} in the window, one
	 * entry for every group and every parent (zeros included) in enum order. Counting is per exercise: its
	 * sets are primary sets of its primary group (with their to-failure subset) and secondary sets of each
	 * secondary group. A parent counts a set at most once as a primary set (the exercise's primary group is
	 * one of its muscles) and at most once as a secondary set (any secondary group is one of its muscles),
	 * even when it has several secondary muscles there; so a set can be both, but never twice in one count.
	 * {@code totalSets} is the number of sets logged, i.e. the sum of the primary sets.
	 */
	@Transactional(readOnly = true)
	public MuscleGroupStatsResponse muscleGroupStats(UUID userId, String window) {
		Instant now = Instant.now();
		Integer days = null;
		Instant from = Instant.EPOCH;
		if (!ALL.equals(window)) {
			days = parseDays(window);
			from = now.minus(Duration.ofDays(days));
		}
		List<ExerciseSetCount> exerciseCounts = setRepository.countSetsByExerciseBetween(userId, from, now);
		Map<UUID, Exercise> exercises = exerciseRepository
			.findAllById(exerciseCounts.stream().map(ExerciseSetCount::exerciseId).toList())
			.stream()
			.collect(Collectors.toMap(Exercise::getId, Function.identity()));

		Map<MuscleGroup, long[]> groupCounts = new EnumMap<>(MuscleGroup.class);
		Map<MuscleParent, long[]> parentCounts = new EnumMap<>(MuscleParent.class);
		long totalSets = 0;
		for (ExerciseSetCount count : exerciseCounts) {
			totalSets += count.sets();
			Exercise exercise = exercises.get(count.exerciseId());
			if (exercise == null) {
				continue;
			}
			MuscleGroup primary = exercise.getPrimaryMuscleGroup();
			addPrimary(groupCounts, primary, count);
			addPrimary(parentCounts, primary.parent(), count);
			Set<MuscleParent> secondaryParents = EnumSet.noneOf(MuscleParent.class);
			for (MuscleGroup secondary : exercise.getSecondaryMuscleGroups()) {
				if (secondary != primary) {
					addSecondary(groupCounts, secondary, count);
					secondaryParents.add(secondary.parent());
				}
			}
			for (MuscleParent parent : secondaryParents) {
				addSecondary(parentCounts, parent, count);
			}
		}
		List<MuscleGroupStatsResponse.Group> groups = Arrays.stream(MuscleGroup.values())
			.map(group -> {
				long[] sums = groupCounts.getOrDefault(group, new long[3]);
				return new MuscleGroupStatsResponse.Group(group, sums[0], sums[2], sums[1]);
			})
			.toList();
		List<MuscleGroupStatsResponse.Parent> parents = Arrays.stream(MuscleParent.values())
			.map(parent -> {
				long[] sums = parentCounts.getOrDefault(parent, new long[3]);
				return new MuscleGroupStatsResponse.Parent(parent, sums[0], sums[2], sums[1]);
			})
			.toList();
		return new MuscleGroupStatsResponse(days, totalSets, groups, parents);
	}

	/** Sums are {@code [primary sets, primary to-failure sets, secondary sets]}. */
	private static <K> void addPrimary(Map<K, long[]> sums, K key, ExerciseSetCount count) {
		long[] entry = sums.computeIfAbsent(key, k -> new long[3]);
		entry[0] += count.sets();
		entry[1] += count.failureSets();
	}

	private static <K> void addSecondary(Map<K, long[]> sums, K key, ExerciseSetCount count) {
		sums.computeIfAbsent(key, k -> new long[3])[2] += count.sets();
	}

	private static int parseDays(String window) {
		try {
			int days = Integer.parseInt(window);
			if (ALLOWED_DAYS.contains(days)) {
				return days;
			}
		}
		catch (NumberFormatException ex) {
			// falls through to the invalid-window error below
		}
		throw new InvalidDashboardWindowException(ErrorCode.INVALID_DASHBOARD_WINDOW, "days must be 7, 30, 90 or all");
	}

	/** Totals over sessions with {@code from <= endedAt < to}. */
	private DashboardPeriodTotals totals(UUID userId, Instant from, Instant to) {
		List<WorkoutSession> sessions = sessionRepository.findEndedBetween(userId, from, to);
		long durationSeconds = sessions.stream()
			.mapToLong(session -> Duration.between(session.getStartedAt(), session.getEndedAt()).toSeconds())
			.sum();
		BigDecimal volume = setRepository.sumVolumeBetween(userId, from, to);
		return new DashboardPeriodTotals(sessions.size(), durationSeconds, volume);
	}

}
