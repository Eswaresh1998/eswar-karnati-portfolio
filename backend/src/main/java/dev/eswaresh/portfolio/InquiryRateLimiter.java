package dev.eswaresh.portfolio;

import java.time.Duration;
import java.util.LinkedHashMap;

import org.springframework.stereotype.Component;

@Component
class InquiryRateLimiter {
    private static final int MAX_ATTEMPTS = 8;
    private static final int MAX_ADDRESSES = 4096;
    private static final long WINDOW_NANOS = Duration.ofMinutes(1).toNanos();

    private record Window(long started, int attempts) {}

    private final LinkedHashMap<String, Window> windows = new LinkedHashMap<>();

    synchronized boolean allow(String address, long now) {
        // Windows are kept in the order they began. Evict old peer addresses on each request.
        while (!windows.isEmpty() && now - windows.firstEntry().getValue().started() >= WINDOW_NANOS) {
            windows.pollFirstEntry();
        }
        Window previous = windows.get(address);
        if (previous == null) {
            windows.put(address, new Window(now, 1));
            if (windows.size() > MAX_ADDRESSES) windows.pollFirstEntry();
            return true;
        }
        if (previous.attempts() >= MAX_ATTEMPTS) return false;
        windows.put(address, new Window(previous.started(), previous.attempts() + 1));
        return true;
    }
}
