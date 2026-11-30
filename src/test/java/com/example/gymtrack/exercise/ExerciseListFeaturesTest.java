package com.example.gymtrack.exercise;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.auth.JwtService;
import com.example.gymtrack.user.User;
import com.example.gymtrack.user.UserRepository;
import com.example.gymtrack.workout.WorkoutSession;
import com.example.gymtrack.workout.WorkoutSessionRepository;
import com.example.gymtrack.workout.WorkoutSet;
import com.example.gymtrack.workout.WorkoutSetRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Custom-exercise cap, last-logged time on the list, and response compression. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = "JWT_SECRET=integration-test-signing-key-at-least-256-bits-long")
class ExerciseListFeaturesTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@LocalServerPort
	private int port;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private ExerciseRepository exerciseRepository;

	@Autowired
	private WorkoutSessionRepository sessionRepository;

	@Autowired
	private WorkoutSetRepository setRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtService jwtService;

	private User newUser() {
		return userRepository.save(new User("list-features-" + System.nanoTime() + "@example.com",
				passwordEncoder.encode("password123")));
	}

	private String bearer(User user) {
		return "Bearer " + jwtService.generateToken(user.getId(), user.getEmail());
	}

	private ResultActions create(String token, String name) throws Exception {
		return mockMvc.perform(post("/api/exercises").header(HttpHeaders.AUTHORIZATION, token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"" + name + "\",\"primaryMuscleGroup\":\"BICEPS\",\"secondaryMuscleGroups\":[]}"));
	}

	private UUID createdId(String token, String name) throws Exception {
		String json = create(token, name).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return UUID.fromString(JsonPath.read(json, "$.id"));
	}

	private void fillToCap(User user) {
		for (int i = 0; i < ExerciseService.MAX_CUSTOM_EXERCISES; i++) {
			exerciseRepository.save(new Exercise(user.getId(), "Cap " + i + " " + System.nanoTime(),
					MuscleGroup.BICEPS, Set.of()));
		}
	}

	@Test
	void hundredFirstCustomExerciseIsRejectedWithLimitReached() throws Exception {
		User owner = newUser();
		fillToCap(owner);

		create(bearer(owner), "One Too Many " + System.nanoTime()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code", is("EXERCISE_LIMIT_REACHED")));
	}

	@Test
	void capIsPerUserAndDeletingFreesASlot() throws Exception {
		User owner = newUser();
		User other = newUser();
		fillToCap(owner);

		create(bearer(other), "Other User " + System.nanoTime()).andExpect(status().isCreated());

		UUID victim = exerciseRepository.findByOwnerIdOrderByNameAsc(owner.getId()).get(0).getId();
		mockMvc.perform(delete("/api/exercises/" + victim).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
			.andExpect(status().isNoContent());
		create(bearer(owner), "Freed Slot " + System.nanoTime()).andExpect(status().isCreated());
		create(bearer(owner), "Full Again " + System.nanoTime()).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code", is("EXERCISE_LIMIT_REACHED")));
	}

	@Test
	void lastLoggedAtIsNewestSetPerExerciseForCallerOnlyAndNullWhenNeverLogged() throws Exception {
		User owner = newUser();
		User other = newUser();
		String token = bearer(owner);
		UUID logged = createdId(token, "Logged " + System.nanoTime());
		UUID unlogged = createdId(token, "Unlogged " + System.nanoTime());
		UUID inProgress = createdId(token, "In Progress " + System.nanoTime());

		WorkoutSession ended = new WorkoutSession(owner.getId());
		ended.end();
		ended = sessionRepository.save(ended);
		setRepository.save(new WorkoutSet(ended, logged, 8, new BigDecimal("20.0")));
		WorkoutSet newest = setRepository.save(new WorkoutSet(ended, logged, 8, new BigDecimal("22.5")));
		WorkoutSession active = sessionRepository.save(new WorkoutSession(owner.getId()));
		WorkoutSet activeSet = setRepository.save(new WorkoutSet(active, inProgress, 5, new BigDecimal("10.0")));
		// Another user's sets of a shared catalog exercise must not show up in the caller's list.
		UUID catalog = exerciseRepository.findAllByOrderByNameAsc().get(0).getId();
		WorkoutSession otherSession = sessionRepository.save(new WorkoutSession(other.getId()));
		setRepository.save(new WorkoutSet(otherSession, catalog, 5, new BigDecimal("10.0")));

		String json = mockMvc.perform(get("/api/exercises").header(HttpHeaders.AUTHORIZATION, token))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertNull(lastLoggedOf(json, catalog));
		assertNull(lastLoggedOf(json, unlogged));
		assertInstant(json, logged, newest.getLoggedAt());
		assertInstant(json, inProgress, activeSet.getLoggedAt());
	}

	@Test
	void updateReturnsTheCallersLastLoggedAtForThatExerciseOnly() throws Exception {
		User owner = newUser();
		String token = bearer(owner);
		String name = "Updated " + System.nanoTime();
		UUID id = createdId(token, name);
		UUID untouched = createdId(token, "Untouched " + System.nanoTime());

		WorkoutSession session = new WorkoutSession(owner.getId());
		session.end();
		session = sessionRepository.save(session);
		setRepository.save(new WorkoutSet(session, id, 8, new BigDecimal("20.0")));
		WorkoutSet newest = setRepository.save(new WorkoutSet(session, id, 8, new BigDecimal("22.5")));
		setRepository.save(new WorkoutSet(session, untouched, 5, new BigDecimal("10.0")));

		String json = mockMvc.perform(put("/api/exercises/" + id).header(HttpHeaders.AUTHORIZATION, token)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"" + name + "\",\"primaryMuscleGroup\":\"BICEPS\",\"secondaryMuscleGroups\":[]}"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();

		String lastLoggedAt = JsonPath.read(json, "$.lastLoggedAt");
		long nanosApart = java.time.Duration.between(newest.getLoggedAt(), Instant.parse(lastLoggedAt)).abs().toNanos();
		org.junit.jupiter.api.Assertions.assertTrue(nanosApart <= 1000, "lastLoggedAt differs by " + nanosApart + " ns");
	}

	private static void assertInstant(String json, UUID id, Instant expected) {
		// Postgres stores microseconds, so allow for its rounding.
		long nanosApart = java.time.Duration.between(expected, Instant.parse(lastLoggedOf(json, id))).abs().toNanos();
		org.junit.jupiter.api.Assertions.assertTrue(nanosApart <= 1000, "lastLoggedAt differs by " + nanosApart + " ns");
	}

	private static String lastLoggedOf(String json, UUID id) {
		List<String> values = JsonPath.read(json, "$[?(@.id == '" + id + "')].lastLoggedAt");
		assertEquals(1, values.size());
		return values.get(0);
	}

	@Test
	void exerciseListIsGzippedWhenClientAcceptsIt() throws Exception {
		User user = newUser();
		HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/exercises"))
			.header(HttpHeaders.AUTHORIZATION, bearer(user))
			.header(HttpHeaders.ACCEPT_ENCODING, "gzip")
			.build();

		HttpResponse<byte[]> response = HttpClient.newHttpClient()
			.send(request, HttpResponse.BodyHandlers.ofByteArray());

		assertEquals(200, response.statusCode());
		assertEquals("gzip", response.headers().firstValue(HttpHeaders.CONTENT_ENCODING).orElse(null));
	}

}
