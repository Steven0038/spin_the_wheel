package com.amway.lottery.infrastructure.security;

import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.domain.model.User;
import com.amway.lottery.domain.model.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

/**
 * Stateless JWT 簽發與驗證器（HMAC-SHA256）。
 * 密鑰完全由外部環境變數 {@code JWT_SECRET} 注入，啟動時強制驗證長度 ≥ 32 bytes (256-bit)。
 */
@Component
public class JwtTokenProvider {

    private final LotteryProperties properties;
    private SecretKey signingKey;

    public JwtTokenProvider(LotteryProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void initKey() {
        String secret = properties.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET 必須透過環境變數設定且長度至少為 32 bytes (256-bit)");
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(User user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(properties.getJwt().getExpirationSeconds());

        return Jwts.builder()
                .issuer(properties.getJwt().getIssuer())
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("role", user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    public Optional<UserPrincipal> parseToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(properties.getJwt().getIssuer())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            Long userId = Long.valueOf(claims.getSubject());
            String username = claims.get("username", String.class);
            UserRole role = UserRole.valueOf(claims.get("role", String.class));
            return Optional.of(new UserPrincipal(userId, username, role));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    public long getExpirationSeconds() {
        return properties.getJwt().getExpirationSeconds();
    }
}
