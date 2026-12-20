package com.amway.lottery.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 整批原子更新活動獎品配置（確保修改名稱、庫存、機率後總機率依然嚴格等於 100.00%）。
 */
public record UpdatePrizesRequest(
        @NotEmpty(message = "獎品清單不可為空")
        @Valid
        List<PrizeConfigItemRequest> prizes
) {}
