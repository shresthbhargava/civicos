package com.civicos.platform.common.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2030-01-01T00:00:00Z"));
    private final RateLimiter limiter = new RateLimiter(clock);

    @Test
    void allowsUpToTheLimit_untilTheNextMinute() {
        assertThat(limiter.tryAcquire("a", 2)).isTrue();
        assertThat(limiter.tryAcquire("a", 2)).isTrue();
        assertThat(limiter.tryAcquire("a", 2)).isFalse();
        assertThat(limiter.tryAcquire("b", 2)).isTrue();

        clock.now = clock.now.plusSeconds(59);
        assertThat(limiter.tryAcquire("a", 2)).isFalse();

        clock.now = clock.now.plusSeconds(1);
        assertThat(limiter.tryAcquire("a", 2)).isTrue();
    }

    @Test
    void dropsOldWindows() {
        for (int i = 0; i < 100; i++) {
            limiter.tryAcquire("client-" + i, 1);
        }
        assertThat(limiter.trackedKeys()).isEqualTo(100);

        clock.now = clock.now.plusSeconds(60);
        limiter.tryAcquire("later", 1);

        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }
}
