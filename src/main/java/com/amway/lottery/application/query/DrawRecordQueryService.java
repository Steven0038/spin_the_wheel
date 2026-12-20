package com.amway.lottery.application.query;

import com.amway.lottery.api.dto.DrawItemResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.DrawRecordRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * CQRS Query Side：抽獎紀錄與活動統計查詢服務。
 */
@Service
@Transactional(readOnly = true)
public class DrawRecordQueryService {

    private final DrawRecordRepository drawRecordRepository;
    private final CampaignRepository campaignRepository;

    public DrawRecordQueryService(
            DrawRecordRepository drawRecordRepository,
            CampaignRepository campaignRepository
    ) {
        this.drawRecordRepository = drawRecordRepository;
        this.campaignRepository = campaignRepository;
    }

    /**
     * 查詢當前登入用戶自身的中獎紀錄（強制綁定 JWT 解析的 userId，防 OWASP A01 IDOR）。
     */
    public Page<DrawItemResponse> getUserDrawHistory(Long campaignId, Long userId, Pageable pageable) {
        ensureCampaignExists(campaignId);
        return drawRecordRepository.findByCampaignIdAndUserIdOrderByCreatedAtDesc(campaignId, userId, pageable)
                .map(DrawItemResponse::from);
    }

    public Page<DrawItemResponse> getAllCampaignRecords(Long campaignId, Pageable pageable) {
        ensureCampaignExists(campaignId);
        return drawRecordRepository.findByCampaignIdOrderByCreatedAtDesc(campaignId, pageable)
                .map(DrawItemResponse::from);
    }

    public Map<String, Object> getCampaignStats(Long campaignId) {
        ensureCampaignExists(campaignId);
        long totalDraws = drawRecordRepository.countByCampaignId(campaignId);
        long fallbackDraws = drawRecordRepository.countByCampaignIdAndFallbackTrue(campaignId);
        return Map.of(
                "campaignId", campaignId,
                "totalDraws", totalDraws,
                "fallbackOutOfStockDraws", fallbackDraws
        );
    }

    private void ensureCampaignExists(Long campaignId) {
        if (!campaignRepository.existsById(campaignId)) {
            throw new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND);
        }
    }
}
