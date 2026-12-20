package com.amway.lottery.infrastructure.risk;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "true", matchIfMissing = true)
public class RedisIpBlacklistCache implements IpBlacklistCache {

    private static final String TEMP_BAN_PREFIX = "lottery:ban:ip:";
    private static final String PERMANENT_BAN_SET = "lottery:blacklist:ip:permanent";
    private static final String VIOLATION_PREFIX = "lottery:violation:ip:";

    private final StringRedisTemplate redisTemplate;

    public RedisIpBlacklistCache(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public boolean isBlacklisted(String ip) {
        Boolean perm = redisTemplate.opsForSet().isMember(PERMANENT_BAN_SET, ip);
        if (Boolean.TRUE.equals(perm)) {
            return true;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(TEMP_BAN_PREFIX + ip));
    }

    @Override
    public void ban(String ip, Duration ttl) {
        redisTemplate.opsForValue().set(TEMP_BAN_PREFIX + ip, "1", ttl);
    }

    @Override
    public void banPermanently(String ip) {
        redisTemplate.opsForSet().add(PERMANENT_BAN_SET, ip);
        redisTemplate.delete(TEMP_BAN_PREFIX + ip);
    }

    @Override
    public void unban(String ip) {
        redisTemplate.opsForSet().remove(PERMANENT_BAN_SET, ip);
        redisTemplate.delete(TEMP_BAN_PREFIX + ip);
        redisTemplate.delete(VIOLATION_PREFIX + ip);
    }

    @Override
    public long incrementViolation(String ip, Duration window) {
        String key = VIOLATION_PREFIX + ip;
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1L) {
            redisTemplate.expire(key, window);
        }
        return count != null ? count : 1L;
    }
}
