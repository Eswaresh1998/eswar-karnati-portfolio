package dev.eswaresh.portfolio;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@RestController
class InquiryController {
    private static final Logger log = LoggerFactory.getLogger(InquiryController.class);
    private static final int MAX_BYTES = 24 * 1024;
    private static final Map<String, String> HELP = Map.of(
            "name", "Enter your name using up to 100 characters.",
            "email", "Enter a valid email address up to 254 characters.",
            "message", "Write a message between 10 and 3,000 characters.",
            "type", "Choose freelance work or mentorship.");

    private final InquiryStore store;
    private final InquiryNotifier notifier;
    private final InquiryRateLimiter limiter;
    private final Validator validator;
    private final ObjectMapper json;

    InquiryController(InquiryStore store, InquiryRateLimiter limiter, Validator validator,
                      ObjectMapper json, InquiryNotifier notifier) {
        this.store = store;
        this.notifier = notifier;
        this.limiter = limiter;
        this.validator = validator;
        this.json = json;
    }

    @PostMapping(path = "/api/inquiries", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<?> submit(HttpServletRequest request) throws IOException {
        if (!limiter.allow(request.getRemoteAddr(), System.nanoTime())) {
            return ResponseEntity.status(429).header("Retry-After", "60")
                    .body(error("Please wait a minute before sending another message."));
        }
        String mime = request.getContentType();
        if (mime == null || !MediaType.APPLICATION_JSON_VALUE.equalsIgnoreCase(mime.split(";", 2)[0].strip())) {
            return ResponseEntity.status(415).body(error("Send the form as JSON."));
        }
        // Bound the allocation even for chunked requests without a Content-Length header.
        byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body.length > MAX_BYTES) {
            return ResponseEntity.status(413).body(error("The form is too large. Shorten your message."));
        }

        Inquiry inquiry;
        try {
            JsonNode data = json.readTree(body);
            if (!data.isObject() || data.values().stream().anyMatch(value -> !value.isString())) {
                return ResponseEntity.badRequest().body(error("Use text values for each form field."));
            }
            inquiry = json.treeToValue(data, Inquiry.class);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().body(error("Check the form fields and try again."));
        }

        var issues = new HashMap<String, String>();
        for (var violation : validator.validate(inquiry)) {
            String field = violation.getPropertyPath().toString();
            issues.put(field, HELP.get(field));
        }
        if (!issues.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false, "message", "Check the highlighted fields.", "fields", issues));
        }

        try {
            store.save(inquiry);
        } catch (DataAccessException e) {
            // Do not log SQL exceptions, which can contain visitor details.
            log.warn("Unable to save inquiry ({})", e.getClass().getSimpleName());
            return ResponseEntity.status(503).body(error("I couldn’t save your message. Please try again later."));
        }
        notifier.afterSave(inquiry);
        return ResponseEntity.status(201).body(Map.of("success", true));
    }

    private static Map<String, Object> error(String message) {
        return Map.of("success", false, "message", message, "fields", Map.of());
    }
}
