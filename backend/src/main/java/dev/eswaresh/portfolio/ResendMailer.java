package dev.eswaresh.portfolio;

import java.time.Duration;
import java.util.HashMap;

import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.web.client.RestClient;

final class ResendMailer {
    private final RestClient client;

    static RestClient.Builder clientBuilder() {
        // This factory follows redirects only on GET. Keep the bearer token on the fixed POST endpoint.
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(5));
        requests.setReadTimeout(Duration.ofSeconds(8));
        return RestClient.builder().requestFactory(requests);
    }

    ResendMailer(RestClient.Builder http, String key) {
        client = http.defaultHeaders(headers -> {
            headers.setBearerAuth(key);
            headers.set("User-Agent", "Eswaresh-Portfolio/1.0");
        }).build();
    }

    void send(SimpleMailMessage message) {
        var payload = new HashMap<String, Object>();
        payload.put("from", message.getFrom());
        payload.put("to", message.getTo());
        payload.put("subject", message.getSubject());
        payload.put("text", message.getText());
        if (message.getReplyTo() != null) payload.put("reply_to", message.getReplyTo());

        var response = client.post()
                .uri("https://api.resend.com/emails")
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("Unexpected delivery response");
        }
    }
}
