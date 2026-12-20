package com.amway.lottery.api.controller;

import com.amway.lottery.api.dto.DrawItemResponse;
import com.amway.lottery.api.dto.DrawRequest;
import com.amway.lottery.api.dto.DrawResponse;
import com.amway.lottery.api.exception.ApiResponse;
import com.amway.lottery.application.command.LotteryDrawCommandService;
import com.amway.lottery.application.query.DrawRecordQueryService;
import com.amway.lottery.infrastructure.security.ClientIpResolver;
import com.amway.lottery.infrastructure.security.UserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Lottery Draw", description = "執行單次/多次連續抽獎與查詢個人中獎紀錄")
@RestController
@RequestMapping("/api/v1/campaigns/{campaignId}/draws")
public class LotteryController {

    private final LotteryDrawCommandService drawCommandService;
    private final DrawRecordQueryService drawRecordQueryService;
    private final ClientIpResolver clientIpResolver;

    public LotteryController(
            LotteryDrawCommandService drawCommandService,
            DrawRecordQueryService drawRecordQueryService,
            ClientIpResolver clientIpResolver
    ) {
        this.drawCommandService = drawCommandService;
        this.drawRecordQueryService = drawRecordQueryService;
        this.clientIpResolver = clientIpResolver;
    }

    @Operation(summary = "執行單次或多次連續抽獎（必帶 Idempotency-Key 防重複抽獎）")
    @PostMapping
    public ResponseEntity<ApiResponse<DrawResponse>> draw(
            @PathVariable Long campaignId,
            @Parameter(description = "冪等性請求唯一識別碼（建議使用 UUID）", required = true)
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DrawRequest request,
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        String clientIp = clientIpResolver.resolve(httpRequest);
        DrawResponse response = drawCommandService.draw(
                campaignId,
                principal.userId(),
                request.drawCount(),
                idempotencyKey,
                clientIp
        );
        return ResponseEntity.ok(ApiResponse.ok("抽獎完成", response));
    }

    @Operation(summary = "查詢當前登入會員於本活動的中獎紀錄（分頁）")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<Page<DrawItemResponse>>> getMyDrawHistory(
            @PathVariable Long campaignId,
            @AuthenticationPrincipal UserPrincipal principal,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                drawRecordQueryService.getUserDrawHistory(campaignId, principal.userId(), pageable)));
    }
}
