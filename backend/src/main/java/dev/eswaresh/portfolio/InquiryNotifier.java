package dev.eswaresh.portfolio;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import jakarta.annotation.PreDestroy;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
class InquiryNotifier {
    private static final Logger log = LoggerFactory.getLogger(InquiryNotifier.class);
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(16), Thread.ofPlatform().name("inquiry-mail").daemon().factory());
    private record Delivery(Consumer<SimpleMailMessage> channel, String owner, String from) {}
    private final Delivery delivery;

    @Autowired
    InquiryNotifier(Environment env) {
        this(env, new JavaMailSenderImpl());
    }

    InquiryNotifier(Environment env, JavaMailSenderImpl sender) {
        this(env, sender, ResendMailer.clientBuilder());
    }

    InquiryNotifier(Environment env, JavaMailSenderImpl sender, RestClient.Builder http) {
        delivery = configure(env, sender, http);
    }

    private static Delivery configure(Environment env, JavaMailSenderImpl sender, RestClient.Builder http) {
        try {
            String key = env.getProperty("RESEND_API_KEY", "").strip();
            if (!key.isEmpty()) {
                String owner = env.getProperty("SMTP_TO", "").strip();
                String from = env.getProperty("RESEND_FROM", "onboarding@resend.dev").strip();
                if (!mailbox(owner) || !mailbox(from)
                        || key.codePoints().anyMatch(c -> c < 33 || c > 126)) {
                    throw new IllegalArgumentException();
                }
                return new Delivery(new ResendMailer(http, key)::send, owner, from);
            }
            String host = env.getProperty("SMTP_HOST", "").strip();
            if (host.isEmpty()) return null;
            String owner = env.getProperty("SMTP_TO", "").strip();
            String from = env.getProperty("SMTP_FROM", "").strip();
            String security = env.getProperty("SMTP_SECURITY", "starttls");
            boolean ssl = "ssl".equalsIgnoreCase(security);
            int port = Integer.parseInt(env.getProperty("SMTP_PORT", ssl ? "465" : "587"));
            String username = env.getProperty("SMTP_USERNAME", "");
            String password = env.getProperty("SMTP_PASSWORD", "");
            if ((!ssl && !"starttls".equalsIgnoreCase(security)) || port < 1 || port > 65535
                    || username.isBlank() || password.isBlank() || !mailbox(owner) || !mailbox(from)) {
                throw new IllegalArgumentException();
            }
            sender.setHost(host);
            sender.setPort(port);
            sender.setUsername(username);
            sender.setPassword(password);
            sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
            var properties = sender.getJavaMailProperties();
            properties.setProperty("mail.smtp.auth", "true");
            properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
            properties.setProperty("mail.smtp.ssl.enable", Boolean.toString(ssl));
            properties.setProperty("mail.smtp.starttls.enable", Boolean.toString(!ssl));
            properties.setProperty("mail.smtp.starttls.required", Boolean.toString(!ssl));
            properties.setProperty("mail.smtp.connectiontimeout", "5000");
            properties.setProperty("mail.smtp.timeout", "5000");
            properties.setProperty("mail.smtp.writetimeout", "5000");
            return new Delivery(sender::send, owner, from);
        } catch (RuntimeException e) {
            log.warn("Email notifications disabled. Check Resend or SMTP settings.");
            return null;
        }
    }

    private static boolean mailbox(String value) {
        if (value.isBlank() || value.codePoints().anyMatch(c -> Character.isISOControl(c)
                || Character.isSpaceChar(c))) return false;
        try {
            InternetAddress address = new InternetAddress(value, true);
            return !address.isGroup() && value.equals(address.getAddress());
        } catch (AddressException e) {
            return false;
        }
    }

    void afterSave(Inquiry inquiry) {
        if (delivery == null) return;
        try {
            worker.execute(() -> deliver(inquiry));
        } catch (RejectedExecutionException e) {
            log.warn("Notification queue unavailable. The inquiry is saved.");
        }
    }

    private void deliver(Inquiry inquiry) {
        try {
            var message = new SimpleMailMessage();
            message.setFrom(delivery.from());
            message.setTo(delivery.owner());
            if (mailbox(inquiry.email())) message.setReplyTo(inquiry.email());
            message.setSubject("mentorship".equals(inquiry.type())
                    ? "Portfolio | New mentorship inquiry" : "Portfolio | New freelance inquiry");
            message.setText("Name: " + inquiry.name() + "\nEmail: " + inquiry.email()
                    + "\n\nMessage:\n" + inquiry.message());
            delivery.channel().accept(message);
        } catch (RuntimeException e) {
            // Provider exceptions may contain addresses, message content or credentials.
            log.warn("Email notification failed. The inquiry is saved.");
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdown();
    }
}
