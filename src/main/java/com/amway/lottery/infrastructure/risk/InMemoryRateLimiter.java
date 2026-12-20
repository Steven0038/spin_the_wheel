package com.amway.lottery.infrastructure.risk;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "false")
public class InMemoryRateLimiter implements DistributedRateLimiter {

    private record Window(int count, Instant expiresAt) {}

    private final ConcurrentHashMap<String, Window> counters = new ConcurrentHashMap<>();

    @Override
    public boolean allowRequest(String key, int windowSeconds, int maxRequests) {
        Instant now = Instant.now();
        Window updated = counters.compute(key, (k, existing) -> {
            if (existing == null || !existing.expiresAt().isAfter(now)) {
                return new Window(1, now.plusSeconds(windowSeconds));
            }
            return new Window(existing.count() + 1, existing.expiresAt());
        });
        return updated.count() <= maxRequests;
    }

    public void clearAll() {
        counters.clear();
    }
}
