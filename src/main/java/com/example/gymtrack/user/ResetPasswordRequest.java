package com.example.gymtrack.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(

	@NotBlank
	String token,

	@Size(min = 8, max = 72)
	@NotBlank
	String password

) {
}
