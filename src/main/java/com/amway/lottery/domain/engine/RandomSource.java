package com.amway.lottery.domain.engine;

/**
 * 隨機源介面（Strategy Pattern）：
 * 生產環境注入密碼學安全的 {@link SecureRandomSource}，
 * 單元測試則可注入固定回傳值的 Stub，實現 100% 確定性的區間邊界測試。
 */
@FunctionalInterface
public interface RandomSource {

    /**
     * 回傳介於 {@code [0, bound)} 之間的均勻分布整數。
     */
    int nextInt(int bound);
}
