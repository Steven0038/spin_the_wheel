package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.CampaignStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public record CreateCampaignRequest(
        @NotBlank(message = "活動名稱不可為空")
        @Size(max = 128)
        String name,

        @Size(max = 512)
        String description,

        @NotNull(message = "活動狀態不可為空")
        CampaignStatus status,

        @Min(value = 1, message = "每人抽獎上限須 >= 1")
        int maxDrawsPerUser,

        @Min(value = 1, message = "單次連抽上限須 >= 1")
        int maxBatchDrawSize,

        @NotNull(message = "開始時間不可為空")
        Instant startTime,

        @NotNull(message = "結束時間不可為空")
        Instant endTime,

        @Schema(description = "獎品清單（須恰好含 1 個銘謝惠顧，且所有機率總和為 100.00%）")
        @NotEmpty(message = "獎品清單不可為空")
        @Valid
        List<PrizeConfigItemRequest> prizes
) {}
