package com.amway.lottery.infrastructure.security;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.ErrorResponse;
import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.infrastructure.observability.LotteryMetrics;
import com.amway.lottery.infrastructure.risk.GeoIpService;
import com.amway.lottery.infrastructure.risk.IpBlacklistService;
import com.fasterxml.jackson.databind.ObjectMapper;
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

/**
 * 第一層防禦：異常 IP 黑名單 (Redis O(1)) + MaxMind GeoIP2 特定地區封鎖。
 * 成本最低、最先執行，於進入認證與資料庫前即攔截惡意與封鎖地區來源。
 */
public class IpSecurityFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IpSecurityFilter.class);

    private final ClientIpResolver ipResolver;
    private final IpBlacklistService blacklistService;
    private final GeoIpService geoIpService;
    private final LotteryProperties properties;
    private final LotteryMetrics metrics;
    private final ObjectMapper objectMapper;

    public IpSecurityFilter(
            ClientIpResolver ipResolver,
            IpBlacklistService blacklistService,
            GeoIpService geoIpService,
            LotteryProperties properties,
            LotteryMetrics metrics,
            ObjectMapper objectMapper
    ) {
        this.ipResolver = ipResolver;
        this.blacklistService = blacklistService;
        this.geoIpService = geoIpService;
        this.properties = properties;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        // K8s 探針與 ALB 健康檢查絕不可被風控過濾器誤擋
        return !properties.getRisk().isIpFilterEnabled() || uri.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String clientIp = ipResolver.resolve(request);

        if (blacklistService.isBlacklisted(clientIp)) {
            metrics.recordSecurityBlock("ip_blacklist");
            log.warn("拒絕黑名單 IP 請求: ip={}, uri={}", clientIp, request.getRequestURI());
            writeError(response, ErrorCode.IP_BLACKLISTED);
            return;
        }

        if (geoIpService.isBlockedRegion(clientIp)) {
            metrics.recordSecurityBlock("geo_blocked");
            log.warn("拒絕封鎖地區 IP 請求: ip={}, uri={}", clientIp, request.getRequestURI());
            writeError(response, ErrorCode.GEO_REGION_BLOCKED);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ErrorResponse.of(errorCode, errorCode.defaultMessage()));
    }
}
