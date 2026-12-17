package com.example.gymtrack.mail;

/** Transport for outgoing mail; the implementation is chosen by {@code APP_MAIL_MODE}. Blocking. */
public interface Mailer {

	void send(MailMessage message);

}
