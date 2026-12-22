package com.example.gymtrack.user;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.gymtrack.auth.JwtService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = "JWT_SECRET=integration-test-signing-key-at-least-256-bits-long")
class UserControllerMeTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtService jwtService;

	@Test
	void meWithValidTokenReturnsTheRegisteredUsersIdentity() throws Exception {
		User user = userRepository.save(new User("me-success@example.com", passwordEncoder.encode("password123")));
		String token = jwtService.generateToken(user.getId(), user.getEmail());

		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(user.getId().toString()))
			.andExpect(jsonPath("$.email").value("me-success@example.com"));
	}

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void meWithTokenFromAnOlderTokenVersionReturnsUnauthorized() throws Exception {
		User user = userRepository.save(new User("me-stale@example.com", passwordEncoder.encode("password123")));
		String staleToken = jwtService.generateToken(user.getId(), user.getEmail());
		jdbcTemplate.update("update users set token_version = 1 where id = ?", user.getId());

		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + staleToken))
			.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.generateToken(user.getId(), user.getEmail(), 1)))
			.andExpect(status().isOk());
	}

	@Test
	void meWithTokenOfADeletedUserReturnsUnauthorized() throws Exception {
		User user = userRepository.save(new User("me-deleted@example.com", passwordEncoder.encode("password123")));
		String token = jwtService.generateToken(user.getId(), user.getEmail());
		userRepository.deleteById(user.getId());

		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meWithTokenWithoutVersionClaimWorksOnlyAtVersionZero() throws Exception {
		User user = userRepository.save(new User("me-legacy@example.com", passwordEncoder.encode("password123")));
		String legacyToken = Jwts.builder()
			.subject(user.getId().toString())
			.claim("email", user.getEmail())
			.issuedAt(Date.from(Instant.now()))
			.expiration(Date.from(Instant.now().plusSeconds(300)))
			.signWith(Keys.hmacShaKeyFor(
				"integration-test-signing-key-at-least-256-bits-long".getBytes(StandardCharsets.UTF_8)))
			.compact();

		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken))
			.andExpect(status().isOk());

		jdbcTemplate.update("update users set token_version = 1 where id = ?", user.getId());

		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meWithNoAuthorizationHeaderReturnsUnauthorized() throws Exception {
		mockMvc.perform(get("/api/users/me"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meWithGarbageTokenReturnsUnauthorized() throws Exception {
		mockMvc.perform(get("/api/users/me")
				.header(HttpHeaders.AUTHORIZATION, "Bearer garbage"))
			.andExpect(status().isUnauthorized());
	}

}
