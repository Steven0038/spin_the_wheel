package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.CampaignStatus;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record UpdateCampaignRequest(
        @NotBlank(message = "活動名稱不可為空")
        @Size(max = 128)
        String name,

        @Size(max = 512)
        String description,

        @NotNull(message = "活動狀態不可為空")
        CampaignStatus status,

        @Min(value = 1)
        int maxDrawsPerUser,

        @Min(value = 1)
        int maxBatchDrawSize,

        @NotNull
        Instant startTime,

        @NotNull
        Instant endTime
) {}
