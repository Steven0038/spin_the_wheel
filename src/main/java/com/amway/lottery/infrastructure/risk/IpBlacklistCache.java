package com.amway.lottery.infrastructure.risk;

import java.time.Duration;

/**
 * 高速 IP 黑名單與違規計數快取埠（Redis O(1) 熱攔截 / 測試期記憶體實作）。
 */
public interface IpBlacklistCache {

    boolean isBlacklisted(String ip);

    void ban(String ip, Duration ttl);

    void banPermanently(String ip);

    void unban(String ip);

    /**
     * 累加單一 IP 在指定時間視窗內的異常/限流違規次數並回傳最新計數。
     */
    long incrementViolation(String ip, Duration window);
}
