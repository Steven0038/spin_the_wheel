package com.amway.lottery.infrastructure.persistence;

import com.amway.lottery.domain.model.UserDrawQuota;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface UserDrawQuotaRepository extends JpaRepository<UserDrawQuota, Long> {

    Optional<UserDrawQuota> findByCampaignIdAndUserId(Long campaignId, Long userId);

    /**
     * 原子條件扣減用戶剩餘抽獎次數（防同一用戶高併發超抽核心 SQL）：
     * 透過 {@code usedCount + :drawCount <= :maxDraws} 條件，即使分散式鎖異常，
     * 資料庫依然保證單一用戶在該活動中絕不會超出允許次數。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE UserDrawQuota q
            SET q.usedCount = q.usedCount + :drawCount,
                q.updatedAt = :now
            WHERE q.campaignId = :campaignId
              AND q.userId = :userId
              AND q.usedCount + :drawCount <= :maxDraws
            """)
    int incrementUsedCountIfWithinLimit(
            @Param("campaignId") Long campaignId,
            @Param("userId") Long userId,
            @Param("drawCount") int drawCount,
            @Param("maxDraws") int maxDraws,
            @Param("now") Instant now
    );
}
