package com.amway.lottery.infrastructure.concurrency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisIdempotencyStore implements IdempotencyStore {

    private static final String PROCESSING_MARKER = "__PROCESSING__";
    private final StringRedisTemplate redisTemplate;

    public RedisIdempotencyStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public AcquireResult tryAcquire(String key, Duration processingTtl) {
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, PROCESSING_MARKER, processingTtl);
        if (Boolean.TRUE.equals(acquired)) {
            return new AcquireResult(AcquireStatus.ACQUIRED, null);
        }
        String existing = redisTemplate.opsForValue().get(key);
        if (existing == null || PROCESSING_MARKER.equals(existing)) {
            return new AcquireResult(AcquireStatus.IN_PROGRESS, null);
        }
        return new AcquireResult(AcquireStatus.COMPLETED, existing);
    }

    @Override
    public void markCompleted(String key, String responseJson, Duration completedTtl) {
        redisTemplate.opsForValue().set(key, responseJson, completedTtl);
    }

    @Override
    public void releaseOnFailure(String key) {
        String existing = redisTemplate.opsForValue().get(key);
        if (PROCESSING_MARKER.equals(existing)) {
            redisTemplate.delete(key);
        }
    }

    @Override
    public Optional<String> getCompletedPayload(String key) {
        String val = redisTemplate.opsForValue().get(key);
        if (val == null || PROCESSING_MARKER.equals(val)) {
            return Optional.empty();
        }
        return Optional.of(val);
    }
}
