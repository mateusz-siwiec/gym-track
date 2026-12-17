package com.example.gymtrack.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Runs the migrations up to V21, inserts users, then migrates to the latest version. Deliberately plain Flyway
 * (no Spring context) so nothing auto-migrates before the data is in place.
 */
@Testcontainers
class EmailVerificationMigrationTest {

	@Container
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void existingUsersAreVerifiedAtTokenVersionZeroWithUnchangedPasswords() {
		DataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").target("21").load().migrate();
		JdbcTemplate jdbc = new JdbcTemplate(dataSource);

		UUID oldUser = user(jdbc, "old@example.com", "hash-old", OffsetDateTime.now().minusYears(1));
		UUID recentUser = user(jdbc, "recent@example.com", "hash-recent", OffsetDateTime.now());
		UUID undatedUser = user(jdbc, "undated@example.com", "hash-undated", null);

		Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();

		assertSurvived(jdbc, oldUser, "hash-old");
		assertSurvived(jdbc, recentUser, "hash-recent");
		assertSurvived(jdbc, undatedUser, "hash-undated");
	}

	private static UUID user(JdbcTemplate jdbc, String email, String passwordHash, OffsetDateTime createdAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("insert into users (id, email, password_hash, created_at) values (?, ?, ?, ?)", id, email,
				passwordHash, createdAt);
		return id;
	}

	private static void assertSurvived(JdbcTemplate jdbc, UUID id, String passwordHash) {
		Map<String, Object> row = jdbc.queryForMap(
				"select email_verified, token_version, password_hash from users where id = ?", id);
		assertThat(row.get("email_verified")).isEqualTo(true);
		assertThat(row.get("token_version")).isEqualTo(0);
		assertThat(row.get("password_hash")).isEqualTo(passwordHash);
	}

}
