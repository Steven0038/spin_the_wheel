package com.amway.lottery.api.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {

    // 400 Bad Request
    INVALID_ARGUMENT(HttpStatus.BAD_REQUEST, "LOTTERY_4001", "請求參數不合法"),
    INVALID_PROBABILITY(HttpStatus.BAD_REQUEST, "LOTTERY_4002", "獎品機率配置錯誤"),
    INVALID_PRIZE_CONFIG(HttpStatus.BAD_REQUEST, "LOTTERY_4003", "獎品設定不合法"),
    INVALID_DRAW_COUNT(HttpStatus.BAD_REQUEST, "LOTTERY_4004", "抽獎次數超出單次允許範圍"),
    USER_DRAW_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST, "LOTTERY_4005", "已達本活動允許的最大抽獎次數"),
    CAMPAIGN_INACTIVE(HttpStatus.BAD_REQUEST, "LOTTERY_4006", "活動目前未開放"),
    CAMPAIGN_NOT_STARTED(HttpStatus.BAD_REQUEST, "LOTTERY_4007", "活動尚未開始"),
    CAMPAIGN_ENDED(HttpStatus.BAD_REQUEST, "LOTTERY_4008", "活動已結束"),
    MISSING_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST, "LOTTERY_4009", "缺少必備的 Idempotency-Key Header"),
    DUPLICATE_USERNAME(HttpStatus.CONFLICT, "LOTTERY_4091", "使用者名稱已被註冊"),

    // 401 / 403 Security
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "AUTH_4010", "未驗證或憑證無效"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "AUTH_4011", "帳號或密碼錯誤"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "AUTH_4030", "權限不足，無法執行此操作"),
    IP_BLACKLISTED(HttpStatus.FORBIDDEN, "SEC_4031", "來源 IP 已被列入安全黑名單"),
    GEO_REGION_BLOCKED(HttpStatus.FORBIDDEN, "SEC_4032", "您所在的地區目前不支援此服務"),

    // 404 Not Found
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND, "LOTTERY_4041", "找不到指定的抽獎活動"),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "LOTTERY_4042", "找不到指定的資源"),

    // 409 / 429 Concurrency & Rate Limiting
    DUPLICATE_REQUEST_IN_PROGRESS(HttpStatus.CONFLICT, "LOTTERY_4092", "相同請求正在處理中，請勿重複提交"),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "SEC_4290", "請求過於頻繁，請稍後再試"),
    USER_CONCURRENT_DRAW_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "LOTTERY_4291", "您有正在進行中的抽獎，請稍後再試"),

    // 500 / 503 Resilience
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SYS_5030", "系統繁忙或依賴服務暫時不可用，請稍後重試"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "SYS_5000", "系統發生非預期錯誤，請稍後再試");

    private final HttpStatus httpStatus;
    private final String code;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String code, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
