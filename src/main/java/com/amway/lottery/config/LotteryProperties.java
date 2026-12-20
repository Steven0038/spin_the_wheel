package com.amway.lottery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 集中式外部化設定（所有參數皆可由環境變數 / K8s ConfigMap / Secret 覆寫）。
 */
@ConfigurationProperties(prefix = "lottery")
public class LotteryProperties {

    private RedisConfigProps redis = new RedisConfigProps();
    private JwtProps jwt = new JwtProps();
    private CacheProps cache = new CacheProps();
    private RateLimitProps rateLimit = new RateLimitProps();
    private SecurityRiskProps risk = new SecurityRiskProps();
    private BootstrapProps bootstrap = new BootstrapProps();

    public RedisConfigProps getRedis() { return redis; }
    public void setRedis(RedisConfigProps redis) { this.redis = redis; }
    public JwtProps getJwt() { return jwt; }
    public void setJwt(JwtProps jwt) { this.jwt = jwt; }
    public CacheProps getCache() { return cache; }
    public void setCache(CacheProps cache) { this.cache = cache; }
    public RateLimitProps getRateLimit() { return rateLimit; }
    public void setRateLimit(RateLimitProps rateLimit) { this.rateLimit = rateLimit; }
    public SecurityRiskProps getRisk() { return risk; }
    public void setRisk(SecurityRiskProps risk) { this.risk = risk; }
    public BootstrapProps getBootstrap() { return bootstrap; }
    public void setBootstrap(BootstrapProps bootstrap) { this.bootstrap = bootstrap; }

    public static class RedisConfigProps {
        private boolean enabled = true;
        private long lockTtlMs = 10_000;
        private long idempotencyTtlSeconds = 86_400;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public long getLockTtlMs() { return lockTtlMs; }
        public void setLockTtlMs(long lockTtlMs) { this.lockTtlMs = lockTtlMs; }
        public long getIdempotencyTtlSeconds() { return idempotencyTtlSeconds; }
        public void setIdempotencyTtlSeconds(long idempotencyTtlSeconds) { this.idempotencyTtlSeconds = idempotencyTtlSeconds; }
    }

    public static class JwtProps {
        private String secret;
        private long expirationSeconds = 3600;
        private String issuer = "amway-spin-the-wheel";

        public String getSecret() { return secret; }
        public void setSecret(String secret) { this.secret = secret; }
        public long getExpirationSeconds() { return expirationSeconds; }
        public void setExpirationSeconds(long expirationSeconds) { this.expirationSeconds = expirationSeconds; }
        public String getIssuer() { return issuer; }
        public void setIssuer(String issuer) { this.issuer = issuer; }
    }

    public static class CacheProps {
        private long campaignTtlSeconds = 300;
        private long nullTtlSeconds = 60;

        public long getCampaignTtlSeconds() { return campaignTtlSeconds; }
        public void setCampaignTtlSeconds(long campaignTtlSeconds) { this.campaignTtlSeconds = campaignTtlSeconds; }
        public long getNullTtlSeconds() { return nullTtlSeconds; }
        public void setNullTtlSeconds(long nullTtlSeconds) { this.nullTtlSeconds = nullTtlSeconds; }
    }

    public static class RateLimitProps {
        private boolean enabled = true;
        /** L1 單機 Guava RateLimiter 每秒核發令牌數 */
        private double guavaPermitsPerSecond = 200.0;
        /** L1 單機 Guava tryAcquire 最大等待毫秒數 */
        private long guavaAcquireTimeoutMs = 100;
        /** L2 分散式單 IP 視窗長度（秒） */
        private int perIpWindowSeconds = 60;
        /** L2 分散式單 IP 視窗內最大請求數 */
        private int perIpMaxRequests = 120;
        /** 單一 IP 觸發限流幾次後自動拉黑 */
        private int autoBanViolationThreshold = 5;
        /** 自動拉黑持續分鐘數 */
        private int autoBanMinutes = 30;
        /** 累計封鎖幾次後升級為永久黑名單 */
        private int permanentBanThreshold = 3;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public double getGuavaPermitsPerSecond() { return guavaPermitsPerSecond; }
        public void setGuavaPermitsPerSecond(double guavaPermitsPerSecond) { this.guavaPermitsPerSecond = guavaPermitsPerSecond; }
        public long getGuavaAcquireTimeoutMs() { return guavaAcquireTimeoutMs; }
        public void setGuavaAcquireTimeoutMs(long guavaAcquireTimeoutMs) { this.guavaAcquireTimeoutMs = guavaAcquireTimeoutMs; }
        public int getPerIpWindowSeconds() { return perIpWindowSeconds; }
        public void setPerIpWindowSeconds(int perIpWindowSeconds) { this.perIpWindowSeconds = perIpWindowSeconds; }
        public int getPerIpMaxRequests() { return perIpMaxRequests; }
        public void setPerIpMaxRequests(int perIpMaxRequests) { this.perIpMaxRequests = perIpMaxRequests; }
        public int getAutoBanViolationThreshold() { return autoBanViolationThreshold; }
        public void setAutoBanViolationThreshold(int autoBanViolationThreshold) { this.autoBanViolationThreshold = autoBanViolationThreshold; }
        public int getAutoBanMinutes() { return autoBanMinutes; }
        public void setAutoBanMinutes(int autoBanMinutes) { this.autoBanMinutes = autoBanMinutes; }
        public int getPermanentBanThreshold() { return permanentBanThreshold; }
        public void setPermanentBanThreshold(int permanentBanThreshold) { this.permanentBanThreshold = permanentBanThreshold; }
    }

    public static class SecurityRiskProps {
        private boolean ipFilterEnabled = true;
        private boolean geoIpEnabled = true;
        /** MaxMind GeoLite2 .mmdb 外部掛載路徑（優先）或 classpath 路徑 */
        private String geoIpDbPath = "";
        /** 封鎖的 ISO 國家代碼清單（例如 KP, IR） */
        private List<String> blockedCountries = new ArrayList<>();

        public boolean isIpFilterEnabled() { return ipFilterEnabled; }
        public void setIpFilterEnabled(boolean ipFilterEnabled) { this.ipFilterEnabled = ipFilterEnabled; }
        public boolean isGeoIpEnabled() { return geoIpEnabled; }
        public void setGeoIpEnabled(boolean geoIpEnabled) { this.geoIpEnabled = geoIpEnabled; }
        public String getGeoIpDbPath() { return geoIpDbPath; }
        public void setGeoIpDbPath(String geoIpDbPath) { this.geoIpDbPath = geoIpDbPath; }
        public List<String> getBlockedCountries() { return blockedCountries; }
        public void setBlockedCountries(List<String> blockedCountries) { this.blockedCountries = blockedCountries; }
    }

    public static class BootstrapProps {
        private String adminUsername = "";
        private String adminPassword = "";

        public String getAdminUsername() { return adminUsername; }
        public void setAdminUsername(String adminUsername) { this.adminUsername = adminUsername; }
        public String getAdminPassword() { return adminPassword; }
        public void setAdminPassword(String adminPassword) { this.adminPassword = adminPassword; }
    }
}
