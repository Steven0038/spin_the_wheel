package com.amway.lottery.application.command;

import com.amway.lottery.api.dto.DrawResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.infrastructure.cache.CampaignCacheService;
import com.amway.lottery.infrastructure.concurrency.DistributedLock;
import com.amway.lottery.infrastructure.concurrency.IdempotencyStore;
import com.amway.lottery.infrastructure.observability.LotteryMetrics;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * CQRS Command Side：高併發抽獎協調服務。
 *
 * <p>整合四道並發保護防線：
 * <ol>
 *   <li><b>Resilience4j Bulkhead</b>：限制單 Pod 同時進入抽獎交易的執行緒數，避免打爆 HikariCP 連線池。</li>
 *   <li><b>Resilience4j CircuitBreaker（Fail-Closed）</b>：若 Redis 鎖與冪等服務故障，拒絕寫入並回 503 保護核心帳務。</li>
 *   <li><b>Idempotency-Key 防重複抽獎</b>：同一個 requestId 併發連點回 409，完成後重試直接回傳快取結果不重扣次數。</li>
 *   <li><b>用戶級分散式鎖</b>：僅鎖定 {@code campaignId + userId}，序列化同一用戶多裝置並發但不阻塞其他用戶。</li>
 * </ol>
 */
@Service
public class LotteryDrawCommandService {

    private static final Logger log = LoggerFactory.getLogger(LotteryDrawCommandService.class);

    private final IdempotencyStore idempotencyStore;
    private final DistributedLock distributedLock;
    private final LotteryDrawTransactionExecutor transactionExecutor;
    private final CampaignCacheService campaignCacheService;
    private final LotteryProperties properties;
    private final LotteryMetrics metrics;
    private final ObjectMapper objectMapper;

    public LotteryDrawCommandService(
            IdempotencyStore idempotencyStore,
            DistributedLock distributedLock,
            LotteryDrawTransactionExecutor transactionExecutor,
            CampaignCacheService campaignCacheService,
            LotteryProperties properties,
            LotteryMetrics metrics,
            ObjectMapper objectMapper
    ) {
        this.idempotencyStore = idempotencyStore;
        this.distributedLock = distributedLock;
        this.transactionExecutor = transactionExecutor;
        this.campaignCacheService = campaignCacheService;
        this.properties = properties;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
    }

    @Bulkhead(name = "lotteryDraw")
    @CircuitBreaker(name = "redisDrawGuard", fallbackMethod = "drawFailClosedFallback")
    public DrawResponse draw(
            Long campaignId,
            Long userId,
            int drawCount,
            String idempotencyKey,
            String clientIp
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new LotteryException(ErrorCode.MISSING_IDEMPOTENCY_KEY);
        }
        String normalizedRequestId = idempotencyKey.trim();

        return metrics.recordDrawLatency(() ->
                executeWithIdempotencyAndLock(campaignId, userId, drawCount, normalizedRequestId, clientIp));
    }

    private DrawResponse executeWithIdempotencyAndLock(
            Long campaignId,
            Long userId,
            int drawCount,
            String requestId,
            String clientIp
    ) {
        String idemKey = "lottery:idem:" + campaignId + ":" + userId + ":" + requestId;
        Duration lockTtl = Duration.ofMillis(properties.getRedis().getLockTtlMs());
        Duration completedTtl = Duration.ofSeconds(properties.getRedis().getIdempotencyTtlSeconds());

        // 1. 冪等性防重檢查
        IdempotencyStore.AcquireResult idem = idempotencyStore.tryAcquire(idemKey, lockTtl);
        if (idem.status() == IdempotencyStore.AcquireStatus.COMPLETED) {
            return deserializeDrawResponse(idem.cachedPayload());
        }
        if (idem.status() == IdempotencyStore.AcquireStatus.IN_PROGRESS) {
            throw new LotteryException(ErrorCode.DUPLICATE_REQUEST_IN_PROGRESS);
        }

        // 2. 取得用戶活動級分散式鎖（避免同一用戶同時發起多個不同 requestId 繞過配額）
        String userLockKey = "lottery:lock:user:" + campaignId + ":" + userId;
        Optional<String> lockToken = distributedLock.tryLock(userLockKey, lockTtl);
        if (lockToken.isEmpty()) {
            idempotencyStore.releaseOnFailure(idemKey);
            throw new LotteryException(ErrorCode.USER_CONCURRENT_DRAW_LOCKED);
        }

        try {
            // 3. 呼叫內層 @Transactional Bean，確保 DB Commit 完成後才在 finally 釋放鎖
            DrawResponse response = transactionExecutor.executeAtomicDraw(
                    campaignId, userId, drawCount, requestId, clientIp);

            // 4. 寫入冪等完成結果並主動失效活動快取以更新即時剩餘庫存
            idempotencyStore.markCompleted(idemKey, serializeDrawResponse(response), completedTtl);
            boolean anyPhysicalWon = response.results().stream().anyMatch(r -> !r.consolation());
            if (anyPhysicalWon) {
                campaignCacheService.evict(campaignId);
            }
            return response;
        } catch (RuntimeException ex) {
            // 交易失敗（例如配額不足、活動結束）立即釋放冪等佔位，讓用戶修正後可重新嘗試
            idempotencyStore.releaseOnFailure(idemKey);
            throw ex;
        } finally {
            distributedLock.unlock(userLockKey, lockToken.get());
        }
    }

    /**
     * 核心寫入路徑熔斷降級（Fail-Closed）：
     * 業務異常直接向上透傳；若屬 Redis/系統故障導致熔斷，明確回傳 503 保護帳務一致性。
     * 宣告為 public 以避免高併發下 Resilience4j 反射呼叫 private fallback 時產生 setAccessible 競態。
     */
    @SuppressWarnings("unused")
    public DrawResponse drawFailClosedFallback(
            Long campaignId,
            Long userId,
            int drawCount,
            String idempotencyKey,
            String clientIp,
            Throwable ex
    ) {
        if (ex instanceof LotteryException le) {
            throw le;
        }
        log.error("抽獎核心防護層異常或已觸發熔斷 (campaignId={}, userId={}): {}", campaignId, userId, ex.getMessage());
        throw new LotteryException(ErrorCode.SERVICE_UNAVAILABLE, "抽獎服務繁忙或分散式鎖暫時不可用，請稍後重試");
    }

    private String serializeDrawResponse(DrawResponse response) {
        try {
            return objectMapper.writeValueAsString(response);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化抽獎結果失敗", ex);
        }
    }

    private DrawResponse deserializeDrawResponse(String json) {
        try {
            return objectMapper.readValue(json, DrawResponse.class);
        } catch (Exception ex) {
            throw new IllegalStateException("反序列化冪等抽獎結果失敗", ex);
        }
    }
}
