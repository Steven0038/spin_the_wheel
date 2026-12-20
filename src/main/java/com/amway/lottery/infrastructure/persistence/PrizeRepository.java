package com.amway.lottery.infrastructure.persistence;

import com.amway.lottery.domain.model.Prize;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PrizeRepository extends JpaRepository<Prize, Long> {

    List<Prize> findByCampaignIdOrderBySortOrderAscIdAsc(Long campaignId);

    /**
     * 原子條件扣減庫存（防超賣核心 SQL）：
     * 透過資料庫行級排他鎖 (X-Lock) 與 {@code remainingStock >= 1} 條件，
     * 在單一 SQL 內原子完成檢查與扣減，徹底杜絕 Check-Then-Act 競態超賣。
     *
     * @return 受影響列數（1 表示成功搶到庫存；0 表示高併發下剛好售罄）
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Prize p
            SET p.remainingStock = p.remainingStock - 1,
                p.version = p.version + 1
            WHERE p.id = :prizeId
              AND p.consolation = false
              AND p.remainingStock >= 1
            """)
    int decrementStockAtomically(@Param("prizeId") Long prizeId);
}
