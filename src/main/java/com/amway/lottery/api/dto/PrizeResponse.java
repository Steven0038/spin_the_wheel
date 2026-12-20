package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.ProbabilityBps;

import java.math.BigDecimal;

public record PrizeResponse(
        Long id,
        String name,
        boolean consolation,
        BigDecimal probabilityPercent,
        Integer totalStock,
        Integer remainingStock,
        int sortOrder
) {
    public static PrizeResponse from(Prize prize) {
        return new PrizeResponse(
                prize.getId(),
                prize.getName(),
                prize.isConsolation(),
                new ProbabilityBps(prize.getProbabilityBps()).toPercentage(),
                prize.getTotalStock(),
                prize.getRemainingStock(),
                prize.getSortOrder()
        );
    }
}
