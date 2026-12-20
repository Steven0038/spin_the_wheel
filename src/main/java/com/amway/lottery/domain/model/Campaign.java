package com.amway.lottery.domain.model;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.List;

/**
 * DDD Aggregate Root：抽獎活動。
 *
 * <p>將核心領域不變量（活動效期、單批連抽上限、獎品總機率必為 100%、恰好一個「銘謝惠顧」）
 * 內聚在聚合根中，避免業務規則散落於各個 Service（避免貧血模型）。
 */
@Entity
@Table(name = "campaign")
public class Campaign {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(length = 512)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CampaignStatus status;

    @Column(name = "max_draws_per_user", nullable = false)
    private int maxDrawsPerUser;

    @Column(name = "max_batch_draw_size", nullable = false)
    private int maxBatchDrawSize;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Campaign() {
    }

    public Campaign(
            String name,
            String description,
            CampaignStatus status,
            int maxDrawsPerUser,
            int maxBatchDrawSize,
            Instant startTime,
            Instant endTime
    ) {
        validateTimeRange(startTime, endTime);
        validateLimits(maxDrawsPerUser, maxBatchDrawSize);
        this.name = name;
        this.description = description;
        this.status = status;
        this.maxDrawsPerUser = maxDrawsPerUser;
        this.maxBatchDrawSize = maxBatchDrawSize;
        this.startTime = startTime;
        this.endTime = endTime;
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void updateSettings(
            String name,
            String description,
            CampaignStatus status,
            int maxDrawsPerUser,
            int maxBatchDrawSize,
            Instant startTime,
            Instant endTime
    ) {
        validateTimeRange(startTime, endTime);
        validateLimits(maxDrawsPerUser, maxBatchDrawSize);
        this.name = name;
        this.description = description;
        this.status = status;
        this.maxDrawsPerUser = maxDrawsPerUser;
        this.maxBatchDrawSize = maxBatchDrawSize;
        this.startTime = startTime;
        this.endTime = endTime;
        this.updatedAt = Instant.now();
    }

    /**
     * 檢核活動於指定時間點是否可進行抽獎。
     */
    public void assertDrawableAt(Instant now) {
        if (this.status != CampaignStatus.ACTIVE) {
            throw new LotteryException(ErrorCode.CAMPAIGN_INACTIVE, "此抽獎活動目前未開放");
        }
        if (now.isBefore(this.startTime)) {
            throw new LotteryException(ErrorCode.CAMPAIGN_NOT_STARTED, "此抽獎活動尚未開始");
        }
        if (now.isAfter(this.endTime)) {
            throw new LotteryException(ErrorCode.CAMPAIGN_ENDED, "此抽獎活動已結束");
        }
    }

    /**
     * 檢核單次或連續抽獎次數是否合法。
     */
    public void validateDrawCount(int drawCount) {
        if (drawCount <= 0) {
            throw new LotteryException(ErrorCode.INVALID_DRAW_COUNT, "抽獎次數必須至少為 1");
        }
        if (drawCount > this.maxBatchDrawSize) {
            throw new LotteryException(ErrorCode.INVALID_DRAW_COUNT,
                    "單次連抽不可超過上限 " + this.maxBatchDrawSize + " 次");
        }
        if (drawCount > this.maxDrawsPerUser) {
            throw new LotteryException(ErrorCode.USER_DRAW_LIMIT_EXCEEDED,
                    "抽獎次數超過本活動每人允許上限 " + this.maxDrawsPerUser + " 次");
        }
    }

    /**
     * 領域不變量校驗：所有獎品（含銘謝惠顧）機率總和必須嚴格等於 100.00% (10000 bps)，
     * 且必須恰好包含 1 個「銘謝惠顧」項目作為無獎品與售罄降級選項。
     */
    public static void validatePrizeConfiguration(List<Prize> prizes) {
        if (prizes == null || prizes.isEmpty()) {
            throw new LotteryException(ErrorCode.INVALID_PRIZE_CONFIG, "活動至少需設定一項獎品與銘謝惠顧");
        }
        long consolationCount = prizes.stream().filter(Prize::isConsolation).count();
        if (consolationCount != 1) {
            throw new LotteryException(ErrorCode.INVALID_PRIZE_CONFIG,
                    "活動必須恰好包含 1 個「銘謝惠顧」選項，實際數量: " + consolationCount);
        }
        int totalBps = 0;
        for (Prize prize : prizes) {
            // 透過 ProbabilityBps 驗證每筆機率範圍
            new ProbabilityBps(prize.getProbabilityBps());
            totalBps += prize.getProbabilityBps();
            if (!prize.isConsolation()) {
                if (prize.getTotalStock() == null || prize.getTotalStock() < 0
                        || prize.getRemainingStock() == null || prize.getRemainingStock() < 0) {
                    throw new LotteryException(ErrorCode.INVALID_PRIZE_CONFIG,
                            "實體獎品「" + prize.getName() + "」庫存不可為空或負數");
                }
                if (prize.getRemainingStock() > prize.getTotalStock()) {
                    throw new LotteryException(ErrorCode.INVALID_PRIZE_CONFIG,
                            "實體獎品「" + prize.getName() + "」剩餘庫存不可大於總庫存");
                }
            }
        }
        if (totalBps != ProbabilityBps.TOTAL_BPS) {
            throw new LotteryException(ErrorCode.INVALID_PROBABILITY,
                    "所有獎品（含銘謝惠顧）中獎機率總和必須嚴格等於 100.00%，目前總和為 "
                            + new ProbabilityBps(Math.min(totalBps, ProbabilityBps.TOTAL_BPS)).toPercentage()
                            + "% (bps=" + totalBps + ")");
        }
    }

    private static void validateTimeRange(Instant startTime, Instant endTime) {
        if (startTime == null || endTime == null || !endTime.isAfter(startTime)) {
            throw new LotteryException(ErrorCode.INVALID_ARGUMENT, "活動結束時間必須晚於開始時間");
        }
    }

    private static void validateLimits(int maxDrawsPerUser, int maxBatchDrawSize) {
        if (maxDrawsPerUser <= 0 || maxBatchDrawSize <= 0) {
            throw new LotteryException(ErrorCode.INVALID_ARGUMENT, "每人抽獎上限與單批連抽上限必須大於 0");
        }
        if (maxBatchDrawSize > maxDrawsPerUser) {
            throw new LotteryException(ErrorCode.INVALID_ARGUMENT, "單批連抽上限不可大於每人總抽獎上限");
        }
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public CampaignStatus getStatus() { return status; }
    public int getMaxDrawsPerUser() { return maxDrawsPerUser; }
    public int getMaxBatchDrawSize() { return maxBatchDrawSize; }
    public Instant getStartTime() { return startTime; }
    public Instant getEndTime() { return endTime; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
