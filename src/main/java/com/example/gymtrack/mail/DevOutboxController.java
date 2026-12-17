package com.example.gymtrack.mail;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets the end-to-end tests read the links that would have been mailed. It hands out live
 * verification and reset links without authentication, so it exists only with the {@code local}
 * profile and {@code APP_MAIL_MODE=outbox}; {@code SecurityConfig} opens the path only when this
 * bean is present.
 */
@RestController
@Profile("local")
@ConditionalOnProperty(name = "app.mail.mode", havingValue = "outbox")
public class DevOutboxController {

	public static final String PATH = "/api/dev/outbox";

	private final OutboxMailer outbox;

	DevOutboxController(Mailer mailer) {
		this.outbox = (OutboxMailer) mailer;
	}

	/** Messages sent to {@code email}, oldest first. */
	@GetMapping(PATH)
	public List<OutboxEntry> messages(@RequestParam String email) {
		return outbox.messages().stream()
			.filter(message -> message.to().equalsIgnoreCase(email))
			.map(message -> new OutboxEntry(message.subject(), message.text()))
			.toList();
	}

	public record OutboxEntry(String subject, String text) {
	}

}
