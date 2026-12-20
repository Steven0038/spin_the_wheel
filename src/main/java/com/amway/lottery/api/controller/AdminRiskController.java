package com.amway.lottery.api.controller;

import com.amway.lottery.api.dto.RiskDtos;
import com.amway.lottery.api.exception.ApiResponse;
import com.amway.lottery.domain.model.IpBlacklistEntry;
import com.amway.lottery.infrastructure.risk.GeoIpService;
import com.amway.lottery.infrastructure.risk.IpBlacklistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@Tag(name = "Admin - Risk Control", description = "管理員管理異常 IP 黑名單（Redis+PG）與 GeoIP2 封鎖國家清單")
@RestController
@RequestMapping("/api/v1/admin/risk")
@PreAuthorize("hasRole('ADMIN')")
public class AdminRiskController {

    private final IpBlacklistService ipBlacklistService;
    private final GeoIpService geoIpService;

    public AdminRiskController(IpBlacklistService ipBlacklistService, GeoIpService geoIpService) {
        this.ipBlacklistService = ipBlacklistService;
        this.geoIpService = geoIpService;
    }

    @Operation(summary = "查詢目前所有 IP 黑名單審計紀錄")
    @GetMapping("/blacklist")
    public ResponseEntity<ApiResponse<List<IpBlacklistEntry>>> listBlacklist() {
        return ResponseEntity.ok(ApiResponse.ok(ipBlacklistService.listAll()));
    }

    @Operation(summary = "手動將指定 IP 加入黑名單（支援臨時 TTL 或永久封鎖）")
    @PostMapping("/blacklist")
    public ResponseEntity<ApiResponse<IpBlacklistEntry>> banIp(
            @Valid @RequestBody RiskDtos.BanIpRequest request
    ) {
        IpBlacklistEntry entry = ipBlacklistService.banIp(
                request.ipAddress().trim(),
                request.reason().trim(),
                request.permanent(),
                request.durationMinutes()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("IP 已加入黑名單", entry));
    }

    @Operation(summary = "解除指定 IP 的黑名單狀態（同步清理 Redis 與 PostgreSQL）")
    @DeleteMapping("/blacklist/{ipAddress}")
    public ResponseEntity<ApiResponse<Void>> unbanIp(@PathVariable String ipAddress) {
        ipBlacklistService.unbanIp(ipAddress.trim());
        return ResponseEntity.ok(ApiResponse.ok("IP 黑名單已解除", null));
    }

    @Operation(summary = "查詢目前 GeoIP2 封鎖的 ISO 國家代碼清單")
    @GetMapping("/geo/blocked-countries")
    public ResponseEntity<ApiResponse<Set<String>>> getBlockedCountries() {
        return ResponseEntity.ok(ApiResponse.ok(geoIpService.getBlockedCountries()));
    }

    @Operation(summary = "動態替換 GeoIP2 封鎖的 ISO 國家代碼清單（即時生效，免重啟）")
    @PutMapping("/geo/blocked-countries")
    public ResponseEntity<ApiResponse<Set<String>>> updateBlockedCountries(
            @Valid @RequestBody RiskDtos.BlockedCountriesRequest request
    ) {
        Set<String> updated = geoIpService.replaceBlockedCountries(request.countryCodes());
        return ResponseEntity.ok(ApiResponse.ok("封鎖國家清單已更新", updated));
    }
}
