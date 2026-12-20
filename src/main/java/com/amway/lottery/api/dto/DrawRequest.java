package com.amway.lottery.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record DrawRequest(
        @Schema(description = "抽獎次數（1 代表單次抽獎，>1 代表多次連續抽獎）", example = "1")
        @Min(value = 1, message = "抽獎次數必須至少為 1")
        @Max(value = 50, message = "單次請求最多連抽 50 次")
        int drawCount
) {}
