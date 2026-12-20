package com.amway.lottery.infrastructure.cache;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "false")
public class InMemoryCampaignCacheStore implements CampaignCacheStore {

    private record Entry(String value, Instant expiresAt) {}

    private final ConcurrentHashMap<String, Entry> cache = new ConcurrentHashMap<>();

    @Override
    public Optional<String> get(String key) {
        Entry entry = cache.get(key);
        if (entry == null || !entry.expiresAt().isAfter(Instant.now())) {
            cache.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public void set(String key, String value, Duration ttl) {
        cache.put(key, new Entry(value, Instant.now().plus(ttl)));
    }

    @Override
    public void delete(String key) {
        cache.remove(key);
    }
}
