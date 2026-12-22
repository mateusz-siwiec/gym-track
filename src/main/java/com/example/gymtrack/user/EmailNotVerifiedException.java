package com.example.gymtrack.user;

/**
 * Thrown on login with the correct password for an account whose email address is not confirmed yet.
 */
public class EmailNotVerifiedException extends RuntimeException {

	public EmailNotVerifiedException() {
		super("The email address has not been verified");
	}

}
