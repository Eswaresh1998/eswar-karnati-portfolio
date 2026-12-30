package dev.eswaresh.portfolio;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class ResendMailerTest {
    private final String token = UUID.randomUUID().toString();
    private final MockEnvironment env = new MockEnvironment().withProperty("RESEND_API_KEY", token);
    private final JavaMailSenderImpl smtp = mock(JavaMailSenderImpl.class);
    private final RestClient.Builder http = ResendMailer.clientBuilder();
    // Override the request factory before creating the notifier. No request leaves this process.
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    private InquiryNotifier notifier;

    @AfterEach
    void close() {
        if (notifier != null) notifier.stop();
        verifyNoInteractions(smtp);
    }

    @Test
    void usesTheConfiguredOwnerAndSendsOnlyPlainText() {
        env.withProperty("SMTP_TO", "portfolio@example.org");
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + token))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.from").value("onboarding@resend.dev"))
                .andExpect(jsonPath("$.to.length()").value(1))
                .andExpect(jsonPath("$.to[0]").value("portfolio@example.org"))
                .andExpect(jsonPath("$.reply_to").value("visitor@example.org"))
                .andExpect(jsonPath("$.subject").value("Portfolio | New freelance inquiry"))
                .andExpect(jsonPath("$.text").value(containsString("Asha\nEmail: visitor@example.org")))
                .andExpect(jsonPath("$.text").value(containsString("తెలుగు\n<b>Example</b>")))
                .andExpect(jsonPath("$.html").doesNotExist())
                .andRespond(withSuccess("{\"id\":\"mock\"}", MediaType.APPLICATION_JSON));

        notifier = new InquiryNotifier(env, smtp, http);
        notifier.afterSave(new Inquiry("freelance", "Asha", "visitor@example.org", "తెలుగు\n<b>Example</b>"));
        server.verify(Duration.ofSeconds(4));
    }

    @Test
    void customAddressesAndFailedRequestNeverRedirectToVisitorOrFallBackToSmtp() {
        env.withProperty("SMTP_HOST", "localhost")
                .withProperty("SMTP_TO", "owner@example.org")
                .withProperty("RESEND_FROM", "site@example.org");
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(jsonPath("$.from").value("site@example.org"))
                .andExpect(jsonPath("$.to[0]").value("owner@example.org"))
                .andExpect(jsonPath("$.to.length()").value(1))
                .andExpect(jsonPath("$.reply_to").doesNotExist())
                .andExpect(jsonPath("$.subject").value("Portfolio | New mentorship inquiry"))
                .andRespond(withServerError());
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(jsonPath("$.reply_to").value("visitor@example.org"))
                .andRespond(withSuccess());

        notifier = new InquiryNotifier(env, smtp, http);
        notifier.afterSave(new Inquiry("mentorship", "Test", "bad@example.org\r\nBcc: other@example.org", "Please advise."));
        notifier.afterSave(new Inquiry("mentorship", "Next", "visitor@example.org", "Please advise."));
        server.verify(Duration.ofSeconds(4));
    }
}
