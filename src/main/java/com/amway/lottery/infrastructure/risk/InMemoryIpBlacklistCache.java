package com.amway.lottery.infrastructure.risk;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnProperty(name = "lottery.redis.enabled", havingValue = "false")
public class InMemoryIpBlacklistCache implements IpBlacklistCache {

    private record WindowCounter(long count, Instant expiresAt) {}

    private final Set<String> permanentSet = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Instant> tempBans = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, WindowCounter> violations = new ConcurrentHashMap<>();

    @Override
    public boolean isBlacklisted(String ip) {
        if (permanentSet.contains(ip)) {
            return true;
        }
        Instant exp = tempBans.get(ip);
        if (exp != null && exp.isAfter(Instant.now())) {
            return true;
        }
        tempBans.remove(ip);
        return false;
    }

    @Override
    public void ban(String ip, Duration ttl) {
        tempBans.put(ip, Instant.now().plus(ttl));
    }

    @Override
    public void banPermanently(String ip) {
        permanentSet.add(ip);
        tempBans.remove(ip);
    }

    @Override
    public void unban(String ip) {
        permanentSet.remove(ip);
        tempBans.remove(ip);
        violations.remove(ip);
    }

    @Override
    public long incrementViolation(String ip, Duration window) {
        Instant now = Instant.now();
        WindowCounter updated = violations.compute(ip, (k, existing) -> {
            if (existing == null || !existing.expiresAt().isAfter(now)) {
                return new WindowCounter(1, now.plus(window));
            }
            return new WindowCounter(existing.count() + 1, existing.expiresAt());
        });
        return updated.count();
    }

    public void clearAll() {
        permanentSet.clear();
        tempBans.clear();
        violations.clear();
    }
}
