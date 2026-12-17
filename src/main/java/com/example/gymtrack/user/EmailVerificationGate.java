package com.example.gymtrack.user;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The {@code APP_AUTH_REQUIRE_EMAIL_VERIFICATION} switch: whether new accounts must confirm their
 * address before they can log in.
 */
@Component
public class EmailVerificationGate {

	private final boolean required;

	public EmailVerificationGate(
		@Value("${app.auth.require-email-verification:false}") boolean required,
		@Value("${app.mail.mode:disabled}") String mailMode
	) {
		if (required && "disabled".equalsIgnoreCase(mailMode.trim())) {
			throw new IllegalStateException("APP_AUTH_REQUIRE_EMAIL_VERIFICATION=true requires APP_MAIL_MODE "
				+ "other than disabled: nobody could receive the confirmation link");
		}
		this.required = required;
	}

	public boolean isRequired() {
		return required;
	}

}
