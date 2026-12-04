package com.civicos.platform.common.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/**
 * Counts attempts per key in fixed one-minute windows. Counts are held in memory,
 * so each application instance limits on its own.
 */
@Component
public class RateLimiter {

    private static final long WINDOW_MILLIS = 60_000;

    private final Clock clock;
    // Only the current window is kept, so the map cannot grow without limit
    private final Map<String, Integer> counts = new HashMap<>();
    private long currentWindow;

    public RateLimiter() {
        this(Clock.systemUTC());
    }

    public RateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean tryAcquire(String key, int limitPerMinute) {
        long window = clock.millis() / WINDOW_MILLIS;
        if (window != currentWindow) {
            counts.clear();
            currentWindow = window;
        }
        int used = counts.getOrDefault(key, 0);
        if (used >= limitPerMinute) {
            return false;
        }
        counts.put(key, used + 1);
        return true;
    }

    synchronized int trackedKeys() {
        return counts.size();
    }
}
