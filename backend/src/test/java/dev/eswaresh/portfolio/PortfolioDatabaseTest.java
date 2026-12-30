package dev.eswaresh.portfolio;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PortfolioDatabaseTest {
    private static final String POSTGRES = "jdbc:postgresql://db.example.org:5432/Eswar_local";
    private static final String FACTORY = "sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";

    @Test
    void verifiesTheServerUsingJavaTrustWithoutOverwritingCustomCertificates() {
        var properties = new DataSourceProperties();
        var connection = new PortfolioDatabase(properties);
        for (String query : List.of("?sslmode=verify-full", "?connectTimeout=3&sslmode=verify-full")) {
            properties.setUrl(POSTGRES + query);
            assertEquals(POSTGRES + query + "&" + FACTORY, connection.getJdbcUrl());
        }
        for (String url : List.of("jdbc:postgresql://localhost:5432/Eswar_local", "jdbc:h2:mem:portfolio",
                POSTGRES + "?sslmode=verify-full&" + FACTORY,
                POSTGRES + "?sslmode=verify-full&sslrootcert=/custom/root.crt")) {
            properties.setUrl(url);
            assertEquals(url, connection.getJdbcUrl());
        }
    }
}
