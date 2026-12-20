package com.amway.lottery.api.exception;

import org.slf4j.MDC;

import java.time.Instant;

/**
 * 統一成功回應格式，內含 {@code traceId} 供分散式追蹤與 RCA。
 */
public record ApiResponse<T>(
        String code,
        String message,
        T data,
        String traceId,
        Instant timestamp
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "success", data, MDC.get("traceId"), Instant.now());
    }

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>("OK", message, data, MDC.get("traceId"), Instant.now());
    }
}
