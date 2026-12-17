package com.example.gymtrack.user;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single place that issues and consumes the one-time tokens of every {@link AuthTokenPurpose}.
 * Both operations lock the user row before touching its token rows, which serialises them per
 * user and keeps the lock order identical (user, then tokens).
 */
@Service
public class AuthTokenService {

	private static final int TOKEN_BYTES = 32;
	private static final int MAX_PER_MINUTE = 1;
	private static final int MAX_PER_HOUR = 5;
	private static final int MAX_FAILED_ATTEMPTS = 5;

	private final AuthTokenRepository tokenRepository;
	private final UserRepository userRepository;
	private final Clock clock;
	private final SecureRandom random = new SecureRandom();

	public AuthTokenService(AuthTokenRepository tokenRepository, UserRepository userRepository, Clock clock) {
		this.tokenRepository = tokenRepository;
		this.userRepository = userRepository;
		this.clock = clock;
	}

	/**
	 * Issues a new token and revokes the previous ones of the same purpose.
	 *
	 * @return the raw token, or empty when the user does not exist or is over the rate limit
	 */
	@Transactional
	public Optional<String> issue(UUID userId, AuthTokenPurpose purpose) {
		if (userRepository.findWithLockById(userId).isEmpty()) {
			return Optional.empty();
		}

		// Read the clock only after the lock is held: waiting for it can take a while.
		Instant now = clock.instant();
		if (countSince(userId, purpose, now.minus(Duration.ofMinutes(1))) >= MAX_PER_MINUTE
			|| countSince(userId, purpose, now.minus(Duration.ofHours(1))) >= MAX_PER_HOUR) {
			return Optional.empty();
		}

		tokenRepository.revokeAllOfPurpose(userId, purpose, now);

		byte[] bytes = new byte[TOKEN_BYTES];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		tokenRepository.save(new AuthToken(userId, purpose, hash(token), now, now.plus(purpose.ttl())));
		return Optional.of(token);
	}

	/**
	 * Marks the token used and returns its owner. Must run in the caller's transaction, so that
	 * whatever the token authorises commits or rolls back together with its consumption.
	 *
	 * @throws InvalidOrExpiredTokenException if the token is unknown, used, revoked, expired or of another purpose
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public UUID consume(String token, AuthTokenPurpose purpose) {
		String hash = hash(token);
		UUID userId = tokenRepository.findUserIdByTokenHash(hash)
			.orElseThrow(InvalidOrExpiredTokenException::new);
		userRepository.findWithLockById(userId).orElseThrow(InvalidOrExpiredTokenException::new);

		if (tokenRepository.markUsed(hash, purpose, clock.instant()) == 0) {
			throw new InvalidOrExpiredTokenException();
		}
		return userId;
	}

	/**
	 * Like {@link #consume}, but the token is used up only if its owner passes {@code check}. A failed
	 * check is counted against the token, which is revoked after {@value #MAX_FAILED_ATTEMPTS} of them.
	 * The user row lock is held throughout, so parallel attempts cannot get past the counter.
	 *
	 * <p>The caller's transaction must commit on an empty result, or the failed attempt is lost.
	 *
	 * @return the owner as loaded under the lock, or empty when {@code check} failed
	 * @throws InvalidOrExpiredTokenException if the token is unknown, used, revoked, expired or of another purpose
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<User> consumeIf(String token, AuthTokenPurpose purpose, Predicate<User> check) {
		String hash = hash(token);
		UUID userId = tokenRepository.findUserIdByTokenHash(hash)
			.orElseThrow(InvalidOrExpiredTokenException::new);
		User user = userRepository.findWithLockById(userId).orElseThrow(InvalidOrExpiredTokenException::new);

		if (!tokenRepository.isUsable(hash, purpose, clock.instant())) {
			throw new InvalidOrExpiredTokenException();
		}
		if (!check.test(user)) {
			tokenRepository.incrementFailedAttempts(hash);
			tokenRepository.revokeIfFailedTooOften(hash, MAX_FAILED_ATTEMPTS, clock.instant());
			return Optional.empty();
		}
		if (tokenRepository.markUsed(hash, purpose, clock.instant()) == 0) {
			throw new InvalidOrExpiredTokenException();
		}
		return Optional.of(user);
	}

	/** Revokes every outstanding token of the user, whatever its purpose. */
	@Transactional
	public void revokeAll(UUID userId) {
		tokenRepository.revokeAll(userId, clock.instant());
	}

	private long countSince(UUID userId, AuthTokenPurpose purpose, Instant since) {
		return tokenRepository.countByUserIdAndPurposeAndCreatedAtAfter(userId, purpose, since);
	}

	static String hash(String token) {
		try {
			return HexFormat.of().formatHex(
				MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
