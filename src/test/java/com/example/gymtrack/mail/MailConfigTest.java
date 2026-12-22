package com.example.gymtrack.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class MailConfigTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(MailConfig.class);

	@Test
	void defaultsToDisabled() {
		runner.run(context -> assertThat(context.getBean(Mailer.class)).isInstanceOf(DisabledMailer.class));
	}

	@Test
	void outboxKeepsMessagesInMemory() {
		runner.withPropertyValues("app.mail.mode=outbox").run(context -> {
			OutboxMailer mailer = context.getBean(OutboxMailer.class);
			MailMessage message = new MailMessage("someone@example.com", "subject", "text");
			mailer.send(message);
			assertThat(mailer.messages()).containsExactly(message);
		});
	}

	@Test
	void smtpStartsWithAllSettings() {
		runner.withPropertyValues(
			"app.mail.mode=smtp",
			"app.mail.username=sender@example.com",
			"app.mail.password=not-a-real-password",
			"app.frontend-url=https://app.example.com"
		).run(context -> assertThat(context.getBean(Mailer.class)).isInstanceOf(SmtpMailer.class));
	}

	@ParameterizedTest
	@ValueSource(strings = {"app.mail.username", "app.mail.password", "app.frontend-url"})
	void smtpRefusesToStartWhenASettingIsMissing(String missing) {
		runner.withPropertyValues(
			"app.mail.mode=smtp",
			"app.mail.username=sender@example.com",
			"app.mail.password=not-a-real-password",
			"app.frontend-url=https://app.example.com"
		).withPropertyValues(missing + "=").run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("APP_MAIL_MODE=smtp requires");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"disabled", "smtp"})
	void devOutboxDoesNotExistInOtherModesEvenWithTheLocalProfile(String mode) {
		runner.withUserConfiguration(DevOutboxController.class)
			.withInitializer(context -> context.getEnvironment().setActiveProfiles("local"))
			.withPropertyValues(
				"app.mail.mode=" + mode,
				"app.mail.username=sender@example.com",
				"app.mail.password=not-a-real-password",
				"app.frontend-url=https://app.example.com"
			).run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(DevOutboxController.class));
	}

	@Test
	void devOutboxDoesNotExistWithoutTheLocalProfile() {
		runner.withUserConfiguration(DevOutboxController.class)
			.withPropertyValues("app.mail.mode=outbox")
			.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(DevOutboxController.class));
	}

	@Test
	void devOutboxExistsWithTheLocalProfileInOutboxMode() {
		runner.withUserConfiguration(DevOutboxController.class)
			.withInitializer(context -> context.getEnvironment().setActiveProfiles("local"))
			.withPropertyValues("app.mail.mode=outbox")
			.run(context -> assertThat(context).hasSingleBean(DevOutboxController.class));
	}

	@Test
	void unknownModeRefusesToStart() {
		runner.withPropertyValues("app.mail.mode=smpt")
			.run(context -> assertThat(context).hasFailed());
	}

	@Test
	void smtpSenderRequiresStartTlsAndHasTimeouts() {
		JavaMailSenderImpl sender = SmtpMailer.createSender("smtp.example.com", 587, "user", "password");

		assertThat(sender.getJavaMailProperties())
			.containsEntry("mail.smtp.starttls.required", "true")
			.containsKeys("mail.smtp.connectiontimeout", "mail.smtp.timeout", "mail.smtp.writetimeout");
	}

}
