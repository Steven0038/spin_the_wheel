package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.DrawRecord;

import java.time.Instant;

public record DrawItemResponse(
        int drawSeq,
        Long prizeId,
        String prizeName,
        boolean consolation,
        boolean fallbackOutOfStock,
        Instant drawnAt
) {
    public static DrawItemResponse from(DrawRecord record) {
        return new DrawItemResponse(
                record.getDrawSeq(),
                record.getPrizeId(),
                record.getPrizeNameSnapshot(),
                record.isConsolation(),
                record.isFallback(),
                record.getCreatedAt()
        );
    }
}
