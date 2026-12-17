package com.example.gymtrack.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EmailVerificationGateTest {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withBean(EmailVerificationGate.class);

	@Test
	void offByDefault() {
		runner.run(context -> assertThat(context.getBean(EmailVerificationGate.class).isRequired()).isFalse());
	}

	@Test
	void refusesToStartWhenOnWithTheDefaultMailMode() {
		runner.withPropertyValues("app.auth.require-email-verification=true").run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause()
				.hasMessageContaining("APP_AUTH_REQUIRE_EMAIL_VERIFICATION=true requires APP_MAIL_MODE");
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"disabled", " DISABLED "})
	void refusesToStartWhenOnWithMailDisabled(String mode) {
		runner.withPropertyValues("app.auth.require-email-verification=true", "app.mail.mode=" + mode)
			.run(context -> assertThat(context).hasFailed());
	}

	@ParameterizedTest
	@ValueSource(strings = {"outbox", "smtp"})
	void startsWhenOnWithMailEnabled(String mode) {
		runner.withPropertyValues("app.auth.require-email-verification=true", "app.mail.mode=" + mode)
			.run(context -> assertThat(context.getBean(EmailVerificationGate.class).isRequired()).isTrue());
	}

}
