package com.amway.lottery.infrastructure.concurrency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 單機記憶體分散式鎖（僅供 {@code lottery.redis.enabled=false} 的自動化測試環境使用）。
 */
@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "false")
public class InMemoryDistributedLock implements DistributedLock {

    private record LockEntry(String token, Instant expiresAt) {}

    private final ConcurrentHashMap<String, LockEntry> locks = new ConcurrentHashMap<>();

    @Override
    public Optional<String> tryLock(String key, Duration ttl) {
        Instant now = Instant.now();
        String token = UUID.randomUUID().toString();
        LockEntry newEntry = new LockEntry(token, now.plus(ttl));

        LockEntry result = locks.compute(key, (k, existing) -> {
            if (existing == null || !existing.expiresAt().isAfter(now)) {
                return newEntry;
            }
            return existing;
        });
        return token.equals(result.token()) ? Optional.of(token) : Optional.empty();
    }

    @Override
    public void unlock(String key, String token) {
        locks.computeIfPresent(key, (k, existing) -> existing.token().equals(token) ? null : existing);
    }
}
