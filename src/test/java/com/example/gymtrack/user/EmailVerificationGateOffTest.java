package com.example.gymtrack.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.mail.Mailer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = {
	"JWT_SECRET=integration-test-signing-key-at-least-256-bits-long",
	"app.auth.require-email-verification=false",
	"app.mail.mode=outbox",
	"app.frontend-url=http://frontend.test"
})
class EmailVerificationGateOffTest {

	private static final String PASSWORD = "password123";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@MockitoBean
	private Mailer mailer;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Test
	void registerLogsInImmediatelyCreatesAVerifiedAccountAndSendsNoMail() throws Exception {
		String email = email();

		call("/api/auth/register", email)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.token").isNotEmpty())
			.andExpect(jsonPath("$.id").exists())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.verificationRequired").doesNotExist());

		assertThat(userRepository.findByEmail(email).orElseThrow().isEmailVerified()).isTrue();
		verify(mailer, after(500).never()).send(any());
	}

	@Test
	void loginDoesNotCheckVerification() throws Exception {
		String email = email();
		userRepository.save(User.unverified(email, passwordEncoder.encode(PASSWORD)));

		call("/api/auth/login", email)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token").isNotEmpty())
			.andExpect(jsonPath("$.verificationRequired").doesNotExist());
	}

	private ResultActions call(String path, String email) throws Exception {
		return mockMvc.perform(post(path)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"));
	}

	private static String email() {
		return "gate-off-" + UUID.randomUUID() + "@example.com";
	}

}
