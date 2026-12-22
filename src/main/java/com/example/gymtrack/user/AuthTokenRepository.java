package com.example.gymtrack.user;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthTokenRepository extends JpaRepository<AuthToken, UUID> {

	long countByUserIdAndPurposeAndCreatedAtAfter(UUID userId, AuthTokenPurpose purpose, Instant after);

	@Query("select t.userId from AuthToken t where t.tokenHash = :hash")
	Optional<UUID> findUserIdByTokenHash(@Param("hash") String hash);

	/** Marks the token used only if it is still usable; returns 0 otherwise. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update AuthToken t set t.usedAt = :now
		where t.tokenHash = :hash and t.purpose = :purpose
			and t.usedAt is null and t.revokedAt is null and t.expiresAt > :now""")
	int markUsed(@Param("hash") String hash, @Param("purpose") AuthTokenPurpose purpose, @Param("now") Instant now);

	/** Whether {@link #markUsed} would currently succeed. */
	@Query("""
		select count(t) > 0 from AuthToken t
		where t.tokenHash = :hash and t.purpose = :purpose
			and t.usedAt is null and t.revokedAt is null and t.expiresAt > :now""")
	boolean isUsable(@Param("hash") String hash, @Param("purpose") AuthTokenPurpose purpose, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update AuthToken t set t.failedAttempts = t.failedAttempts + 1 where t.tokenHash = :hash")
	int incrementFailedAttempts(@Param("hash") String hash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update AuthToken t set t.revokedAt = :now
		where t.tokenHash = :hash and t.failedAttempts >= :max and t.usedAt is null and t.revokedAt is null""")
	int revokeIfFailedTooOften(@Param("hash") String hash, @Param("max") int max, @Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update AuthToken t set t.revokedAt = :now
		where t.userId = :userId and t.purpose = :purpose and t.usedAt is null and t.revokedAt is null""")
	int revokeAllOfPurpose(@Param("userId") UUID userId, @Param("purpose") AuthTokenPurpose purpose,
			@Param("now") Instant now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update AuthToken t set t.revokedAt = :now
		where t.userId = :userId and t.usedAt is null and t.revokedAt is null""")
	int revokeAll(@Param("userId") UUID userId, @Param("now") Instant now);

}
