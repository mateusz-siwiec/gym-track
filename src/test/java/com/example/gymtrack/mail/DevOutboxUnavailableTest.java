package com.example.gymtrack.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.auth.JwtService;
import com.example.gymtrack.user.User;
import com.example.gymtrack.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Without the {@code local} profile the dev outbox must not exist at all, even in outbox mode:
 * neither the bean nor a permitAll rule for its path.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = {
	"JWT_SECRET=integration-test-signing-key-at-least-256-bits-long",
	"app.mail.mode=outbox"
})
class DevOutboxUnavailableTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ApplicationContext context;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JwtService jwtService;

	@Test
	void controllerIsNotRegistered() {
		assertThat(context.getBeansOfType(DevOutboxController.class)).isEmpty();
	}

	@Test
	void anonymousRequestIsNotPermitted() throws Exception {
		mockMvc.perform(get(DevOutboxController.PATH).param("email", "someone@example.com"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void authenticatedRequestFindsNoEndpoint() throws Exception {
		User user = userRepository.save(new User("dev-outbox-probe@example.com", "unused"));
		String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getTokenVersion());

		mockMvc.perform(get(DevOutboxController.PATH).param("email", "someone@example.com")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isNotFound());
	}

}
