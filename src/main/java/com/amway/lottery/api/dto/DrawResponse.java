package com.amway.lottery.api.dto;

import java.util.List;

public record DrawResponse(
        String requestId,
        Long campaignId,
        int drawCount,
        int remainingUserDraws,
        List<DrawItemResponse> results
) {}
