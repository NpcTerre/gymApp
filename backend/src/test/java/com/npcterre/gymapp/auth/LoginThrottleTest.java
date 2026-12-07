package com.npcterre.gymapp.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class LoginThrottleTest {

    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-01T10:00:00Z");

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }

    @Test
    void blocksAClientAfterTooManyFailuresUntilTheWindowPasses() {
        MutableClock clock = new MutableClock();
        LoginThrottle t = new LoginThrottle(clock);
        for (int i = 0; i < LoginThrottle.PER_CLIENT; i++) {
            assertThat(t.retryAfterSeconds("a")).isZero();
            t.recordFailure("a");
        }
        assertThat(t.retryAfterSeconds("a")).isEqualTo(LoginThrottle.WINDOW.toSeconds());
        assertThat(t.retryAfterSeconds("b")).isZero();

        clock.now = clock.now.plus(LoginThrottle.WINDOW).plus(Duration.ofSeconds(1));
        assertThat(t.retryAfterSeconds("a")).isZero();
    }

    @Test
    void globalLimitStopsDistributedGuessing() {
        LoginThrottle t = new LoginThrottle(new MutableClock());
        for (int i = 0; i < LoginThrottle.GLOBAL; i++) {
            t.recordFailure("ip-" + i);
        }
        assertThat(t.retryAfterSeconds("ip-nueva")).isPositive();
    }

    @Test
    void successResetsTheClient() {
        LoginThrottle t = new LoginThrottle(new MutableClock());
        for (int i = 0; i < LoginThrottle.PER_CLIENT - 1; i++) {
            t.recordFailure("a");
        }
        t.recordSuccess("a");
        t.recordFailure("a");
        assertThat(t.retryAfterSeconds("a")).isZero();
    }
}
