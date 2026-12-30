package dev.eswaresh.portfolio;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:hosted;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "SMTP_HOST=",
        "portfolio.initialize-schema=true",
        "DEFER_SCHEMA=true",
        "PORTFOLIO_ORIGINS=https://example.org, https://www.example.org/",
        "server.forward-headers-strategy=native",
        "PORTFOLIO_TRUSTED_PROXIES=127.0.0.1/32"
})
class HostedApiTest {
    private final HttpClient client = HttpClient.newHttpClient();
    private static final String ALLOW = "Access-Control-Allow-Origin";
    private static final String SITE = "https://example.org";
    private static final String FORM = "/api/inquiries";
    private static final String HEALTH = "/api/health";

    @LocalServerPort int port;
    @Autowired HikariDataSource database;
    @MockitoBean InquiryNotifier notifier;

    private HttpRequest.Builder request(String path, String origin) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).header("Origin", origin);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder preflight(String path, String method, String origin) {
        return request(path, origin).header("Access-Control-Request-Method", method)
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody());
    }

    @Test
    void healthAndOptionsDoNotStartThePoolAndTheFirstValidPostDoes() throws Exception {
        for (String origin : List.of(SITE, "https://www.example.org")) {
            var health = send(request(HEALTH, origin).GET());
            assertEquals(200, health.statusCode());
            assertEquals("{\"status\":\"ok\"}", health.body());
            assertEquals(origin, health.headers().firstValue(ALLOW).orElseThrow());
            assertEquals("no-store", health.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals(200, send(preflight(HEALTH, "GET", origin)).statusCode());

            var options = send(preflight(FORM, "POST", origin)
                    .header("Access-Control-Request-Headers", "content-type"));
            assertEquals(200, options.statusCode());
            assertEquals(origin, options.headers().firstValue(ALLOW).orElseThrow());
            assertEquals("POST", options.headers().firstValue("Access-Control-Allow-Methods").orElseThrow());
            assertTrue(options.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());
        }
        assertNull(database.getHikariPoolMXBean(), "Only saving an inquiry should start the pool");
        var saved = send(request(FORM, SITE).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"name":"Visitor","email":"visitor@example.org","type":"mentorship",
                         "message":"Please help me choose a project"}
                        """)));
        assertEquals(201, saved.statusCode());
        assertEquals(SITE, saved.headers().firstValue(ALLOW).orElseThrow());
        assertNotNull(database.getHikariPoolMXBean());
    }

    @Test
    void rejectsOtherOriginsMethodsAndPaths() throws Exception {
        for (String origin : List.of("https://example.org.invalid", "http://example.org",
                "https://other.example.org", "https://example.org:444", "null")) {
            var response = send(preflight(FORM, "POST", origin));
            assertEquals(403, response.statusCode());
            assertTrue(response.headers().firstValue(ALLOW).isEmpty());
            assertEquals(403, send(request(FORM, origin).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))).statusCode());
        }
        assertTrue(send(preflight(HEALTH, "POST", SITE)).headers().firstValue(ALLOW).isEmpty());
        assertTrue(send(preflight(FORM, "GET", SITE)).headers().firstValue(ALLOW).isEmpty());
        assertTrue(send(preflight("/anything", "GET", SITE)).headers().firstValue(ALLOW).isEmpty());
        assertEquals(403, send(preflight(FORM, "POST", SITE)
                .header("Access-Control-Request-Headers", "authorization")).statusCode());
    }

    @Test
    void onlyUsesTheNearestUntrustedClientBehindTheConfiguredProxy() throws Exception {
        for (int i = 1; i <= 10; i++) {
            String address = i == 10 ? "203.0.113.11" : "203.0.113.10";
            var response = send(request(FORM, SITE)
                    .header("X-Forwarded-For", "192.0.2." + i + ", " + address)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{}")));
            assertEquals(i == 9 ? 429 : 400, response.statusCode());
        }
    }

    @Test
    void noCorsByDefaultOrByWildcard() {
        CorsRegistry registry = mock(CorsRegistry.class);
        new ApiCors("  ").addCorsMappings(registry);
        verifyNoInteractions(registry);
        for (String invalid : List.of("*", "https://*.example.org", "null", "ftp://example.org",
                "https://example.org/private", "https://user@example.org", "https://example.org?q=1")) {
            assertThrows(IllegalArgumentException.class, () -> new ApiCors(invalid));
        }
    }
}
