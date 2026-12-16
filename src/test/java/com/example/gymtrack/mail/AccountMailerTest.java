package com.example.gymtrack.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@ExtendWith(OutputCaptureExtension.class)
class AccountMailerTest {

	private final List<MailMessage> sent = new ArrayList<>();
	private final List<Runnable> queued = new ArrayList<>();
	private final TaskExecutor executor = queued::add;
	private final AccountMailer mailer = new AccountMailer(sent::add, executor, "https://app.example.com/");

	@AfterEach
	void clearSynchronization() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	@Test
	void sendsOnTheExecutorAndNotOnTheCallingThread() {
		mailer.sendPasswordReset("user@example.com", "abc", "en");

		assertThat(sent).isEmpty();
		queued.forEach(Runnable::run);
		assertThat(sent).hasSize(1);
	}

	@Test
	void waitsForTheTransactionToCommit() {
		TransactionSynchronizationManager.initSynchronization();

		mailer.sendPasswordReset("user@example.com", "abc", "en");
		assertThat(queued).isEmpty();

		TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
		assertThat(queued).hasSize(1);
	}

	@Test
	void linksCarryTheTokenInTheFragment() {
		mailer.sendPasswordReset("user@example.com", "abc", "en");
		mailer.sendEmailVerification("user@example.com", "def", "en");
		queued.forEach(Runnable::run);

		assertThat(sent.get(0).text()).contains("https://app.example.com/reset-password#token=abc");
		assertThat(sent.get(1).text()).contains("https://app.example.com/verify-email#token=def");
	}

	@Test
	void polishMails() {
		mailer.sendPasswordReset("user@example.com", "abc", "pl");
		mailer.sendEmailVerification("user@example.com", "def", "pl");
		queued.forEach(Runnable::run);

		assertThat(sent).allSatisfy(message -> assertThat(message.text()).contains("Jeśli to nie Ty, zignoruj"));
		assertThat(sent.get(0).subject()).contains("reset hasła");
		assertThat(sent.get(1).subject()).contains("potwierdź");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"en", "de", "xx"})
	void anyOtherLanguageIsEnglish(String lang) {
		mailer.sendPasswordReset("user@example.com", "abc", lang);
		mailer.sendEmailVerification("user@example.com", "def", lang);
		queued.forEach(Runnable::run);

		assertThat(sent).allSatisfy(message -> assertThat(message.text()).contains("If this wasn't you, ignore"));
	}

	@Test
	void failedSendIsLoggedWithoutTheToken(CapturedOutput output) {
		AccountMailer failing = new AccountMailer(message -> {
			throw new IllegalStateException("could not send: " + message.text());
		}, Runnable::run, "https://app.example.com");

		failing.sendPasswordReset("user@example.com", "very-secret-token", "en");

		assertThat(output).contains("Failed to send mail").doesNotContain("very-secret-token");
	}

}
