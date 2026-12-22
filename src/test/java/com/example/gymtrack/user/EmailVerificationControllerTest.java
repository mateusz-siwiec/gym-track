package com.example.gymtrack.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.mail.MailMessage;
import com.example.gymtrack.mail.Mailer;
import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Registration, login, verify-email and resend-verification with the verification gate switched on. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Import(PasswordResetControllerTest.ClockOverride.class)
@TestPropertySource(properties = {
	"JWT_SECRET=integration-test-signing-key-at-least-256-bits-long",
	"app.auth.require-email-verification=true",
	"app.mail.mode=outbox",
	"app.frontend-url=http://frontend.test"
})
class EmailVerificationControllerTest {

	private static final Instant START = Instant.parse("2026-06-01T12:00:00Z");
	private static final String PASSWORD = "password123";
	private static final String WRONG_PASSWORD = "not-the-password";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@MockitoBean
	private Mailer mailer;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private PasswordResetControllerTest.MutableClock clock;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private String email;

	@BeforeEach
	void setUp() {
		clock.set(START);
		jdbcTemplate.update("delete from auth_tokens");
		email = "verify-" + UUID.randomUUID() + "@example.com";
	}

	@Test
	void registerReturnsNoTokenAndCreatesAnUnverifiedAccount() throws Exception {
		String body = register().andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

		assertThat(JsonPath.<Map<String, Object>>read(body, "$"))
			.containsExactlyInAnyOrderEntriesOf(Map.of("email", email, "verificationRequired", true));
		assertThat(isVerified()).isFalse();
		verify(mailer, timeout(2000)).send(any());
	}

	@Test
	void registrationMailUsesTheRequestedLanguage() throws Exception {
		postJson("/api/auth/register",
			"{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"lang\":\"pl\"}")
			.andExpect(status().isCreated());

		ArgumentCaptor<MailMessage> message = ArgumentCaptor.forClass(MailMessage.class);
		verify(mailer, timeout(2000)).send(message.capture());
		assertThat(message.getValue().subject()).contains("potwierdź");
	}

	@Test
	void mailFailureDoesNotUndoTheAccount() throws Exception {
		doThrow(new IllegalStateException("smtp is down")).when(mailer).send(any());

		register().andExpect(status().isCreated());

		verify(mailer, timeout(2000)).send(any());
		assertThat(isVerified()).isFalse();
	}

	@Test
	void loginWithTheCorrectPasswordIsForbiddenBeforeVerification() throws Exception {
		registerAndGetToken();

		login(PASSWORD)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code", is("EMAIL_NOT_VERIFIED")))
			.andExpect(jsonPath("$.token").doesNotExist());
	}

	@Test
	void loginWithAWrongPasswordStaysUnauthorizedBeforeVerification() throws Exception {
		registerAndGetToken();

		login(WRONG_PASSWORD)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code", is("INVALID_CREDENTIALS")));
	}

	@Test
	void verifyWithTheCorrectPasswordReturnsAWorkingJwt() throws Exception {
		String token = registerAndGetToken();

		String body = verifyEmail(token, PASSWORD)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").exists())
			.andExpect(jsonPath("$.email", is(email)))
			.andExpect(jsonPath("$.verificationRequired").doesNotExist())
			.andReturn().getResponse().getContentAsString();

		String jwt = JsonPath.read(body, "$.token");
		mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt))
			.andExpect(status().isOk());
		assertThat(isVerified()).isTrue();
		login(PASSWORD).andExpect(status().isOk());
	}

	@Test
	void usedTokenIsRejected() throws Exception {
		String token = registerAndGetToken();
		verifyEmail(token, PASSWORD).andExpect(status().isOk());

		expectInvalid(verifyEmail(token, PASSWORD));
	}

	@Test
	void unknownTokenIsRejected() throws Exception {
		expectInvalid(verifyEmail("no-such-token", PASSWORD));
	}

	@Test
	void resetTokenCannotVerifyTheEmail() throws Exception {
		registerAndGetToken();

		expectInvalid(verifyEmail(requestResetToken(), PASSWORD));
		assertThat(isVerified()).isFalse();
	}

	@Test
	void wrongPasswordDoesNotVerifyAndIsCounted() throws Exception {
		String token = registerAndGetToken();

		verifyEmail(token, WRONG_PASSWORD)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code", is("INVALID_CREDENTIALS")))
			.andExpect(jsonPath("$.token").doesNotExist());

		assertThat(isVerified()).isFalse();
		assertThat(failedAttempts(token)).isEqualTo(1);
	}

	@Test
	void tokenStillWorksAfterFourWrongPasswords() throws Exception {
		String token = registerAndGetToken();
		for (int i = 0; i < 4; i++) {
			verifyEmail(token, WRONG_PASSWORD).andExpect(status().isUnauthorized());
		}

		verifyEmail(token, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void tokenIsDeadAfterFiveWrongPasswords() throws Exception {
		String token = registerAndGetToken();
		for (int i = 0; i < 5; i++) {
			verifyEmail(token, WRONG_PASSWORD).andExpect(status().isUnauthorized());
		}

		expectInvalid(verifyEmail(token, PASSWORD));
		assertThat(isVerified()).isFalse();
		assertThat(failedAttempts(token)).isEqualTo(5);
	}

	@Test
	void parallelGuessesCannotGetPastTheCounter() throws Exception {
		String token = registerAndGetToken();

		List<Integer> statuses = runTogether(8,
			() -> verifyEmail(token, WRONG_PASSWORD).andReturn().getResponse().getStatus());

		assertThat(statuses).containsExactlyInAnyOrder(401, 401, 401, 401, 401, 400, 400, 400);
		assertThat(failedAttempts(token)).isEqualTo(5);
	}

	@Test
	void concurrentConfirmationsWithTheSameTokenSucceedOnlyOnce() throws Exception {
		String token = registerAndGetToken();

		List<Integer> statuses = runTogether(4,
			() -> verifyEmail(token, PASSWORD).andReturn().getResponse().getStatus());

		assertThat(statuses).containsExactlyInAnyOrder(200, 400, 400, 400);
	}

	@Test
	void linkWorksJustBefore24Hours() throws Exception {
		String token = registerAndGetToken();
		clock.set(START.plus(Duration.ofHours(24)).minusSeconds(1));

		verifyEmail(token, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void linkExpiresAfter24Hours() throws Exception {
		String token = registerAndGetToken();
		clock.set(START.plus(Duration.ofHours(24)).plusSeconds(1));

		expectInvalid(verifyEmail(token, PASSWORD));
		assertThat(isVerified()).isFalse();
	}

	@Test
	void registrationMailCountsTowardsTheResendLimit() throws Exception {
		registerAndGetToken();

		clock.set(START.plusSeconds(59));
		resend(email).andExpect(status().isAccepted());
		verify(mailer, after(500).never()).send(any());

		clock.set(START.plusSeconds(61));
		resend(email).andExpect(status().isAccepted());
		verify(mailer, timeout(2000)).send(any());
	}

	@Test
	void sixthVerificationMailWithinAnHourIsNotSent() throws Exception {
		registerAndGetToken();
		for (int i = 1; i < 5; i++) {
			clock.set(START.plus(Duration.ofMinutes(2L * i)));
			resend(email).andExpect(status().isAccepted());
			verify(mailer, timeout(2000).times(i)).send(any());
		}

		clock.set(START.plus(Duration.ofMinutes(10)));
		resend(email).andExpect(status().isAccepted());
		verify(mailer, after(500).times(4)).send(any());
	}

	@Test
	void resentLinkReplacesThePreviousOne() throws Exception {
		String first = registerAndGetToken();
		clock.set(START.plus(Duration.ofMinutes(2)));
		resend(email.toUpperCase()).andExpect(status().isAccepted());
		String second = capturedToken("verify-email");

		expectInvalid(verifyEmail(first, PASSWORD));
		verifyEmail(second, PASSWORD).andExpect(status().isOk());
	}

	@Test
	void resendRespondsIdenticallyForUnknownVerifiedAndUnverifiedAddresses() throws Exception {
		registerAndGetToken();
		String verifiedEmail = "verified-" + UUID.randomUUID() + "@example.com";
		userRepository.save(new User(verifiedEmail, "unused-hash"));
		clock.set(START.plus(Duration.ofMinutes(2)));

		for (String address : List.of("nobody-" + UUID.randomUUID() + "@example.com", verifiedEmail)) {
			resend(address).andExpect(status().isAccepted()).andExpect(content().string(""));
		}
		verify(mailer, after(500).never()).send(any());

		resend(email).andExpect(status().isAccepted()).andExpect(content().string(""));
		ArgumentCaptor<MailMessage> message = ArgumentCaptor.forClass(MailMessage.class);
		verify(mailer, timeout(2000)).send(message.capture());
		assertThat(message.getValue().to()).isEqualTo(email);
	}

	@Test
	void unverifiedAccountIsVerifiedByAPasswordResetAndCanLogIn() throws Exception {
		String verificationToken = registerAndGetToken();

		postJson("/api/auth/reset-password",
			"{\"token\":\"" + requestResetToken() + "\",\"password\":\"new-password\"}")
			.andExpect(status().isNoContent());

		assertThat(isVerified()).isTrue();
		login("new-password").andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
		expectInvalid(verifyEmail(verificationToken, "new-password"));
	}

	private boolean isVerified() {
		return userRepository.findByEmail(email).orElseThrow().isEmailVerified();
	}

	private int failedAttempts(String token) {
		return jdbcTemplate.queryForObject("select failed_attempts from auth_tokens where token_hash = ?",
			Integer.class, AuthTokenService.hash(token));
	}

	/** Registers, reads the token out of the mail and forgets that mail, so tests count only later ones. */
	private String registerAndGetToken() throws Exception {
		register().andExpect(status().isCreated());
		return capturedToken("verify-email");
	}

	private String requestResetToken() throws Exception {
		postJson("/api/auth/forgot-password", "{\"email\":\"" + email + "\"}").andExpect(status().isAccepted());
		return capturedToken("reset-password");
	}

	private String capturedToken(String page) {
		ArgumentCaptor<MailMessage> message = ArgumentCaptor.forClass(MailMessage.class);
		verify(mailer, timeout(2000)).send(message.capture());
		clearInvocations(mailer);
		assertThat(message.getValue().to()).isEqualTo(email);
		Matcher matcher = Pattern.compile("http://frontend\\.test/" + page + "#token=([A-Za-z0-9_-]{43})")
			.matcher(message.getValue().text());
		assertThat(matcher.find()).isTrue();
		return matcher.group(1);
	}

	private ResultActions register() throws Exception {
		return postJson("/api/auth/register", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
	}

	private ResultActions login(String password) throws Exception {
		return postJson("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

	private ResultActions verifyEmail(String token, String password) throws Exception {
		return postJson("/api/auth/verify-email", "{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}");
	}

	private ResultActions resend(String address) throws Exception {
		return postJson("/api/auth/resend-verification", "{\"email\":\"" + address + "\"}");
	}

	private ResultActions postJson(String path, String json) throws Exception {
		return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private void expectInvalid(ResultActions result) throws Exception {
		result.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code", is("INVALID_OR_EXPIRED_TOKEN")));
	}

	private <T> List<T> runTogether(int threads, Callable<T> task) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		CountDownLatch start = new CountDownLatch(1);
		try {
			List<Future<T>> futures = IntStream.range(0, threads)
				.mapToObj(i -> pool.submit(() -> {
					start.await();
					return task.call();
				}))
				.toList();
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get());
			}
			return results;
		} finally {
			pool.shutdownNow();
		}
	}

}
