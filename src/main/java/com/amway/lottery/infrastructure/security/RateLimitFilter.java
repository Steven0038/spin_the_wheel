package com.amway.lottery.infrastructure.security;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.ErrorResponse;
import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.infrastructure.observability.LotteryMetrics;
import com.amway.lottery.infrastructure.risk.DistributedRateLimiter;
import com.amway.lottery.infrastructure.risk.IpBlacklistService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.util.concurrent.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 第二層防禦：雙層限流（Google Guava 單機令牌桶 + Redis Lua 分散式單 IP 限流）+ 異常自動拉黑。
 *
 * <p>為何需要兩層限流？
 * <ul>
 *   <li><b>L1 Google Guava {@link RateLimiter}</b>：零網路開銷，在單一 Pod 入口保護 Tomcat 執行緒池與 JVM 不被瞬間尖峰擊垮。</li>
 *   <li><b>L2 Redis Lua 分散式限流</b>：跨 K8s 多副本共享單一 IP 訪問額度；若連續超限達閾值則自動觸發 IP 拉黑。</li>
 * </ul>
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final RateLimiter localRateLimiter;
    private final DistributedRateLimiter distributedRateLimiter;
    private final IpBlacklistService blacklistService;
    private final ClientIpResolver ipResolver;
    private final LotteryProperties properties;
    private final LotteryMetrics metrics;
    private final ObjectMapper objectMapper;

    public RateLimitFilter(
            DistributedRateLimiter distributedRateLimiter,
            IpBlacklistService blacklistService,
            ClientIpResolver ipResolver,
            LotteryProperties properties,
            LotteryMetrics metrics,
            ObjectMapper objectMapper
    ) {
        this.distributedRateLimiter = distributedRateLimiter;
        this.blacklistService = blacklistService;
        this.ipResolver = ipResolver;
        this.properties = properties;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
        this.localRateLimiter = RateLimiter.create(
                Math.max(1.0, properties.getRateLimit().getGuavaPermitsPerSecond()));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !properties.getRateLimit().isEnabled()
                || uri.startsWith("/actuator/")
                || uri.startsWith("/swagger-ui")
                || uri.startsWith("/v3/api-docs");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long timeoutMs = properties.getRateLimit().getGuavaAcquireTimeoutMs();

        // L1：單機 Google Guava 令牌桶保護
        if (!localRateLimiter.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
            metrics.recordSecurityBlock("guava_local_rate_limit");
            log.warn("觸發 L1 Guava 單機限流: uri={}", request.getRequestURI());
            writeTooManyRequests(response, 1);
            return;
        }

        // L2：跨 Pod 分散式單 IP 限流（Redis 異常時 Fail-Open，由 L1 Guava 保底不中斷服務）
        String clientIp = ipResolver.resolve(request);
        int windowSeconds = properties.getRateLimit().getPerIpWindowSeconds();
        int maxRequests = properties.getRateLimit().getPerIpMaxRequests();

        boolean allowed = true;
        try {
            allowed = distributedRateLimiter.allowRequest(
                    "lottery:ratelimit:ip:" + clientIp, windowSeconds, maxRequests);
        } catch (Exception ex) {
            log.warn("Redis 分散式限流檢查異常，降級依賴 L1 Guava 保護: {}", ex.getMessage());
        }

        if (!allowed) {
            metrics.recordSecurityBlock("distributed_ip_rate_limit");
            log.warn("觸發 L2 單 IP 分散式限流: ip={}, uri={}", clientIp, request.getRequestURI());
            try {
                blacklistService.recordRateLimitViolation(clientIp);
            } catch (Exception ex) {
                log.warn("記錄異常 IP 違規次數失敗: {}", ex.getMessage());
            }
            writeTooManyRequests(response, windowSeconds);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void writeTooManyRequests(HttpServletResponse response, int retryAfterSeconds) throws IOException {
        response.setStatus(ErrorCode.TOO_MANY_REQUESTS.httpStatus().value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(
                response.getWriter(),
                ErrorResponse.of(ErrorCode.TOO_MANY_REQUESTS, ErrorCode.TOO_MANY_REQUESTS.defaultMessage()));
    }
}
