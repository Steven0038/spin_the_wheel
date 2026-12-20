package com.amway.lottery.infrastructure.concurrency;

import java.time.Duration;
import java.util.Optional;

/**
 * 分散式鎖埠（Hexagonal Architecture Port）：
 * 生產環境使用 Redis Lua 安全解鎖實作，單元/本地測試可無縫切換記憶體鎖。
 */
public interface DistributedLock {

    /**
     * 嘗試非阻塞取得鎖；成功回傳該次持有者的唯一 token，失敗回傳 empty。
     */
    Optional<String> tryLock(String key, Duration ttl);

    /**
     * 僅當鎖仍屬於指定 token 時安全釋放（防誤刪他人鎖）。
     */
    void unlock(String key, String token);
}
