package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.CampaignStatus;

import java.time.Instant;
import java.util.List;

public record CampaignDetailResponse(
        Long id,
        String name,
        String description,
        CampaignStatus status,
        int maxDrawsPerUser,
        int maxBatchDrawSize,
        Instant startTime,
        Instant endTime,
        List<PrizeResponse> prizes,
        Integer userRemainingDraws
) {
    public static CampaignDetailResponse from(Campaign campaign, List<PrizeResponse> prizes, Integer remainingDraws) {
        return new CampaignDetailResponse(
                campaign.getId(),
                campaign.getName(),
                campaign.getDescription(),
                campaign.getStatus(),
                campaign.getMaxDrawsPerUser(),
                campaign.getMaxBatchDrawSize(),
                campaign.getStartTime(),
                campaign.getEndTime(),
                prizes,
                remainingDraws
        );
    }

    public CampaignDetailResponse withUserRemainingDraws(Integer remainingDraws) {
        return new CampaignDetailResponse(
                id, name, description, status, maxDrawsPerUser, maxBatchDrawSize,
                startTime, endTime, prizes, remainingDraws
        );
    }
}
