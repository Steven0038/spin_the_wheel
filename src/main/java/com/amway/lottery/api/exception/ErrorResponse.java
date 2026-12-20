package com.amway.lottery.api.exception;

import org.slf4j.MDC;

import java.time.Instant;
import java.util.Map;

/**
 * 統一錯誤回應格式（遵循 OWASP A05：不外洩內部堆疊、SQL 或敏感細節）。
 */
public record ErrorResponse(
        String code,
        String message,
        Map<String, String> fieldErrors,
        String traceId,
        Instant timestamp
) {
    public static ErrorResponse of(ErrorCode errorCode, String message) {
        return new ErrorResponse(errorCode.code(), message, Map.of(), MDC.get("traceId"), Instant.now());
    }

    public static ErrorResponse of(ErrorCode errorCode, String message, Map<String, String> fieldErrors) {
        return new ErrorResponse(errorCode.code(), message, fieldErrors, MDC.get("traceId"), Instant.now());
    }
}
