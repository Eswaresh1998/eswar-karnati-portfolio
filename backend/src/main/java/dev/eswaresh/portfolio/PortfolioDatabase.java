package dev.eswaresh.portfolio;

import java.util.Arrays;

import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/** Keep Spring's datasource configuration and use the JDK's public CAs for hosted PostgreSQL. */
@Component
class PortfolioDatabase implements JdbcConnectionDetails {
    private final DataSourceProperties properties;

    PortfolioDatabase(DataSourceProperties properties) {
        this.properties = properties;
    }

    @Override
    public String getUsername() {
        return properties.determineUsername();
    }

    @Override
    public String getPassword() {
        return properties.determinePassword();
    }

    @Override
    public String getJdbcUrl() {
        String url = properties.determineUrl();
        int query = url.indexOf('?');
        if (!url.startsWith("jdbc:postgresql:") || query < 0) return url;

        var options = Arrays.asList(url.substring(query + 1).split("&"));
        if (!options.contains("sslmode=verify-full")
                || options.stream().anyMatch(p -> p.startsWith("sslfactory=")
                        || p.startsWith("sslrootcert=") || p.startsWith("sslcert=")
                        || p.startsWith("sslkey="))) {
            return url;
        }
        return url + "&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";
    }
}
