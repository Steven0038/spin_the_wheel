package com.amway.lottery.infrastructure.concurrency;

import java.time.Duration;
import java.util.Optional;

/**
 * 冪等性儲存介面（防重複抽獎與重試重複扣次）：
 * 支援三態轉換：未存在 → {@code PROCESSING} → {@code COMPLETED(json)}。
 */
public interface IdempotencyStore {

    enum AcquireStatus {
        ACQUIRED,
        IN_PROGRESS,
        COMPLETED
    }

    record AcquireResult(AcquireStatus status, String cachedPayload) {}

    AcquireResult tryAcquire(String key, Duration processingTtl);

    void markCompleted(String key, String responseJson, Duration completedTtl);

    void releaseOnFailure(String key);

    Optional<String> getCompletedPayload(String key);
}
