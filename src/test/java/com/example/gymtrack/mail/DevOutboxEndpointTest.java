package com.example.gymtrack.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The dev outbox as the e2e suite sees it: {@code local} profile, outbox mode, no authentication. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("local")
@TestPropertySource(properties = {
	"app.mail.mode=outbox",
	"app.auth.require-email-verification=true"
})
class DevOutboxEndpointTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private Mailer mailer;

	@Test
	void returnsOnlyTheMessagesOfTheRequestedAddress() throws Exception {
		assertThat(mailer).isInstanceOf(OutboxMailer.class);
		mailer.send(new MailMessage("someone@example.com", "first", "first text"));
		mailer.send(new MailMessage("other@example.com", "not yours", "other text"));
		mailer.send(new MailMessage("someone@example.com", "second", "second text"));

		mockMvc.perform(get(DevOutboxController.PATH).param("email", "someone@example.com"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].subject").value("first"))
			.andExpect(jsonPath("$[0].text").value("first text"))
			.andExpect(jsonPath("$[1].subject").value("second"));
	}

}
