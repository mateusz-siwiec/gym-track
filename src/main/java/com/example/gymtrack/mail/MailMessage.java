package com.example.gymtrack.mail;

/** A plain-text message. The text usually contains a secret link, so {@link #toString()} leaves it out. */
public record MailMessage(String to, String subject, String text) {

	@Override
	public String toString() {
		return "MailMessage[subject=" + subject + "]";
	}

}
