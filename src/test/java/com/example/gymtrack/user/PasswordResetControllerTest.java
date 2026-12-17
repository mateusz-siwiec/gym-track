package com.example.gymtrack.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.auth.JwtService;
import com.example.gymtrack.mail.MailMessage;
import com.example.gymtrack.mail.Mailer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(PasswordResetControllerTest.ClockOverride.class)
@TestPropertySource(properties = {
	"JWT_SECRET=integration-test-signing-key-at-least-256-bits-long",
	"app.mail.mode=outbox",
	"app.frontend-url=http://frontend.test"
})
class PasswordResetControllerTest {

	private static final Instant START = Instant.parse("2026-06-01T12:00:00Z");
	private static final String OLD_PASSWORD = "old-password";
	private static final String NEW_PASSWORD = "new-password";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	static final class MutableClock extends Clock {

		private volatile Instant now = START;

		void set(Instant instant) {
			now = instant;
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockOverride {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock();
		}

	}

	@MockitoBean
	private Mailer mailer;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private AuthTokenService authTokenService;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtService jwtService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private User user;

	@BeforeEach
	void setUp() {
		clock.set(START);
		jdbcTemplate.update("delete from auth_tokens");
		user = newUser();
	}

	@Test
	void resetSetsTheNewPasswordVerifiesTheEmailAndInvalidatesOldSessions() throws Exception {
		jdbcTemplate.update("update users set email_verified = false where id = ?", user.getId());
		String oldJwt = jwtService.generateToken(user.getId(), user.getEmail(), 0);
		me(oldJwt).andExpect(status().isOk());

		reset(requestToken(), NEW_PASSWORD)
			.andExpect(status().isNoContent())
			.andExpect(content().string(""));

		me(oldJwt).andExpect(status().isUnauthorized());
		login(OLD_PASSWORD).andExpect(status().isUnauthorized());
		login(NEW_PASSWORD).andExpect(status().isOk());

		User updated = userRepository.findById(user.getId()).orElseThrow();
		assertThat(updated.isEmailVerified()).isTrue();
		assertThat(updated.getTokenVersion()).isEqualTo(1);
	}

	@Test
	void resetRevokesTheUsersTokensOfOtherPurposes() throws Exception {
		String verificationToken = issue(AuthTokenPurpose.EMAIL_VERIFICATION);

		reset(requestToken(), NEW_PASSWORD).andExpect(status().isNoContent());

		assertThat(jdbcTemplate.queryForObject(
			"select revoked_at is not null from auth_tokens where token_hash = ?",
			Boolean.class, AuthTokenService.hash(verificationToken))).isTrue();
	}

	@Test
	void onlyTheHashOfTheTokenIsStored() {
		String token = issue(AuthTokenPurpose.PASSWORD_RESET);

		assertThat(jdbcTemplate.queryForList("select token_hash from auth_tokens", String.class))
			.containsExactly(AuthTokenService.hash(token))
			.doesNotContain(token);
	}

	@Test
	void usedTokenIsRejected() throws Exception {
		String token = requestToken();
		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());

		expectInvalid(reset(token, "another-password"));
		login(NEW_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void unknownTokenIsRejected() throws Exception {
		expectInvalid(reset("no-such-token", NEW_PASSWORD));
	}

	@Test
	void resetTokenWorksJustBeforeOneHour() throws Exception {
		String token = requestToken();
		clock.set(START.plus(Duration.ofHours(1)).minusSeconds(1));

		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void resetTokenIsRejectedAfterOneHour() throws Exception {
		String token = requestToken();
		clock.set(START.plus(Duration.ofHours(1)).plusSeconds(1));

		expectInvalid(reset(token, NEW_PASSWORD));
		login(OLD_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void verificationTokenIsValidFor24Hours() {
		String token = issue(AuthTokenPurpose.EMAIL_VERIFICATION);
		clock.set(START.plus(Duration.ofHours(24)).plusSeconds(1));
		assertThat(canConsume(token, AuthTokenPurpose.EMAIL_VERIFICATION)).isFalse();

		clock.set(START.plus(Duration.ofHours(24)).minusSeconds(1));
		assertThat(canConsume(token, AuthTokenPurpose.EMAIL_VERIFICATION)).isTrue();
	}

	@Test
	void tokenReplacedByANewerOneIsRejected() throws Exception {
		String first = issue(AuthTokenPurpose.PASSWORD_RESET);
		clock.set(START.plus(Duration.ofMinutes(2)));
		String second = issue(AuthTokenPurpose.PASSWORD_RESET);

		expectInvalid(reset(first, NEW_PASSWORD));
		reset(second, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void tokenOfAnotherPurposeIsRejected() throws Exception {
		expectInvalid(reset(issue(AuthTokenPurpose.EMAIL_VERIFICATION), NEW_PASSWORD));
		login(OLD_PASSWORD).andExpect(status().isOk());
	}

	@Test
	void invalidPasswordIsRejectedWithoutUsingUpTheToken() throws Exception {
		String token = requestToken();

		reset(token, "short")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code", is("VALIDATION_FAILED")))
			.andExpect(jsonPath("$.field", is("password")));

		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void concurrentResetsWithTheSameTokenSucceedOnlyOnce() throws Exception {
		String token = issue(AuthTokenPurpose.PASSWORD_RESET);

		List<Integer> statuses = runTogether(4,
			() -> reset(token, NEW_PASSWORD).andReturn().getResponse().getStatus());

		assertThat(statuses).containsExactlyInAnyOrder(204, 400, 400, 400);
		assertThat(userRepository.findTokenVersionById(user.getId())).contains(1);
	}

	@Test
	void parallelIssuesDoNotPassTheRateLimit() throws Exception {
		List<Boolean> issued = runTogether(6,
			() -> authTokenService.issue(user.getId(), AuthTokenPurpose.PASSWORD_RESET).isPresent());

		assertThat(issued).containsOnlyOnce(true);
		assertThat(tokenCount()).isEqualTo(1);
	}

	@Test
	void secondMailWithinAMinuteIsNotSent() throws Exception {
		requestToken();

		clock.set(START.plusSeconds(59));
		forgot(user.getEmail()).andExpect(status().isAccepted()).andExpect(content().string(""));

		assertThat(tokenCount()).isEqualTo(1);
		verify(mailer, after(500).times(1)).send(any());

		clock.set(START.plusSeconds(61));
		forgot(user.getEmail()).andExpect(status().isAccepted());
		verify(mailer, timeout(2000).times(2)).send(any());
	}

	@Test
	void sixthMailWithinAnHourIsNotSent() throws Exception {
		for (int i = 0; i < 5; i++) {
			clock.set(START.plus(Duration.ofMinutes(2L * i)));
			forgot(user.getEmail()).andExpect(status().isAccepted());
			verify(mailer, timeout(2000).times(i + 1)).send(any());
		}

		clock.set(START.plus(Duration.ofMinutes(10)));
		forgot(user.getEmail()).andExpect(status().isAccepted()).andExpect(content().string(""));

		assertThat(tokenCount()).isEqualTo(5);
		verify(mailer, after(500).times(5)).send(any());

		clock.set(START.plus(Duration.ofMinutes(61)));
		forgot(user.getEmail()).andExpect(status().isAccepted());
		verify(mailer, timeout(2000).times(6)).send(any());
	}

	@Test
	void limitsAreCountedPerPurpose() {
		issue(AuthTokenPurpose.EMAIL_VERIFICATION);

		assertThat(authTokenService.issue(user.getId(), AuthTokenPurpose.PASSWORD_RESET)).isPresent();
	}

	@Test
	void unknownEmailGetsTheSameResponseAsAKnownOne() throws Exception {
		var known = forgot(user.getEmail()).andReturn().getResponse();
		verify(mailer, timeout(2000).times(1)).send(any());
		var unknown = forgot("nobody-" + UUID.randomUUID() + "@example.com").andReturn().getResponse();

		assertThat(known.getStatus()).isEqualTo(202);
		assertThat(unknown.getStatus()).isEqualTo(known.getStatus());
		assertThat(unknown.getContentAsString()).isEmpty();
		assertThat(known.getContentAsString()).isEmpty();
		verify(mailer, after(500).times(1)).send(any());
	}

	@Test
	void smtpFailureDoesNotChangeTheResponse() throws Exception {
		doThrow(new IllegalStateException("smtp is down")).when(mailer).send(any());

		forgot(user.getEmail()).andExpect(status().isAccepted()).andExpect(content().string(""));

		verify(mailer, timeout(2000)).send(any());
	}

	@Test
	void emailIsNormalizedLikeInLogin() throws Exception {
		forgot(user.getEmail().toUpperCase()).andExpect(status().isAccepted());

		verify(mailer, timeout(2000)).send(any());
	}

	@Test
	void malformedEmailIsAValidationError() throws Exception {
		forgot("not-an-email")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code", is("VALIDATION_FAILED")));
	}

	private User newUser() {
		return userRepository.save(
			new User("reset-" + UUID.randomUUID() + "@example.com", passwordEncoder.encode(OLD_PASSWORD)));
	}

	private String issue(AuthTokenPurpose purpose) {
		return authTokenService.issue(user.getId(), purpose).orElseThrow();
	}

	private boolean canConsume(String token, AuthTokenPurpose purpose) {
		try {
			transactionTemplate.execute(status -> authTokenService.consume(token, purpose));
			return true;
		} catch (InvalidOrExpiredTokenException ex) {
			return false;
		}
	}

	private int tokenCount() {
		return jdbcTemplate.queryForObject("select count(*) from auth_tokens", Integer.class);
	}

	/** Goes through the endpoint and reads the token out of the mail, as a user would. */
	private String requestToken() throws Exception {
		forgot(user.getEmail()).andExpect(status().isAccepted());
		ArgumentCaptor<MailMessage> message = ArgumentCaptor.forClass(MailMessage.class);
		verify(mailer, timeout(2000)).send(message.capture());
		assertThat(message.getValue().to()).isEqualTo(user.getEmail());
		Matcher matcher = Pattern.compile("http://frontend\\.test/reset-password#token=([A-Za-z0-9_-]{43})")
			.matcher(message.getValue().text());
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private ResultActions forgot(String email) throws Exception {
		return mockMvc.perform(post("/api/auth/forgot-password")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\"}"));
	}

	private ResultActions reset(String token, String password) throws Exception {
		return mockMvc.perform(post("/api/auth/reset-password")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions login(String password) throws Exception {
		return mockMvc.perform(post("/api/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + user.getEmail() + "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions me(String jwt) throws Exception {
		return mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt));
	}

	private void expectInvalid(ResultActions result) throws Exception {
		result.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code", is("INVALID_OR_EXPIRED_TOKEN")));
	}

	private <T> List<T> runTogether(int threads, Callable<T> task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<T>> futures = java.util.stream.IntStream.range(0, threads)
				.mapToObj(i -> pool.submit(() -> {
					start.await();
					return task.call();
				}))
				.toList();
			start.countDown();
			List<T> results = new java.util.ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get());
			}
			return results;
		} finally {
			pool.shutdownNow();
		}
	}

}
