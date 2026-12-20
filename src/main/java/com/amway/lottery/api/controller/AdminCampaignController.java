package com.amway.lottery.api.controller;

import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.dto.CreateCampaignRequest;
import com.amway.lottery.api.dto.DrawItemResponse;
import com.amway.lottery.api.dto.UpdateCampaignRequest;
import com.amway.lottery.api.dto.UpdatePrizesRequest;
import com.amway.lottery.api.exception.ApiResponse;
import com.amway.lottery.application.command.AdminCampaignCommandService;
import com.amway.lottery.application.query.DrawRecordQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "Admin - Campaigns", description = "管理員建立/更新活動、動態修改獎品機率與庫存、查詢全體中獎紀錄與統計")
@RestController
@RequestMapping("/api/v1/admin/campaigns")
@PreAuthorize("hasRole('ADMIN')")
public class AdminCampaignController {

    private final AdminCampaignCommandService adminCampaignCommandService;
    private final DrawRecordQueryService drawRecordQueryService;

    public AdminCampaignController(
            AdminCampaignCommandService adminCampaignCommandService,
            DrawRecordQueryService drawRecordQueryService
    ) {
        this.adminCampaignCommandService = adminCampaignCommandService;
        this.drawRecordQueryService = drawRecordQueryService;
    }

    @Operation(summary = "建立新抽獎活動與初始獎品配置（獎品機率總和必為 100.00%）")
    @PostMapping
    public ResponseEntity<ApiResponse<CampaignDetailResponse>> createCampaign(
            @Valid @RequestBody CreateCampaignRequest request
    ) {
        CampaignDetailResponse created = adminCampaignCommandService.createCampaign(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("活動建立成功", created));
    }

    @Operation(summary = "更新活動基本設定（狀態、效期、每人抽獎上限、單批連抽上限）")
    @PutMapping("/{campaignId}")
    public ResponseEntity<ApiResponse<CampaignDetailResponse>> updateCampaign(
            @PathVariable Long campaignId,
            @Valid @RequestBody UpdateCampaignRequest request
    ) {
        CampaignDetailResponse updated = adminCampaignCommandService.updateCampaign(campaignId, request);
        return ResponseEntity.ok(ApiResponse.ok("活動更新成功", updated));
    }

    @Operation(summary = "整批動態修改獎品名稱、庫存與中獎機率（並主動失效 Redis 快取）")
    @PutMapping("/{campaignId}/prizes")
    public ResponseEntity<ApiResponse<CampaignDetailResponse>> updatePrizes(
            @PathVariable Long campaignId,
            @Valid @RequestBody UpdatePrizesRequest request
    ) {
        CampaignDetailResponse updated = adminCampaignCommandService.updatePrizes(campaignId, request);
        return ResponseEntity.ok(ApiResponse.ok("獎品配置更新成功", updated));
    }

    @Operation(summary = "查詢指定活動全體會員的中獎紀錄（分頁）")
    @GetMapping("/{campaignId}/records")
    public ResponseEntity<ApiResponse<Page<DrawItemResponse>>> listCampaignRecords(
            @PathVariable Long campaignId,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                drawRecordQueryService.getAllCampaignRecords(campaignId, pageable)));
    }

    @Operation(summary = "查詢指定活動抽獎與庫存降級統計")
    @GetMapping("/{campaignId}/stats")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCampaignStats(
            @PathVariable Long campaignId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(drawRecordQueryService.getCampaignStats(campaignId)));
    }
}
