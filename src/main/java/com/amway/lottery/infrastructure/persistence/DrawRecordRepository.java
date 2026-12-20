package com.amway.lottery.infrastructure.persistence;

import com.amway.lottery.domain.model.DrawRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DrawRecordRepository extends JpaRepository<DrawRecord, Long> {

    List<DrawRecord> findByCampaignIdAndUserIdAndRequestIdOrderByDrawSeqAsc(
            Long campaignId, Long userId, String requestId);

    Page<DrawRecord> findByCampaignIdAndUserIdOrderByCreatedAtDesc(
            Long campaignId, Long userId, Pageable pageable);

    Page<DrawRecord> findByCampaignIdOrderByCreatedAtDesc(Long campaignId, Pageable pageable);

    long countByCampaignId(Long campaignId);

    long countByCampaignIdAndFallbackTrue(Long campaignId);
}
