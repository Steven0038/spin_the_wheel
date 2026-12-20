package com.amway.lottery.infrastructure.risk;

/**
 * L2 分散式限流埠（跨 K8s Pod 共享限流額度）。
 */
public interface DistributedRateLimiter {

    /**
     * 檢查指定 key 在 {@code windowSeconds} 秒內是否仍在 {@code maxRequests} 上限內。
     *
     * @return {@code true} 放行；{@code false} 觸發限流 (429)
     */
    boolean allowRequest(String key, int windowSeconds, int maxRequests);
}
