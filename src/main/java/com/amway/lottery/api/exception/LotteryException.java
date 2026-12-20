package com.amway.lottery.api.exception;

public class LotteryException extends RuntimeException {

    private final ErrorCode errorCode;

    public LotteryException(ErrorCode errorCode) {
        super(errorCode.defaultMessage());
        this.errorCode = errorCode;
    }

    public LotteryException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
