package com.example.gymtrack.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class MailConfig {

	@Bean
	Mailer mailer(
		@Value("${app.mail.mode:disabled}") String mode,
		@Value("${app.mail.host:smtp.gmail.com}") String host,
		@Value("${app.mail.port:587}") int port,
		@Value("${app.mail.username:}") String username,
		@Value("${app.mail.password:}") String password,
		@Value("${app.frontend-url:}") String frontendUrl
	) {
		return switch (mode.trim().toLowerCase(Locale.ROOT)) {
			case "disabled" -> new DisabledMailer();
			case "outbox" -> new OutboxMailer();
			case "smtp" -> {
				requireSmtpSettings(username, password, frontendUrl);
				yield new SmtpMailer(SmtpMailer.createSender(host, port, username, password), username);
			}
			default -> throw new IllegalStateException(
				"APP_MAIL_MODE must be one of disabled, outbox, smtp but was '" + mode + "'");
		};
	}

	private static void requireSmtpSettings(String username, String password, String frontendUrl) {
		List<String> missing = new ArrayList<>();
		if (username.isBlank()) {
			missing.add("MAIL_USERNAME");
		}
		if (password.isBlank()) {
			missing.add("MAIL_PASSWORD");
		}
		if (frontendUrl.isBlank()) {
			missing.add("APP_FRONTEND_URL");
		}
		if (!missing.isEmpty()) {
			throw new IllegalStateException("APP_MAIL_MODE=smtp requires " + String.join(", ", missing));
		}
	}

}
