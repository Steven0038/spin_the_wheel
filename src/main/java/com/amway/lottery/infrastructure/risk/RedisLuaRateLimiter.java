package com.amway.lottery.infrastructure.risk;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 基於 Redis Lua ({@code lua/rate_limit.lua}) 的原子分散式限流器。
 * 單次網路往返完成 {@code INCR + EXPIRE}，彌補單機 Guava RateLimiter 在 K8s 多副本無法共享全局額度的限制。
 */
@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisLuaRateLimiter implements DistributedRateLimiter {

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> rateLimitScript;

    public RedisLuaRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.rateLimitScript = new DefaultRedisScript<>();
        this.rateLimitScript.setLocation(new ClassPathResource("lua/rate_limit.lua"));
        this.rateLimitScript.setResultType(Long.class);
    }

    @Override
    public boolean allowRequest(String key, int windowSeconds, int maxRequests) {
        Long result = redisTemplate.execute(
                rateLimitScript,
                List.of(key),
                String.valueOf(windowSeconds),
                String.valueOf(maxRequests)
        );
        return result != null && result > 0;
    }
}
