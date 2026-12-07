package com.npcterre.gymapp.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Freno a quien intenta adivinar la contraseña: como mucho {@value #PER_CLIENT}
 * fallos por IP y {@value #GLOBAL} en total cada {@link #WINDOW}. El límite
 * global cubre ataques desde muchas IPs; para una app de un solo usuario, que
 * el login se bloquee un rato en ese caso es aceptable. En memoria: al
 * reiniciarse se olvida, pero BCrypt ya hace que cada intento sea lento.
 */
@Component
class LoginThrottle {

    static final int PER_CLIENT = 5;
    static final int GLOBAL = 30;
    static final Duration WINDOW = Duration.ofMinutes(15);
    private static final String ALL = "*";

    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    LoginThrottle() {
        this(Clock.systemUTC());
    }

    LoginThrottle(Clock clock) {
        this.clock = clock;
    }

    /** Segundos que hay que esperar antes de otro intento, o 0 si se puede intentar ya. */
    long retryAfterSeconds(String client) {
        Instant now = clock.instant();
        return Math.max(wait(client, PER_CLIENT, now), wait(ALL, GLOBAL, now));
    }

    void recordFailure(String client) {
        Instant now = clock.instant();
        for (String key : new String[] {client, ALL}) {
            Deque<Instant> q = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
            synchronized (q) {
                prune(q, now);
                q.addLast(now);
            }
        }
        if (failures.size() > 10_000) {
            failures.entrySet().removeIf(e -> e.getValue().isEmpty());
        }
    }

    void recordSuccess(String client) {
        failures.remove(client);
    }

    private long wait(String key, int limit, Instant now) {
        Deque<Instant> q = failures.get(key);
        if (q == null) {
            return 0;
        }
        synchronized (q) {
            prune(q, now);
            if (q.size() < limit) {
                return 0;
            }
            return Math.max(1, Duration.between(now, q.peekFirst().plus(WINDOW)).toSeconds());
        }
    }

    private void prune(Deque<Instant> q, Instant now) {
        Instant limit = now.minus(WINDOW);
        while (!q.isEmpty() && q.peekFirst().isBefore(limit)) {
            q.pollFirst();
        }
    }
}
