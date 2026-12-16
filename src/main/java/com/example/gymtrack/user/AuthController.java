package com.example.gymtrack.user;

import com.example.gymtrack.auth.JwtService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;

	private final PasswordResetService passwordResetService;
	private final EmailVerificationService emailVerificationService;
	private final EmailVerificationGate emailVerificationGate;

	public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
			PasswordResetService passwordResetService, EmailVerificationService emailVerificationService,
			EmailVerificationGate emailVerificationGate) {
		this.emailVerificationService = emailVerificationService;
		this.emailVerificationGate = emailVerificationGate;
		this.passwordResetService = passwordResetService;
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
	}

	@PostMapping("/api/auth/register")
	public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
		String normalizedEmail = request.email().toLowerCase();

		if (userRepository.findByEmail(normalizedEmail).isPresent()) {
			throw new EmailAlreadyExistsException(normalizedEmail);
		}

		String passwordHash = passwordEncoder.encode(request.password());

		if (emailVerificationGate.isRequired()) {
			emailVerificationService.register(normalizedEmail, passwordHash, request.lang());
			return ResponseEntity.status(HttpStatus.CREATED)
				.body(AuthResponse.awaitingVerification(normalizedEmail));
		}

		User user = userRepository.save(new User(normalizedEmail, passwordHash));
		String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getTokenVersion());

		return ResponseEntity.status(HttpStatus.CREATED)
			.body(new AuthResponse(token, user.getId(), user.getEmail()));
	}

	@PostMapping("/api/auth/login")
	public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
		String normalizedEmail = request.email().toLowerCase();

		User user = userRepository.findByEmail(normalizedEmail)
			.orElseThrow(InvalidCredentialsException::new);

		if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw new InvalidCredentialsException();
		}

		// Only after the password check, so the response does not reveal the state of somebody else's account.
		if (emailVerificationGate.isRequired() && !user.isEmailVerified()) {
			throw new EmailNotVerifiedException();
		}

		String token = jwtService.generateToken(user.getId(), user.getEmail(), user.getTokenVersion());

		return ResponseEntity.ok(new AuthResponse(token, user.getId(), user.getEmail()));
	}

	@PostMapping("/api/auth/verify-email")
	public ResponseEntity<AuthResponse> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
		// Thrown here, outside the service's transaction, so that the failed attempt stays committed.
		return ResponseEntity.ok(emailVerificationService.verify(request.token(), request.password())
			.orElseThrow(InvalidCredentialsException::new));
	}

	/** Always 202 for a valid request, so the response does not reveal whether the account exists or is verified. */
	@PostMapping("/api/auth/resend-verification")
	public ResponseEntity<Void> resendVerification(@Valid @RequestBody ResendVerificationRequest request) {
		emailVerificationService.resend(request.email(), request.lang());
		return ResponseEntity.accepted().build();
	}

	/** Always 202 for a valid request, so the response does not reveal whether the account exists. */
	@PostMapping("/api/auth/forgot-password")
	public ResponseEntity<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
		passwordResetService.requestReset(request.email(), request.lang());
		return ResponseEntity.accepted().build();
	}

	@PostMapping("/api/auth/reset-password")
	public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
		passwordResetService.resetPassword(request.token(), request.password());
		return ResponseEntity.noContent().build();
	}

}
