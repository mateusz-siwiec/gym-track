package com.example.gymtrack.user;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, UUID> {

	Optional<User> findByEmail(String email);

	@Query("select u.tokenVersion from User u where u.id = :id")
	Optional<Integer> findTokenVersionById(@Param("id") UUID id);

	@Query("select u.id from User u where u.email = :email and u.emailVerified = false")
	Optional<UUID> findUnverifiedIdByEmail(@Param("email") String email);

	/** Marks the email verified, touching no other column. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update User u set u.emailVerified = true where u.id = :id")
	int markEmailVerified(@Param("id") UUID id);

	/** Loads the user while locking its row until the end of the transaction. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from User u where u.id = :id")
	Optional<User> findWithLockById(@Param("id") UUID id);

	/** Sets a new password, marks the email verified and bumps the session version, touching no other column. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update User u set u.passwordHash = :passwordHash, u.emailVerified = true, "
		+ "u.tokenVersion = u.tokenVersion + 1 where u.id = :id")
	int resetPassword(@Param("id") UUID id, @Param("passwordHash") String passwordHash);

	/** Updates only the weekly goal column, so it cannot overwrite concurrent changes to other columns. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update User u set u.weeklyGoal = :goal where u.id = :id")
	int updateWeeklyGoal(@Param("id") UUID id, @Param("goal") Integer goal);

	/** Updates only the target weight column, so it cannot overwrite concurrent changes to other columns. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update User u set u.targetWeightKg = :target where u.id = :id")
	int updateTargetWeight(@Param("id") UUID id, @Param("target") BigDecimal target);

}
