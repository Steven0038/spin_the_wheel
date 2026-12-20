package com.amway.lottery.infrastructure.concurrency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "false")
public class InMemoryIdempotencyStore implements IdempotencyStore {

    private static final String PROCESSING_MARKER = "__PROCESSING__";

    private record Entry(String value, Instant expiresAt) {}

    private final ConcurrentHashMap<String, Entry> store = new ConcurrentHashMap<>();

    @Override
    public AcquireResult tryAcquire(String key, Duration processingTtl) {
        Instant now = Instant.now();
        Entry[] holder = new Entry[1];
        boolean[] acquired = new boolean[1];

        store.compute(key, (k, existing) -> {
            if (existing == null || !existing.expiresAt().isAfter(now)) {
                acquired[0] = true;
                Entry created = new Entry(PROCESSING_MARKER, now.plus(processingTtl));
                holder[0] = created;
                return created;
            }
            holder[0] = existing;
            return existing;
        });

        if (acquired[0]) {
            return new AcquireResult(AcquireStatus.ACQUIRED, null);
        }
        if (PROCESSING_MARKER.equals(holder[0].value())) {
            return new AcquireResult(AcquireStatus.IN_PROGRESS, null);
        }
        return new AcquireResult(AcquireStatus.COMPLETED, holder[0].value());
    }

    @Override
    public void markCompleted(String key, String responseJson, Duration completedTtl) {
        store.put(key, new Entry(responseJson, Instant.now().plus(completedTtl)));
    }

    @Override
    public void releaseOnFailure(String key) {
        store.computeIfPresent(key, (k, existing) -> PROCESSING_MARKER.equals(existing.value()) ? null : existing);
    }

    @Override
    public Optional<String> getCompletedPayload(String key) {
        Entry entry = store.get(key);
        if (entry == null || !entry.expiresAt().isAfter(Instant.now()) || PROCESSING_MARKER.equals(entry.value())) {
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    public void clearAll() {
        store.clear();
    }
}
