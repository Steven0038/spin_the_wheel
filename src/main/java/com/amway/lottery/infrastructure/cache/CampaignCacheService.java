package com.amway.lottery.infrastructure.cache;

import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.dto.PrizeResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.config.LotteryProperties;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.infrastructure.concurrency.DistributedLock;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.PrizeRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Redis 集中式快取服務（Cache-Aside Pattern + 三大快取防護 + Resilience4j 熔斷降級）：
 * <ul>
 *   <li><b>防快取穿透</b>：查無活動時寫入短 TTL 空值標記 ({@code __NULL__})。</li>
 *   <li><b>防快取擊穿</b>：快取未命中時使用 Redis 互斥鎖單執行緒回源 PostgreSQL。</li>
 *   <li><b>防快取雪崩</b>：基礎 TTL 加上 ±20% 隨機抖動，錯開過期尖峰。</li>
 *   <li><b>熔斷降級 (Fail-Open)</b>：Redis 異常或熔斷開啟時自動降級直接查詢 PostgreSQL，確保查詢端點高可用。</li>
 * </ul>
 */
@Service
public class CampaignCacheService {

    private static final Logger log = LoggerFactory.getLogger(CampaignCacheService.class);
    private static final String KEY_PREFIX = "lottery:cache:campaign:";
    private static final String LOCK_PREFIX = "lottery:cache:lock:campaign:";
    private static final String NULL_SENTINEL = "__NULL__";

    private final CampaignCacheStore cacheStore;
    private final DistributedLock distributedLock;
    private final CampaignRepository campaignRepository;
    private final PrizeRepository prizeRepository;
    private final LotteryProperties properties;
    private final ObjectMapper objectMapper;

    public CampaignCacheService(
            CampaignCacheStore cacheStore,
            DistributedLock distributedLock,
            CampaignRepository campaignRepository,
            PrizeRepository prizeRepository,
            LotteryProperties properties,
            ObjectMapper objectMapper
    ) {
        this.cacheStore = cacheStore;
        this.distributedLock = distributedLock;
        this.campaignRepository = campaignRepository;
        this.prizeRepository = prizeRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @CircuitBreaker(name = "redisCache", fallbackMethod = "loadFromDatabaseFallback")
    public CampaignDetailResponse getCampaignDetail(Long campaignId) {
        String key = KEY_PREFIX + campaignId;
        Optional<String> cached = cacheStore.get(key);
        if (cached.isPresent()) {
            return parseCachedOrThrowNotFound(cached.get(), campaignId);
        }

        // 防擊穿：嘗試取得回源互斥鎖
        String lockKey = LOCK_PREFIX + campaignId;
        Optional<String> token = distributedLock.tryLock(lockKey, Duration.ofSeconds(3));
        if (token.isEmpty()) {
            // 未搶到鎖的請求直接回源一次讀取（避免無謂自旋阻塞執行緒）
            return loadFromDatabase(campaignId);
        }

        try {
            // Double-check：取得鎖後再查一次快取
            Optional<String> recheck = cacheStore.get(key);
            if (recheck.isPresent()) {
                return parseCachedOrThrowNotFound(recheck.get(), campaignId);
            }

            Optional<Campaign> campaignOpt = campaignRepository.findById(campaignId);
            if (campaignOpt.isEmpty()) {
                // 防穿透：寫入短 TTL 空值標記
                cacheStore.set(key, NULL_SENTINEL, Duration.ofSeconds(properties.getCache().getNullTtlSeconds()));
                throw new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND);
            }

            CampaignDetailResponse detail = buildDetail(campaignOpt.get());
            cacheStore.set(key, serialize(detail), withJitter(properties.getCache().getCampaignTtlSeconds()));
            return detail;
        } finally {
            distributedLock.unlock(lockKey, token.get());
        }
    }

    /**
     * 當 Admin 動態修改活動或獎品配置，或抽獎消耗庫存後立即刪除快取，確保 K8s 多 Pod 天然強一致。
     */
    public void evict(Long campaignId) {
        try {
            cacheStore.delete(KEY_PREFIX + campaignId);
        } catch (Exception ex) {
            log.warn("刪除活動快取失敗 (campaignId={}): {}", campaignId, ex.getMessage());
        }
    }

    /**
     * Resilience4j 熔斷降級方法（Fail-Open）：Redis 異常時直接讀取 PostgreSQL。
     * 宣告為 public 以避免高併發下 Resilience4j 反射呼叫 private fallback 時產生 setAccessible 競態。
     */
    @SuppressWarnings("unused")
    public CampaignDetailResponse loadFromDatabaseFallback(Long campaignId, Throwable ex) {
        if (ex instanceof LotteryException le) {
            throw le;
        }
        log.warn("Redis 快取層異常或已熔斷，降級直讀 PostgreSQL (campaignId={}): {}", campaignId, ex.getMessage());
        return loadFromDatabase(campaignId);
    }

    private CampaignDetailResponse loadFromDatabase(Long campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND));
        return buildDetail(campaign);
    }

    private CampaignDetailResponse buildDetail(Campaign campaign) {
        List<PrizeResponse> prizes = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(campaign.getId())
                .stream()
                .map(PrizeResponse::from)
                .toList();
        return CampaignDetailResponse.from(campaign, prizes, null);
    }

    private CampaignDetailResponse parseCachedOrThrowNotFound(String raw, Long campaignId) {
        if (NULL_SENTINEL.equals(raw)) {
            throw new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND);
        }
        try {
            return objectMapper.readValue(raw, CampaignDetailResponse.class);
        } catch (Exception ex) {
            log.warn("反序列化活動快取失敗，重新回源載入 (campaignId={})", campaignId);
            return loadFromDatabase(campaignId);
        }
    }

    private String serialize(CampaignDetailResponse detail) {
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化活動快取失敗", ex);
        }
    }

    /**
     * 防雪崩：在基礎 TTL 上加入 ±20% 隨機抖動。
     */
    private Duration withJitter(long baseSeconds) {
        long safeBase = Math.max(10L, baseSeconds);
        long jitterRange = Math.max(1L, safeBase / 5);
        long offset = ThreadLocalRandom.current().nextLong(-jitterRange, jitterRange + 1);
        return Duration.ofSeconds(Math.max(5L, safeBase + offset));
    }
}
