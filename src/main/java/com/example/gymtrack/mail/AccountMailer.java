package com.example.gymtrack.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends the account mails asynchronously. Called inside a transaction, the send is deferred until
 * that transaction has committed (and dropped if it rolls back). A failed send never reaches the caller.
 */
@Component
public class AccountMailer {

	private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

	private final Mailer mailer;
	private final TaskExecutor executor;
	private final AccountMailTemplates templates;

	public AccountMailer(
		Mailer mailer,
		@Qualifier("applicationTaskExecutor") TaskExecutor executor,
		@Value("${app.frontend-url:}") String frontendUrl
	) {
		this.mailer = mailer;
		this.executor = executor;
		this.templates = new AccountMailTemplates(frontendUrl);
	}

	public void sendPasswordReset(String to, String token, String lang) {
		sendAfterCommit(templates.passwordReset(to, token, lang));
	}

	public void sendEmailVerification(String to, String token, String lang) {
		sendAfterCommit(templates.emailVerification(to, token, lang));
	}

	private void sendAfterCommit(MailMessage message) {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					submit(message);
				}
			});
		} else {
			submit(message);
		}
	}

	private void submit(MailMessage message) {
		try {
			executor.execute(() -> {
				try {
					mailer.send(message);
				} catch (RuntimeException ex) {
					logFailure(message, ex);
				}
			});
		} catch (RuntimeException ex) {
			logFailure(message, ex);
		}
	}

	private static void logFailure(MailMessage message, RuntimeException ex) {
		// Exception types only: messages from the mail stack could echo the body, which holds the token.
		Throwable root = ex;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		log.error("Failed to send mail '{}': {} (root cause: {})",
			message.subject(), ex.getClass().getName(), root.getClass().getName());
	}

}
