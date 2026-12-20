package com.amway.lottery.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PrizeConfigItemRequest(
        @Schema(description = "既有獎品 ID（新增時可留空）", nullable = true)
        Long id,

        @Schema(description = "獎品名稱", example = "頭獎 - 紐崔萊禮盒")
        @NotBlank(message = "獎品名稱不可為空")
        @Size(max = 128)
        String name,

        @Schema(description = "是否為銘謝惠顧（每個活動必須恰好有 1 個）", example = "false")
        boolean consolation,

        @Schema(description = "中獎機率百分比（0.00 ~ 100.00，最多小數後 2 位，所有項目總和必須為 100.00）", example = "10.00")
        @NotNull(message = "中獎機率不可為空")
        @DecimalMin(value = "0.00", message = "中獎機率不可小於 0.00")
        @DecimalMax(value = "100.00", message = "中獎機率不可大於 100.00")
        BigDecimal probabilityPercent,

        @Schema(description = "總庫存（銘謝惠顧可為 null）", example = "20")
        @Min(value = 0, message = "總庫存不可為負數")
        Integer totalStock,

        @Schema(description = "剩餘庫存（留空時預設等於 totalStock；銘謝惠顧可為 null）", example = "20")
        @Min(value = 0, message = "剩餘庫存不可為負數")
        Integer remainingStock,

        @Schema(description = "轉盤排序順位", example = "1")
        int sortOrder
) {}
