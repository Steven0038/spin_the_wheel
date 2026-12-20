package com.amway.lottery.application.command;

import com.amway.lottery.api.dto.DrawItemResponse;
import com.amway.lottery.api.dto.DrawResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.engine.DrawEngine;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.DrawRecord;
import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.UserDrawQuota;
import com.amway.lottery.infrastructure.observability.LotteryMetrics;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.DrawRecordRepository;
import com.amway.lottery.infrastructure.persistence.PrizeRepository;
import com.amway.lottery.infrastructure.persistence.UserDrawQuotaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 抽獎核心 ACID 交易執行器（刻意與外層分散式鎖 {@link LotteryDrawCommandService} 拆分為不同 Bean）。
 *
 * <p>為什麼要拆成內外兩個 Bean？
 * <ul>
 *   <li>確保執行順序嚴格為：{@code 取得 Redis 鎖 → 開啟 DB 交易 → 扣配額/扣庫存/寫紀錄 → Commit DB → 釋放 Redis 鎖}。</li>
 *   <li>若把 {@code @Transactional} 與加解鎖寫在同一個方法內，解鎖會發生在交易 Commit 之前，高併發下會出現髒讀視窗。</li>
 * </ul>
 */
@Service
public class LotteryDrawTransactionExecutor {

    private final CampaignRepository campaignRepository;
    private final PrizeRepository prizeRepository;
    private final UserDrawQuotaRepository quotaRepository;
    private final DrawRecordRepository drawRecordRepository;
    private final DrawEngine drawEngine;
    private final LotteryMetrics metrics;

    public LotteryDrawTransactionExecutor(
            CampaignRepository campaignRepository,
            PrizeRepository prizeRepository,
            UserDrawQuotaRepository quotaRepository,
            DrawRecordRepository drawRecordRepository,
            DrawEngine drawEngine,
            LotteryMetrics metrics
    ) {
        this.campaignRepository = campaignRepository;
        this.prizeRepository = prizeRepository;
        this.quotaRepository = quotaRepository;
        this.drawRecordRepository = drawRecordRepository;
        this.drawEngine = drawEngine;
        this.metrics = metrics;
    }

    @Transactional
    public DrawResponse executeAtomicDraw(
            Long campaignId,
            Long userId,
            int drawCount,
            String requestId,
            String clientIp
    ) {
        // 1. 資料庫持久化冪等防線：若 Redis 重啟或快取過期，依然能從 DB 還原同一次 requestId 的結果而不重複扣次
        List<DrawRecord> existingRecords = drawRecordRepository
                .findByCampaignIdAndUserIdAndRequestIdOrderByDrawSeqAsc(campaignId, userId, requestId);
        if (!existingRecords.isEmpty()) {
            Campaign campaign = campaignRepository.findById(campaignId)
                    .orElseThrow(() -> new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND));
            int used = quotaRepository.findByCampaignIdAndUserId(campaignId, userId)
                    .map(UserDrawQuota::getUsedCount)
                    .orElse(existingRecords.size());
            return new DrawResponse(
                    requestId,
                    campaignId,
                    existingRecords.size(),
                    Math.max(0, campaign.getMaxDrawsPerUser() - used),
                    existingRecords.stream().map(DrawItemResponse::from).toList()
            );
        }

        // 2. 載入活動並由領域聚合根檢核狀態、活動時間與單批連抽限制
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND));
        Instant now = Instant.now();
        campaign.assertDrawableAt(now);
        campaign.validateDrawCount(drawCount);

        // 3. 原子扣減單一用戶抽獎配額（防止同一用戶高併發超抽）
        int remainingUserDraws = reserveUserQuota(campaign, userId, drawCount, now);

        // 4. 讀取該活動所有獎品配置並由純領域引擎抽出 N 次候選結果
        List<Prize> prizes = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(campaignId);
        Prize[] finalPrizes = new Prize[drawCount];
        boolean[] fallbackFlags = new boolean[drawCount];
        List<Integer> physicalSlotIndices = new ArrayList<>();

        for (int i = 0; i < drawCount; i++) {
            Prize candidate = drawEngine.drawCandidate(prizes);
            finalPrizes[i] = candidate;
            if (!candidate.isConsolation()) {
                physicalSlotIndices.add(i);
            }
        }

        // 5. 防死鎖關鍵設計：將本批需扣庫存的實體獎品依照 prizeId 升冪排序再執行 UPDATE，
        //    徹底打破多筆交易交叉鎖定不同獎品列造成的循環等待 (Circular Wait) 死鎖！
        physicalSlotIndices.sort(Comparator.comparing(idx -> finalPrizes[idx].getId()));

        for (int slot : physicalSlotIndices) {
            Prize candidate = finalPrizes[slot];
            int updated = prizeRepository.decrementStockAtomically(candidate.getId());
            if (updated == 0) {
                // 高併發下最後一件剛好被搶完：透過策略優雅降級為「銘謝惠顧」且絕不超賣
                metrics.recordOversellPrevented();
                finalPrizes[slot] = drawEngine.resolveOutOfStockFallback(candidate, prizes);
                fallbackFlags[slot] = true;
            }
        }

        // 6. 在同一個 ACID 交易內批次寫入中獎紀錄（含獎品名稱快照 + DB 唯一冪等鍵）
        List<DrawRecord> recordsToSave = new ArrayList<>(drawCount);
        for (int i = 0; i < drawCount; i++) {
            Prize awarded = finalPrizes[i];
            boolean isFallback = fallbackFlags[i];
            recordsToSave.add(new DrawRecord(
                    requestId,
                    i + 1,
                    campaignId,
                    userId,
                    awarded.getId(),
                    awarded.getName(),
                    awarded.isConsolation(),
                    isFallback,
                    clientIp
            ));
            metrics.recordDrawOutcome(awarded.isConsolation(), isFallback);
        }
        List<DrawRecord> savedRecords = drawRecordRepository.saveAll(recordsToSave);

        return new DrawResponse(
                requestId,
                campaignId,
                drawCount,
                remainingUserDraws,
                savedRecords.stream().map(DrawItemResponse::from).toList()
        );
    }

    private int reserveUserQuota(Campaign campaign, Long userId, int drawCount, Instant now) {
        int updated = quotaRepository.incrementUsedCountIfWithinLimit(
                campaign.getId(), userId, drawCount, campaign.getMaxDrawsPerUser(), now);

        if (updated == 1) {
            int usedAfter = quotaRepository.findByCampaignIdAndUserId(campaign.getId(), userId)
                    .map(UserDrawQuota::getUsedCount)
                    .orElse(drawCount);
            return Math.max(0, campaign.getMaxDrawsPerUser() - usedAfter);
        }

        // updated == 0 有兩種可能：首次參加（尚未建立配額列）或已超出上限
        var existingQuota = quotaRepository.findByCampaignIdAndUserId(campaign.getId(), userId);
        if (existingQuota.isPresent()) {
            int remaining = Math.max(0, campaign.getMaxDrawsPerUser() - existingQuota.get().getUsedCount());
            throw new LotteryException(ErrorCode.USER_DRAW_LIMIT_EXCEEDED,
                    "抽獎次數不足：您剩餘 " + remaining + " 次，無法執行 " + drawCount + " 連抽");
        }

        // 首次參加：受 UNIQUE(campaign_id, user_id) 資料庫約束保護
        quotaRepository.saveAndFlush(new UserDrawQuota(campaign.getId(), userId, drawCount));
        return Math.max(0, campaign.getMaxDrawsPerUser() - drawCount);
    }
}
