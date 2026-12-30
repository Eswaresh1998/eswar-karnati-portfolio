package dev.eswaresh.portfolio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class InquiryStore {
    private static final Logger log = LoggerFactory.getLogger(InquiryStore.class);
    private final JdbcTemplate jdbc;
    private final String schema;
    private final boolean deferSchema;
    private boolean ready;

    InquiryStore(JdbcTemplate jdbc,
                 @Value("classpath:schema.sql") Resource schema,
                 @Value("${portfolio.initialize-schema}") boolean initializeSchema,
                 @Value("${portfolio.defer-schema}") boolean deferSchema) throws IOException {
        this.jdbc = jdbc;
        this.schema = schema.getContentAsString(StandardCharsets.UTF_8);
        this.deferSchema = deferSchema;
        this.ready = !initializeSchema;
    }

    @PostConstruct
    void prepare() {
        // A cold start for a liveness check need not wake a serverless database.
        if (deferSchema) return;
        try {
            ensureSchema();
        } catch (DataAccessException e) {
            // Keep the portfolio available during an outage. Retry on the next valid inquiry.
            log.warn("Inquiry storage unavailable. Check the database connection and schema permissions.");
        }
    }

    private synchronized void ensureSchema() {
        if (!ready) {
            jdbc.execute(schema);
            ready = true;
        }
    }

    void save(Inquiry inquiry) {
        ensureSchema();
        // A single autocommitted insert must complete before the controller returns 201.
        int written = jdbc.update("""
                INSERT INTO portfolio_inquiries (inquiry_type, name, email, message)
                VALUES (?, ?, ?, ?)
                """, inquiry.type(), inquiry.name(), inquiry.email(), inquiry.message());
        if (written != 1) throw new DataIntegrityViolationException("Expected one new inquiry");
    }
}
