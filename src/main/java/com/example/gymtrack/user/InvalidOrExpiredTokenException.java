package com.example.gymtrack.user;

/**
 * Thrown when a mailed one-time token cannot be used. The message is the same for every cause.
 */
public class InvalidOrExpiredTokenException extends RuntimeException {

	public InvalidOrExpiredTokenException() {
		super("The link is invalid or has expired");
	}

}
