package com.amway.lottery.domain.model;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * DDD Value Object：以萬分比整數（Basis Points, 10000 = 100.00%）表達中獎機率。
 *
 * <p>為什麼內部用整數萬分比而不用 double？
 * <ul>
 *   <li>完全杜絕 IEEE-754 浮點數誤差（如 {@code 0.1 + 0.2 = 0.30000000000000004} 導致總和校驗失真）。</li>
 *   <li>對外 API 仍接受直覺的百分比 {@link BigDecimal}（精確至小數點後兩位，如 {@code 12.50} 代表 12.50%）。</li>
 * </ul>
 */
public record ProbabilityBps(int value) {

    public static final int TOTAL_BPS = 10_000;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public ProbabilityBps {
        if (value < 0 || value > TOTAL_BPS) {
            throw new LotteryException(ErrorCode.INVALID_PROBABILITY,
                    "機率萬分比必須介於 0 ~ 10000，實際值: " + value);
        }
    }

    /**
     * 將外部百分比（0.00 ~ 100.00）精確轉換為整數萬分比。
     */
    public static ProbabilityBps fromPercentage(BigDecimal percentage) {
        if (percentage == null) {
            throw new LotteryException(ErrorCode.INVALID_PROBABILITY, "中獎機率不可為 null");
        }
        BigDecimal scaled = percentage.multiply(HUNDRED);
        if (scaled.stripTrailingZeros().scale() > 0) {
            throw new LotteryException(ErrorCode.INVALID_PROBABILITY,
                    "中獎機率最多支援至小數點後兩位（0.01%），實際值: " + percentage);
        }
        return new ProbabilityBps(scaled.intValueExact());
    }

    public BigDecimal toPercentage() {
        return BigDecimal.valueOf(value)
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
