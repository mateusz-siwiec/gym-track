package com.example.gymtrack.mail;

/** Subjects and bodies of the account mails, in Polish ({@code pl}) or English (anything else). */
final class AccountMailTemplates {

	private final String frontendUrl;

	AccountMailTemplates(String frontendUrl) {
		this.frontendUrl = frontendUrl.replaceAll("/+$", "");
	}

	MailMessage passwordReset(String to, String token, String lang) {
		// The token goes in the fragment, which browsers send neither to servers nor in Referer.
		String link = frontendUrl + "/reset-password#token=" + token;
		if (isPolish(lang)) {
			return new MailMessage(to, "GymTrack: reset hasła", """
				Cześć,

				aby ustawić nowe hasło w GymTrack, otwórz link:
				%s

				Link jest ważny przez 1 godzinę i działa tylko raz.
				Jeśli to nie Ty, zignoruj tę wiadomość.
				""".formatted(link));
		}
		return new MailMessage(to, "GymTrack: password reset", """
			Hi,

			to set a new GymTrack password, open this link:
			%s

			The link is valid for 1 hour and works only once.
			If this wasn't you, ignore this message.
			""".formatted(link));
	}

	MailMessage emailVerification(String to, String token, String lang) {
		String link = frontendUrl + "/verify-email#token=" + token;
		if (isPolish(lang)) {
			return new MailMessage(to, "GymTrack: potwierdź adres e-mail", """
				Cześć,

				aby potwierdzić adres e-mail w GymTrack, otwórz link:
				%s

				Link jest ważny przez 24 godziny.
				Jeśli to nie Ty, zignoruj tę wiadomość.
				""".formatted(link));
		}
		return new MailMessage(to, "GymTrack: confirm your email address", """
			Hi,

			to confirm your email address for GymTrack, open this link:
			%s

			The link is valid for 24 hours.
			If this wasn't you, ignore this message.
			""".formatted(link));
	}

	private static boolean isPolish(String lang) {
		return "pl".equals(lang);
	}

}
