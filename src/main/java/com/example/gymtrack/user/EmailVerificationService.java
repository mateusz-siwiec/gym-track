package com.example.gymtrack.user;

import com.example.gymtrack.auth.JwtService;
import com.example.gymtrack.mail.AccountMailer;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailVerificationService {

	private final UserRepository userRepository;
	private final AuthTokenService authTokenService;
	private final AccountMailer accountMailer;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;

	public EmailVerificationService(UserRepository userRepository, AuthTokenService authTokenService,
			AccountMailer accountMailer, PasswordEncoder passwordEncoder, JwtService jwtService) {
		this.userRepository = userRepository;
		this.authTokenService = authTokenService;
		this.accountMailer = accountMailer;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
	}

	/**
	 * Creates an unverified account together with its first verification token. The mail goes out
	 * only after the commit, so a failed send leaves the account in place.
	 */
	@Transactional
	public void register(String email, String passwordHash, String lang) {
		User user = userRepository.save(User.unverified(email, passwordHash));
		sendLink(user.getId(), user.getEmail(), lang);
	}

	/** Mails a new link if the account exists, is unverified and is under the rate limit; silent otherwise. */
	@Transactional
	public void resend(String email, String lang) {
		String normalizedEmail = email.toLowerCase();
		userRepository.findUnverifiedIdByEmail(normalizedEmail)
			.ifPresent(userId -> sendLink(userId, normalizedEmail, lang));
	}

	/**
	 * Confirms the address for somebody who has both the link and the password, in one transaction
	 * with the token's consumption.
	 *
	 * <p>A wrong password is reported as an empty result and not as an exception: the transaction
	 * has to commit, otherwise the failed attempt would not be counted.
	 *
	 * @return the logged-in response, or empty when the password is wrong
	 * @throws InvalidOrExpiredTokenException if the token cannot be used
	 */
	@Transactional
	public Optional<AuthResponse> verify(String token, String password) {
		return authTokenService
			.consumeIf(token, AuthTokenPurpose.EMAIL_VERIFICATION,
				user -> passwordEncoder.matches(password, user.getPasswordHash()))
			.map(user -> {
				userRepository.markEmailVerified(user.getId());
				return new AuthResponse(
					jwtService.generateToken(user.getId(), user.getEmail(), user.getTokenVersion()),
					user.getId(), user.getEmail());
			});
	}

	private void sendLink(UUID userId, String email, String lang) {
		authTokenService.issue(userId, AuthTokenPurpose.EMAIL_VERIFICATION)
			.ifPresent(token -> accountMailer.sendEmailVerification(email, token, lang));
	}

}
