package dev.eswaresh.portfolio;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:portfolio;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "SMTP_HOST=",
        "RESEND_API_KEY=",
        "portfolio.initialize-schema=true"
})
class InquiryApiTest {
    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    private HttpRequest.Builder request() {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/inquiries"))
                .timeout(Duration.ofSeconds(5));
    }

    private HttpResponse<String> post(String body, String type) throws IOException, InterruptedException {
        HttpRequest request = request().header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void storesEachInquiryTypeAndPreservesText() throws Exception {
        for (String kind : List.of("freelance", "mentorship")) {
            var response = post("""
                    {"type":"%s","name":"  O'Neil  ","email":" user@example.org ",
                    "message":"   Can we discuss తెలుగు and Java?   "}
                    """.formatted(kind), "application/json; charset=UTF-8");
            assertEquals(201, response.statusCode());
            assertEquals("{\"success\":true}", response.body());
            assertEquals(1, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM portfolio_inquiries WHERE inquiry_type = ?
                    AND name = ? AND email = ? AND message = ? AND created_at IS NOT NULL
                    """, Integer.class, kind, "O'Neil", "user@example.org", "Can we discuss తెలుగు and Java?"));
        }
    }

    @Test
    void rejectsInvalidFieldsWrongMediaAndOversizeBodiesWithoutPersisting() throws Exception {
        String count = "SELECT COUNT(*) FROM portfolio_inquiries";
        int before = jdbc.queryForObject(count, Integer.class);
        var invalid = post("""
                {"type":"other","name":"   ","email":"broken@address","message":"  short  "}
                """, "application/json");
        assertEquals(400, invalid.statusCode());
        for (String field : List.of("type", "name", "email", "message")) {
            assertTrue(invalid.body().contains("\"" + field + "\":"));
        }
        assertEquals(400, post("{", "application/json").statusCode());
        assertEquals(400, post("{\"message\":1234567890}", "application/json").statusCode());
        assertEquals(400, post("{\"extra\":\"field\"}", "application/json").statusCode());
        assertEquals(413, post("x".repeat(25 * 1024), "application/json").statusCode());
        assertEquals(415, post("{}", "text/plain").statusCode());
        assertEquals(before, jdbc.queryForObject(count, Integer.class));
    }

    @Test
    void downloadsTheSamePdfAsTheInlineResume() throws Exception {
        String filename = "Eswaresh-Karnati-Resume.pdf";
        var source = new ClassPathResource("static/" + filename);
        URI base = URI.create("http://127.0.0.1:" + port);
        var response = client.send(HttpRequest.newBuilder(base.resolve("/" + filename + "?download=1")).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        if (!source.exists()) {
            // A backend-only build omits the frontend's public files.
            assertEquals(404, response.statusCode());
            return;
        }
        assertEquals(200, response.statusCode());
        assertEquals("application/pdf", response.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("attachment; filename=\"" + filename + "\"",
                response.headers().firstValue("Content-Disposition").orElseThrow());
        assertEquals(source.contentLength(), response.headers().firstValueAsLong("Content-Length").orElseThrow());
        assertArrayEquals(source.getContentAsByteArray(), response.body());

        var inline = client.send(HttpRequest.newBuilder(base.resolve("/" + filename)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, inline.statusCode());
        assertTrue(inline.headers().firstValue("Content-Disposition").isEmpty());
        assertArrayEquals(inline.body(), response.body());
    }

    @Test
    void doesNotExposeAnInbox() throws Exception {
        var response = client.send(request().GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(405, response.statusCode());
        assertFalse(response.body().contains("user@example.org"));
    }

    @Test
    void rateLimitResetsAndIsSeparateForEachPeer() {
        InquiryRateLimiter limiter = new InquiryRateLimiter();
        for (int i = 0; i < 8; i++) assertTrue(limiter.allow("a", i));
        assertFalse(limiter.allow("a", 9));
        assertTrue(limiter.allow("b", 10));
        assertTrue(limiter.allow("a", Duration.ofMinutes(1).toNanos()));
    }
}
