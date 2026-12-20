package com.amway.lottery.infrastructure.risk;

import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.domain.model.IpBlacklistEntry;
import com.amway.lottery.infrastructure.persistence.IpBlacklistRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 異常 IP 黑名單管理服務（Redis O(1) 熱攔截 + PostgreSQL 持久化審計）。
 *
 * <p>架構取捨：刻意不額外引入第三套資料庫（MongoDB），
 * 由 Redis 承擔毫秒級熱攔截與異常計數器、PostgreSQL 承擔持久化黑名單與審計紀錄，
 * 在維持相同防禦力的同時大幅降低微服務維運複雜度。
 */
@Service
public class IpBlacklistService {

    private static final Logger log = LoggerFactory.getLogger(IpBlacklistService.class);

    private final IpBlacklistCache cache;
    private final IpBlacklistRepository repository;
    private final GeoIpService geoIpService;
    private final LotteryProperties properties;

    public IpBlacklistService(
            IpBlacklistCache cache,
            IpBlacklistRepository repository,
            GeoIpService geoIpService,
            LotteryProperties properties
    ) {
        this.cache = cache;
        this.repository = repository;
        this.geoIpService = geoIpService;
        this.properties = properties;
    }

    /**
     * 熱路徑查詢：優先檢查 Redis O(1) 黑名單，若 Redis 暫時異常則安全降級不阻塞正常流量。
     */
    public boolean isBlacklisted(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        try {
            return cache.isBlacklisted(ip);
        } catch (Exception ex) {
            log.warn("查詢 Redis IP 黑名單失敗，降級檢查 DB: {}", ex.getMessage());
            return repository.findByIpAddress(ip)
                    .map(entry -> entry.isActiveAt(Instant.now()))
                    .orElse(false);
        }
    }

    /**
     * 記錄單次限流違規；當單一 IP 異常次數達自動拉黑門檻時，自動封鎖並寫入持久化紀錄。
     */
    @Transactional
    public boolean recordRateLimitViolation(String ip) {
        int threshold = properties.getRateLimit().getAutoBanViolationThreshold();
        int windowSeconds = Math.max(properties.getRateLimit().getPerIpWindowSeconds(), 60);
        long violations = cache.incrementViolation(ip, Duration.ofSeconds(windowSeconds));

        if (violations >= threshold) {
            int banMinutes = properties.getRateLimit().getAutoBanMinutes();
            int permThreshold = properties.getRateLimit().getPermanentBanThreshold();
            String country = geoIpService.resolveCountryCode(ip).orElse(null);

            IpBlacklistEntry entry = repository.findByIpAddress(ip).orElse(null);
            boolean shouldBePermanent = entry != null && (entry.getViolationCount() + 1 >= permThreshold);
            Instant expiresAt = shouldBePermanent ? null : Instant.now().plus(Duration.ofMinutes(banMinutes));

            if (entry == null) {
                entry = new IpBlacklistEntry(ip, "超過頻率限制自動封鎖", country, shouldBePermanent, expiresAt);
            } else {
                entry.recordViolation("多次觸發頻率限制自動封鎖", country, shouldBePermanent, expiresAt);
            }
            repository.save(entry);

            if (shouldBePermanent) {
                cache.banPermanently(ip);
                log.warn("異常 IP {} 累計封鎖達門檻，已升級為永久黑名單", ip);
            } else {
                cache.ban(ip, Duration.ofMinutes(banMinutes));
                log.warn("異常 IP {} 連續觸發限流 {} 次，已自動封鎖 {} 分鐘", ip, violations, banMinutes);
            }
            return true;
        }
        return false;
    }

    /**
     * 管理員手動拉黑 IP（支援臨時 TTL 或永久封鎖）。
     */
    @Transactional
    public IpBlacklistEntry banIp(String ip, String reason, boolean permanent, Integer durationMinutes) {
        String country = geoIpService.resolveCountryCode(ip).orElse(null);
        int minutes = (durationMinutes != null && durationMinutes > 0)
                ? durationMinutes
                : properties.getRateLimit().getAutoBanMinutes();
        Instant expiresAt = permanent ? null : Instant.now().plus(Duration.ofMinutes(minutes));

        IpBlacklistEntry entry = repository.findByIpAddress(ip).orElse(null);
        if (entry == null) {
            entry = new IpBlacklistEntry(ip, reason, country, permanent, expiresAt);
        } else {
            entry.recordViolation(reason, country, permanent, expiresAt);
        }
        IpBlacklistEntry saved = repository.save(entry);

        if (saved.isPermanent()) {
            cache.banPermanently(ip);
        } else {
            cache.ban(ip, Duration.ofMinutes(minutes));
        }
        return saved;
    }

    /**
     * 管理員解除 IP 黑名單（同步清理 Redis 與 PostgreSQL）。
     */
    @Transactional
    public void unbanIp(String ip) {
        repository.deleteByIpAddress(ip);
        cache.unban(ip);
    }

    @Transactional(readOnly = true)
    public List<IpBlacklistEntry> listAll() {
        return repository.findAllByOrderByUpdatedAtDesc();
    }
}
