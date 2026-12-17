package com.example.gymtrack.mail;

/** Drops every message without logging it: the messages contain secret links. */
final class DisabledMailer implements Mailer {

	@Override
	public void send(MailMessage message) {
	}

}
