package com.amway.lottery.application.command;

import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.dto.CreateCampaignRequest;
import com.amway.lottery.api.dto.PrizeConfigItemRequest;
import com.amway.lottery.api.dto.PrizeResponse;
import com.amway.lottery.api.dto.UpdateCampaignRequest;
import com.amway.lottery.api.dto.UpdatePrizesRequest;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.ProbabilityBps;
import com.amway.lottery.infrastructure.cache.CampaignCacheService;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.PrizeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * CQRS Command Side：活動與獎品動態配置寫入服務（僅限 ADMIN）。
 *
 * <p>為什麼獎品配置採「整批原子更新」？
 * 因為題目要求各獎品與銘謝惠顧的機率總和必須嚴格等於 100%；
 * 整批送入並透過聚合根 {@link Campaign#validatePrizeConfiguration(List)} 一次性校驗，
 * 可確保資料庫與 Redis 快取絕不會出現中間態（例如總和 110%）。
 */
@Service
public class AdminCampaignCommandService {

    private final CampaignRepository campaignRepository;
    private final PrizeRepository prizeRepository;
    private final CampaignCacheService cacheService;

    public AdminCampaignCommandService(
            CampaignRepository campaignRepository,
            PrizeRepository prizeRepository,
            CampaignCacheService cacheService
    ) {
        this.campaignRepository = campaignRepository;
        this.prizeRepository = prizeRepository;
        this.cacheService = cacheService;
    }

    @Transactional
    public CampaignDetailResponse createCampaign(CreateCampaignRequest request) {
        Campaign campaign = new Campaign(
                request.name().trim(),
                request.description(),
                request.status(),
                request.maxDrawsPerUser(),
                request.maxBatchDrawSize(),
                request.startTime(),
                request.endTime()
        );
        Campaign savedCampaign = campaignRepository.save(campaign);

        List<Prize> prizes = buildNewPrizes(savedCampaign.getId(), request.prizes());
        Campaign.validatePrizeConfiguration(prizes);
        List<Prize> savedPrizes = prizeRepository.saveAll(prizes);

        cacheService.evict(savedCampaign.getId());
        return CampaignDetailResponse.from(
                savedCampaign,
                savedPrizes.stream().map(PrizeResponse::from).toList(),
                null
        );
    }

    @Transactional
    public CampaignDetailResponse updateCampaign(Long campaignId, UpdateCampaignRequest request) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND));

        campaign.updateSettings(
                request.name().trim(),
                request.description(),
                request.status(),
                request.maxDrawsPerUser(),
                request.maxBatchDrawSize(),
                request.startTime(),
                request.endTime()
        );
        Campaign saved = campaignRepository.save(campaign);
        List<PrizeResponse> prizes = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(campaignId)
                .stream()
                .map(PrizeResponse::from)
                .toList();

        cacheService.evict(campaignId);
        return CampaignDetailResponse.from(saved, prizes, null);
    }

    /**
     * 動態修改獎品名稱、庫存與中獎機率（支援更新既有獎品與新增獎品），並於交易提交後立即失效 Redis 快取。
     */
    @Transactional
    public CampaignDetailResponse updatePrizes(Long campaignId, UpdatePrizesRequest request) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new LotteryException(ErrorCode.CAMPAIGN_NOT_FOUND));

        List<Prize> existingPrizes = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(campaignId);
        Map<Long, Prize> existingById = existingPrizes.stream()
                .collect(Collectors.toMap(Prize::getId, Function.identity()));

        List<Prize> updatedList = new ArrayList<>();
        for (PrizeConfigItemRequest item : request.prizes()) {
            int bps = ProbabilityBps.fromPercentage(item.probabilityPercent()).value();
            Integer totalStock = item.consolation() ? null : item.totalStock();
            Integer remainingStock = item.consolation()
                    ? null
                    : (item.remainingStock() != null ? item.remainingStock() : item.totalStock());

            if (item.id() != null) {
                Prize existing = existingById.get(item.id());
                if (existing == null) {
                    throw new LotteryException(ErrorCode.INVALID_PRIZE_CONFIG,
                            "獎品 ID " + item.id() + " 不屬於活動 " + campaignId);
                }
                existing.updateConfig(item.name().trim(), item.consolation(), bps, totalStock, remainingStock, item.sortOrder());
                updatedList.add(existing);
            } else {
                updatedList.add(new Prize(
                        campaignId,
                        item.name().trim(),
                        item.consolation(),
                        bps,
                        totalStock,
                        remainingStock,
                        item.sortOrder()
                ));
            }
        }

        // 若原本有獎品未被包含在本次配置中，將其機率設為 0 保留外鍵歷史參照（不硬刪避免破壞歷史中獎紀錄外鍵）
        var incomingIds = updatedList.stream()
                .map(Prize::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        for (Prize oldPrize : existingPrizes) {
            if (!incomingIds.contains(oldPrize.getId())) {
                oldPrize.updateConfig(oldPrize.getName(), false, 0,
                        oldPrize.getTotalStock() != null ? oldPrize.getTotalStock() : 0,
                        0, oldPrize.getSortOrder());
                updatedList.add(oldPrize);
            }
        }

        // 透過 DDD 聚合根驗證完整配置不變量（恰好 1 個銘謝惠顧 + 機率總和 == 100.00%）
        Campaign.validatePrizeConfiguration(updatedList);
        List<Prize> saved = prizeRepository.saveAll(updatedList);
        prizeRepository.flush();

        cacheService.evict(campaignId);

        List<PrizeResponse> activeResponses = prizeRepository.findByCampaignIdOrderBySortOrderAscIdAsc(campaignId)
                .stream()
                .map(PrizeResponse::from)
                .toList();
        return CampaignDetailResponse.from(campaign, activeResponses, null);
    }

    private List<Prize> buildNewPrizes(Long campaignId, List<PrizeConfigItemRequest> items) {
        List<Prize> result = new ArrayList<>(items.size());
        for (PrizeConfigItemRequest item : items) {
            int bps = ProbabilityBps.fromPercentage(item.probabilityPercent()).value();
            Integer totalStock = item.consolation() ? null : item.totalStock();
            Integer remainingStock = item.consolation()
                    ? null
                    : (item.remainingStock() != null ? item.remainingStock() : item.totalStock());
            result.add(new Prize(
                    campaignId,
                    item.name().trim(),
                    item.consolation(),
                    bps,
                    totalStock,
                    remainingStock,
                    item.sortOrder()
            ));
        }
        return result;
    }
}
