package com.amway.lottery.infrastructure.concurrency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis 分散式鎖：
 * <ul>
 *   <li>加鎖：{@code SET key token NX PX ttl} 單指令原子完成互斥與過期時間，防死鎖。</li>
 *   <li>解鎖：使用 {@code lua/release_lock.lua} 原子比對 token 後才刪除，防 GC 停頓導致鎖超時後誤刪新鎖。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisDistributedLock implements DistributedLock {

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<Long> releaseLockScript;

    public RedisDistributedLock(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
        this.releaseLockScript = new DefaultRedisScript<>();
        this.releaseLockScript.setLocation(new ClassPathResource("lua/release_lock.lua"));
        this.releaseLockScript.setResultType(Long.class);
    }

    @Override
    public Optional<String> tryLock(String key, Duration ttl) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(key, token, ttl);
        return Boolean.TRUE.equals(acquired) ? Optional.of(token) : Optional.empty();
    }

    @Override
    public void unlock(String key, String token) {
        redisTemplate.execute(releaseLockScript, List.of(key), token);
    }
}
