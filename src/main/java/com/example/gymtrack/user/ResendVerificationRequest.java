package com.example.gymtrack.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record ResendVerificationRequest(

	@Email
	@NotBlank
	String email,

	String lang

) {
}
