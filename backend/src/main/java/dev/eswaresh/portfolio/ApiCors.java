package dev.eswaresh.portfolio;

import java.net.URI;
import java.util.Arrays;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class ApiCors implements WebMvcConfigurer {
    private final String[] origins;

    ApiCors(@Value("${portfolio.origins}") String configured) {
        origins = Arrays.stream(configured.split(","))
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .map(ApiCors::origin)
                .distinct()
                .toArray(String[]::new);
    }

    private static String origin(String value) {
        URI uri = URI.create(value);
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("".equals(uri.getRawPath()) || "/".equals(uri.getRawPath()))
                || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw new IllegalArgumentException("PORTFOLIO_ORIGINS must list exact HTTP(S) origins.");
        }
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (origins.length == 0) return;
        // Spring handles OPTIONS preflight for each method without invoking the controller.
        registry.addMapping("/api/health").allowedOrigins(origins)
                .allowedMethods("GET").allowedHeaders(HttpHeaders.ACCEPT)
                .allowCredentials(false).maxAge(600);
        registry.addMapping("/api/inquiries").allowedOrigins(origins)
                .allowedMethods("POST").allowedHeaders(HttpHeaders.CONTENT_TYPE)
                .exposedHeaders(HttpHeaders.RETRY_AFTER)
                .allowCredentials(false).maxAge(600);
    }
}
