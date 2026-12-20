package com.amway.lottery.api.controller;

import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.exception.ApiResponse;
import com.amway.lottery.application.query.CampaignQueryService;
import com.amway.lottery.infrastructure.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Campaigns (Query)", description = "會員查詢進行中的抽獎活動與獎品資訊")
@RestController
@RequestMapping("/api/v1/campaigns")
public class CampaignController {

    private final CampaignQueryService campaignQueryService;

    public CampaignController(CampaignQueryService campaignQueryService) {
        this.campaignQueryService = campaignQueryService;
    }

    @Operation(summary = "查詢目前進行中的活動列表")
    @GetMapping
    public ResponseEntity<ApiResponse<List<CampaignDetailResponse>>> listActiveCampaigns() {
        return ResponseEntity.ok(ApiResponse.ok(campaignQueryService.listActiveCampaigns()));
    }

    @Operation(summary = "查詢單一活動詳情、獎品清單與當前會員剩餘抽獎次數（走 Redis 快取加速）")
    @GetMapping("/{campaignId}")
    public ResponseEntity<ApiResponse<CampaignDetailResponse>> getCampaignDetail(
            @PathVariable Long campaignId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                campaignQueryService.getCampaignDetailForUser(campaignId, principal.userId())));
    }
}
