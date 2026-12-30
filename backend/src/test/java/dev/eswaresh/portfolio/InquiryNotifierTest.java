package dev.eswaresh.portfolio;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InquiryNotifierTest {
    private MockEnvironment settings() {
        return new MockEnvironment()
                .withProperty("SMTP_HOST", "localhost")
                .withProperty("SMTP_USERNAME", "test")
                .withProperty("SMTP_PASSWORD", "test")
                .withProperty("SMTP_FROM", "site@example.org")
                .withProperty("SMTP_TO", "owner@example.org");
    }

    private final MockEnvironment env = settings();
    private final InquiryStore store = mock(InquiryStore.class);
    private final Transport transport = mock(Transport.class);
    // Exercise JavaMail's MIME conversion without opening any network connection.
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl() {
        @Override protected Transport connectTransport() { return transport; }
    };
    private InquiryNotifier notifier;

    @AfterEach
    void shutdown() {
        if (notifier != null) notifier.stop();
    }

    @Test
    void sendsEachTypeOnlyToOwnerAsPlainText() throws Exception {
        notifier = new InquiryNotifier(env, sender);
        assertEquals(587, sender.getPort());
        assertEquals("true", sender.getJavaMailProperties().getProperty("mail.smtp.starttls.required"));
        assertEquals("true", sender.getJavaMailProperties().getProperty("mail.smtp.ssl.checkserveridentity"));
        String body = "A request in తెలుగు\r\nBcc: other@example.org\n<b>text</b>";
        notifier.afterSave(new Inquiry("freelance", "Asha", "asha@example.org", body));
        notifier.afterSave(new Inquiry("mentorship", "Asha", "asha@example.org", body));
        var mail = ArgumentCaptor.forClass(Message.class);
        var recipients = ArgumentCaptor.forClass(Address[].class);
        verify(transport, timeout(3000).times(2)).sendMessage(mail.capture(), recipients.capture());
        assertTrue(mail.getAllValues().get(0).getSubject().contains("freelance"));
        assertTrue(mail.getAllValues().get(1).getSubject().contains("mentorship"));
        Address[] owner = {new InternetAddress("owner@example.org")};
        for (Address[] envelope : recipients.getAllValues()) assertArrayEquals(owner, envelope);
        for (Message message : mail.getAllValues()) {
            assertArrayEquals(owner, message.getAllRecipients());
            assertEquals("site@example.org", message.getFrom()[0].toString());
            assertEquals("asha@example.org", message.getReplyTo()[0].toString());
            assertTrue(message.isMimeType("text/plain"));
            assertTrue(message.getContent().toString().contains(body));
        }
    }

    @Test
    void omitsUnsafeReplyHeader() throws Exception {
        notifier = new InquiryNotifier(env.withProperty("SMTP_SECURITY", "ssl"), sender);
        assertEquals(465, sender.getPort());
        assertEquals("true", sender.getJavaMailProperties().getProperty("mail.smtp.ssl.enable"));
        notifier.afterSave(new Inquiry("freelance", "Asha", "a@example.org\r\nBcc: b@example.org", "A question"));
        var mail = ArgumentCaptor.forClass(Message.class);
        verify(transport, timeout(3000)).sendMessage(mail.capture(), any());
        assertNull(mail.getValue().getHeader("Reply-To"));
        assertNull(mail.getValue().getHeader("Bcc"));
    }

    @Test
    void disablesSendingOnIncompleteOrInvalidConfiguration() throws Exception {
        for (String key : new String[]{"SMTP_HOST", "SMTP_PASSWORD", "SMTP_TO", "SMTP_PORT", "SMTP_SECURITY"}) {
            notifier = new InquiryNotifier(settings().withProperty(key, ""), sender);
            notifier.afterSave(new Inquiry("freelance", "Asha", "a@example.org", "A question"));
            notifier.stop();
        }
        verify(transport, after(100).never()).sendMessage(any(), any());
    }

    @Test
    void savesBeforeMailAndReturnsCreatedEvenOnMailFailure() throws Exception {
        notifier = new InquiryNotifier(env, sender);
        doThrow(new MessagingException("Test failure")).when(transport).sendMessage(any(), any());
        var controller = controller();
        var response = controller.submit(request());
        assertEquals(201, response.getStatusCode().value());
        assertEquals(Map.of("success", true), response.getBody());
        var order = inOrder(store, transport);
        order.verify(store).save(any());
        order.verify(transport, timeout(3000)).sendMessage(any(), any());
        notifier.stop();
        assertEquals(201, controller.submit(request()).getStatusCode().value());
    }

    @Test
    void neverSendsWhenTheInsertFails() throws Exception {
        notifier = new InquiryNotifier(env, sender);
        doThrow(new DataAccessResourceFailureException("Unavailable")).when(store).save(any());
        assertEquals(503, controller().submit(request()).getStatusCode().value());
        verify(transport, after(100).never()).sendMessage(any(), any());
    }

    private InquiryController controller() {
        return new InquiryController(store, new InquiryRateLimiter(), mock(Validator.class),
                new ObjectMapper(), notifier);
    }

    private MockHttpServletRequest request() {
        var request = new MockHttpServletRequest("POST", "/api/inquiries");
        request.setContentType("application/json");
        request.setContent("""
                {"type":"mentorship","name":"Asha","email":"asha@example.org","message":"Can we talk?"}
                """.getBytes(StandardCharsets.UTF_8));
        return request;
    }
}
