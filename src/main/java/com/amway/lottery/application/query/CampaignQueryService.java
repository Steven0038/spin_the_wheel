package com.amway.lottery.application.query;

import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.dto.PrizeResponse;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.CampaignStatus;
import com.amway.lottery.domain.model.UserDrawQuota;
import com.amway.lottery.infrastructure.cache.CampaignCacheService;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.PrizeRepository;
import com.amway.lottery.infrastructure.persistence.UserDrawQuotaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * CQRS Query Side：活動查詢服務（唯讀交易 + Redis 集中式快取加速）。
 */
@Service
@Transactional(readOnly = true)
public class CampaignQueryService {

    private final CampaignRepository campaignRepository;
    private final PrizeRepository prizeRepository;
    private final UserDrawQuotaRepository quotaRepository;
    private final CampaignCacheService cacheService;

    public CampaignQueryService(
            CampaignRepository campaignRepository,
            PrizeRepository prizeRepository,
            UserDrawQuotaRepository quotaRepository,
            CampaignCacheService cacheService
    ) {
        this.campaignRepository = campaignRepository;
        this.prizeRepository = prizeRepository;
        this.quotaRepository = quotaRepository;
        this.cacheService = cacheService;
    }

    public List<CampaignDetailResponse> listActiveCampaigns() {
        return campaignRepository.findByStatusOrderByIdAsc(CampaignStatus.ACTIVE).stream()
                .map(c -> {
                    List<PrizeResponse> prizes = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(c.getId())
                            .stream()
                            .map(PrizeResponse::from)
                            .toList();
                    return CampaignDetailResponse.from(c, prizes, null);
                })
                .toList();
    }

    public CampaignDetailResponse getCampaignDetailForUser(Long campaignId, Long userId) {
        // 活動與獎品走 Redis Cache-Aside + Resilience4j 降級
        CampaignDetailResponse cachedDetail = cacheService.getCampaignDetail(campaignId);
        int used = quotaRepository.findByCampaignIdAndUserId(campaignId, userId)
                .map(UserDrawQuota::getUsedCount)
                .orElse(0);
        int remaining = Math.max(0, cachedDetail.maxDrawsPerUser() - used);
        return cachedDetail.withUserRemainingDraws(remaining);
    }
}
