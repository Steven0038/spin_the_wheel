package com.amway.lottery.infrastructure.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * 真實用戶 IP 解析器：
 * 在 AWS ALB / Nginx 反向代理後，優先解析 {@code X-Forwarded-For} 的最左端客戶端 IP，
 * 若不存在則退回 {@code request.getRemoteAddr()}，並去除空白與異常格式。
 */
@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String firstIp = xff.split(",")[0].trim();
            if (!firstIp.isEmpty() && firstIp.length() <= 64) {
                return firstIp;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank() && realIp.length() <= 64) {
            return realIp.trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }
}
