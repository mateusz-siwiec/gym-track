package com.example.gymtrack.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * A 401 is produced by the security filter chain, before Spring MVC. The SPA is on another origin, so
 * without CORS headers the browser hides the status from it and it cannot tell that its session ended.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = "JWT_SECRET=integration-test-signing-key-at-least-256-bits-long")
class CorsOnUnauthorizedTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Test
	void unauthorizedResponseIsReadableByAnAllowedOrigin() throws Exception {
		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.ORIGIN, "http://localhost:5173")
				.header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
			.andExpect(status().isUnauthorized())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
	}

	@Test
	void otherOriginsGetNoAccess() throws Exception {
		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.ORIGIN, "https://evil.example")
				.header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

}
