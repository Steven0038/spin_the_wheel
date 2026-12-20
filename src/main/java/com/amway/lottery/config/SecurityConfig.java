package com.amway.lottery.config;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.ErrorResponse;
import com.amway.lottery.infrastructure.observability.LotteryMetrics;
import com.amway.lottery.infrastructure.risk.DistributedRateLimiter;
import com.amway.lottery.infrastructure.risk.GeoIpService;
import com.amway.lottery.infrastructure.risk.IpBlacklistService;
import com.amway.lottery.infrastructure.security.ClientIpResolver;
import com.amway.lottery.infrastructure.security.IpSecurityFilter;
import com.amway.lottery.infrastructure.security.JwtAuthenticationFilter;
import com.amway.lottery.infrastructure.security.JwtTokenProvider;
import com.amway.lottery.infrastructure.security.RateLimitFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Spring Security 6 無狀態安全配置（落地 OWASP Top 10）：
 * <ul>
 *   <li>無狀態 Session ({@code STATELESS}) 配合 JWT，滿足 K8s 水平擴展需求。</li>
 *   <li>顯式過濾器順序：{@code IpSecurityFilter} → {@code RateLimitFilter} → {@code JwtAuthenticationFilter}。</li>
 *   <li>預設拒絕 (Deny-by-Default) 搭配 RBAC 權限分級與 OWASP HTTP 安全標頭。</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ClientIpResolver ipResolver,
            IpBlacklistService blacklistService,
            GeoIpService geoIpService,
            DistributedRateLimiter distributedRateLimiter,
            JwtTokenProvider jwtTokenProvider,
            LotteryProperties properties,
            LotteryMetrics metrics,
            ObjectMapper objectMapper
    ) throws Exception {
        IpSecurityFilter ipSecurityFilter = new IpSecurityFilter(
                ipResolver, blacklistService, geoIpService, properties, metrics, objectMapper);
        RateLimitFilter rateLimitFilter = new RateLimitFilter(
                distributedRateLimiter, blacklistService, ipResolver, properties, metrics, objectMapper);
        JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtTokenProvider);

        http
                // 前後端分離 Stateless JWT API，無需 Cookie CSRF Token
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // OWASP A05 安全標頭
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::deny)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/",
                                "/index.html",
                                "/favicon.ico",
                                "/api/v1/auth/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/prometheus"
                        ).permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/**").hasAnyRole("USER", "ADMIN")
                        .anyRequest().authenticated()
                )
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(ErrorCode.UNAUTHORIZED.httpStatus().value());
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            objectMapper.writeValue(response.getWriter(),
                                    ErrorResponse.of(ErrorCode.UNAUTHORIZED, ErrorCode.UNAUTHORIZED.defaultMessage()));
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            response.setStatus(ErrorCode.FORBIDDEN.httpStatus().value());
                            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                            objectMapper.writeValue(response.getWriter(),
                                    ErrorResponse.of(ErrorCode.FORBIDDEN, ErrorCode.FORBIDDEN.defaultMessage()));
                        })
                )
                // 嚴格防禦鏈順序：黑名單/GeoIP -> 雙層限流 -> JWT 認證
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, JwtAuthenticationFilter.class)
                .addFilterBefore(ipSecurityFilter, RateLimitFilter.class);

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Request-Id"));
        config.setExposedHeaders(List.of("X-Request-Id", "Retry-After"));
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
