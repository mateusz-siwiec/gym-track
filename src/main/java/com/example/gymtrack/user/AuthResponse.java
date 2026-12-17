package com.example.gymtrack.user;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * Shared success response for register, login and verify-email: {token, id, email} when the caller
 * is logged in, {email, verificationRequired: true} for a registration that awaits confirmation.
 * Null fields are left out.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AuthResponse(String token, UUID id, String email, Boolean verificationRequired) {

	public AuthResponse(String token, UUID id, String email) {
		this(token, id, email, null);
	}

	static AuthResponse awaitingVerification(String email) {
		return new AuthResponse(null, null, email, true);
	}

}
