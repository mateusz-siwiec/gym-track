package com.example.gymtrack.mail;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the most recent messages in memory and logs them, links included. For local development
 * and tests only.
 */
public final class OutboxMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger(OutboxMailer.class);
	private static final int CAPACITY = 100;

	private final Deque<MailMessage> messages = new ArrayDeque<>();

	@Override
	public synchronized void send(MailMessage message) {
		if (messages.size() == CAPACITY) {
			messages.removeFirst();
		}
		messages.addLast(message);
		log.info("Outbox mail to {}\nSubject: {}\n{}", message.to(), message.subject(), message.text());
	}

	/** Oldest first. */
	public synchronized List<MailMessage> messages() {
		return List.copyOf(messages);
	}

}
