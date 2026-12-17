package com.example.gymtrack.user;

import java.util.UUID;
import com.example.gymtrack.mail.AccountMailer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordResetService {

	private final UserRepository userRepository;
	private final AuthTokenService authTokenService;
	private final AccountMailer accountMailer;
	private final PasswordEncoder passwordEncoder;

	public PasswordResetService(UserRepository userRepository, AuthTokenService authTokenService,
			AccountMailer accountMailer, PasswordEncoder passwordEncoder) {
		this.userRepository = userRepository;
		this.authTokenService = authTokenService;
		this.accountMailer = accountMailer;
		this.passwordEncoder = passwordEncoder;
	}

	/** Mails a reset link if the account exists and is under the rate limit; silent otherwise. */
	@Transactional
	public void requestReset(String email, String lang) {
		userRepository.findByEmail(email.toLowerCase()).ifPresent(user ->
			authTokenService.issue(user.getId(), AuthTokenPurpose.PASSWORD_RESET)
				.ifPresent(token -> accountMailer.sendPasswordReset(user.getEmail(), token, lang)));
	}

	/**
	 * Sets a new password in one transaction with the token's consumption. The link proves control
	 * of the mailbox, so the address becomes verified; all sessions and other links stop working.
	 */
	@Transactional
	public void resetPassword(String token, String password) {
		UUID userId = authTokenService.consume(token, AuthTokenPurpose.PASSWORD_RESET);
		userRepository.resetPassword(userId, passwordEncoder.encode(password));
		authTokenService.revokeAll(userId);
	}

}
