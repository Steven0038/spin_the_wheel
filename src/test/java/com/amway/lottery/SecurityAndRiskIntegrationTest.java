package com.amway.lottery;

import com.amway.lottery.api.dto.AuthRequest;
import com.amway.lottery.api.dto.CampaignDetailResponse;
import com.amway.lottery.api.dto.CreateCampaignRequest;
import com.amway.lottery.api.dto.DrawRequest;
import com.amway.lottery.api.dto.PrizeConfigItemRequest;
import com.amway.lottery.api.dto.RiskDtos;
import com.amway.lottery.api.dto.UpdatePrizesRequest;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.application.command.LotteryDrawCommandService;
import com.amway.lottery.domain.model.CampaignStatus;
import com.amway.lottery.domain.model.User;
import com.amway.lottery.domain.model.UserRole;
import com.amway.lottery.infrastructure.cache.CampaignCacheService;
import com.amway.lottery.infrastructure.persistence.UserRepository;
import com.amway.lottery.infrastructure.risk.GeoIpService;
import com.amway.lottery.infrastructure.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "lottery.rate-limit.per-ip-window-seconds=60",
        "lottery.rate-limit.per-ip-max-requests=6",
        "lottery.rate-limit.auto-ban-violation-threshold=2",
        "lottery.rate-limit.auto-ban-minutes=15"
})
class SecurityAndRiskIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private CampaignCacheService campaignCacheService;

    @Autowired
    private LotteryDrawCommandService lotteryDrawCommandService;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoSpyBean
    private GeoIpService geoIpService;

    private String adminToken;
    private User testUser;
    private String userToken;

    @BeforeEach
    void setUpTokens() {
        User admin = userRepository.findByUsername("it_admin")
                .orElseGet(() -> userRepository.save(new User(
                        "it_admin", passwordEncoder.encode("AdminPass123!"), UserRole.ADMIN)));
        adminToken = jwtTokenProvider.generateToken(admin);

        testUser = userRepository.findByUsername("it_member")
                .orElseGet(() -> userRepository.save(new User(
                        "it_member", passwordEncoder.encode("UserPass123!"), UserRole.USER)));
        userToken = jwtTokenProvider.generateToken(testUser);
    }

    @Test
    @DisplayName("認證與 RBAC 權限控管：未登入 401、一般用戶打 Admin 403、動態修改機率與端對端抽獎 200")
    void shouldEnforceRbacAndDynamicPrizeUpdates() throws Exception {
        // 1. 未帶 Token -> 401
        mockMvc.perform(get("/api/v1/campaigns")
                        .header("X-Forwarded-For", "198.51.100.10"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.UNAUTHORIZED.code()));

        // 2. 註冊新會員並登入 -> 201 / 200
        String freshUsername = "member_" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/auth/register")
                        .header("X-Forwarded-For", "198.51.100.11")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AuthRequest(freshUsername, "Secret123!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.role").value("USER"));

        // 3. 一般會員存取 Admin API -> 403 Forbidden
        mockMvc.perform(get("/api/v1/admin/risk/blacklist")
                        .header("X-Forwarded-For", "198.51.100.12")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.FORBIDDEN.code()));

        // 4. Admin 建立活動 -> 201 Created
        Instant now = Instant.now();
        CreateCampaignRequest createReq = new CreateCampaignRequest(
                "動態調參測試活動",
                "驗證即時調整獎品與機率",
                CampaignStatus.ACTIVE,
                5,
                3,
                now.minus(1, ChronoUnit.HOURS),
                now.plus(7, ChronoUnit.DAYS),
                List.of(
                        new PrizeConfigItemRequest(null, "原頭獎", false, new BigDecimal("20.00"), 10, 10, 1),
                        new PrizeConfigItemRequest(null, "銘謝惠顧", true, new BigDecimal("80.00"), null, null, 2)
                )
        );
        MvcResult createResult = mockMvc.perform(post("/api/v1/admin/campaigns")
                        .header("X-Forwarded-For", "198.51.100.13")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("動態調參測試活動"))
                .andReturn();

        JsonNode createdData = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("data");
        long campaignId = createdData.get("id").asLong();
        long prize1Id = createdData.get("prizes").get(0).get("id").asLong();
        long consolationId = createdData.get("prizes").get(1).get("id").asLong();

        // 5. Admin 送出機率總和不為 100% -> 400 Bad Request
        UpdatePrizesRequest invalidProbReq = new UpdatePrizesRequest(List.of(
                new PrizeConfigItemRequest(prize1Id, "修改後頭獎", false, new BigDecimal("40.00"), 20, 20, 1),
                new PrizeConfigItemRequest(consolationId, "銘謝惠顧", true, new BigDecimal("50.00"), null, null, 2)
        ));
        mockMvc.perform(put("/api/v1/admin/campaigns/{id}/prizes", campaignId)
                        .header("X-Forwarded-For", "198.51.100.14")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidProbReq)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_PROBABILITY.code()));

        // 6. Admin 動態修改機率為 100% 實體獎 + 0% 銘謝惠顧 -> 200 OK 且快取立即刷新
        UpdatePrizesRequest validUpdateReq = new UpdatePrizesRequest(List.of(
                new PrizeConfigItemRequest(prize1Id, "升級版超級頭獎", false, new BigDecimal("100.00"), 20, 20, 1),
                new PrizeConfigItemRequest(consolationId, "銘謝惠顧", true, new BigDecimal("0.00"), null, null, 2)
        ));
        mockMvc.perform(put("/api/v1/admin/campaigns/{id}/prizes", campaignId)
                        .header("X-Forwarded-For", "198.51.100.15")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validUpdateReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prizes[0].name").value("升級版超級頭獎"))
                .andExpect(jsonPath("$.data.prizes[0].probabilityPercent").value(100.0));

        // 7. 會員未帶 Idempotency-Key 抽獎 -> 400
        mockMvc.perform(post("/api/v1/campaigns/{id}/draws", campaignId)
                        .header("X-Forwarded-For", "198.51.100.16")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DrawRequest(2))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.MISSING_IDEMPOTENCY_KEY.code()));

        // 8. 會員帶 Idempotency-Key 執行 2 連抽 -> 200 OK 並回傳 X-Request-Id 與中獎清單
        mockMvc.perform(post("/api/v1/campaigns/{id}/draws", campaignId)
                        .header("X-Forwarded-For", "198.51.100.17")
                        .header("X-Request-Id", "trace-demo-001")
                        .header("Idempotency-Key", "idem-e2e-" + UUID.randomUUID())
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DrawRequest(2))))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "trace-demo-001"))
                .andExpect(jsonPath("$.data.drawCount").value(2))
                .andExpect(jsonPath("$.data.remainingUserDraws").value(3))
                .andExpect(jsonPath("$.data.results[0].prizeName").value("升級版超級頭獎"));

        // 9. 會員查詢個人中獎紀錄 & Admin 查詢統計
        mockMvc.perform(get("/api/v1/campaigns/{id}/draws/me", campaignId)
                        .header("X-Forwarded-For", "198.51.100.18")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));

        mockMvc.perform(get("/api/v1/admin/campaigns/{id}/stats", campaignId)
                        .header("X-Forwarded-For", "198.51.100.19")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalDraws").value(2));
    }

    @Test
    @DisplayName("雙層限流與自動拉黑測試：超過視窗上限回 429，連續違規達門檻自動拉黑回 403，Admin 解封後恢復")
    void shouldRateLimitAndAutoBanAbusiveIp() throws Exception {
        String abusiveIp = "203.0.113.50";

        // 前 6 次請求放行
        for (int i = 0; i < 6; i++) {
            mockMvc.perform(get("/api/v1/campaigns")
                            .header("X-Forwarded-For", abusiveIp)
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isOk());
        }

        // 第 7、8 次請求觸發 L2 限流 (429 + Retry-After)，累計達 2 次違規門檻自動寫入黑名單
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get("/api/v1/campaigns")
                            .header("X-Forwarded-For", abusiveIp)
                            .header("Authorization", "Bearer " + userToken))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(header().exists("Retry-After"))
                    .andExpect(jsonPath("$.code").value(ErrorCode.TOO_MANY_REQUESTS.code()));
        }

        // 第 9 次請求於第一層 IpSecurityFilter 即被直接攔截 (403 IP_BLACKLISTED)
        mockMvc.perform(get("/api/v1/campaigns")
                        .header("X-Forwarded-For", abusiveIp)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.IP_BLACKLISTED.code()));

        // Admin 可在黑名單審計列表中查到該 IP 並手動解封
        mockMvc.perform(get("/api/v1/admin/risk/blacklist")
                        .header("X-Forwarded-For", "198.51.100.60")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.ipAddress == '203.0.113.50')]").exists());

        mockMvc.perform(delete("/api/v1/admin/risk/blacklist/{ip}", abusiveIp)
                        .header("X-Forwarded-For", "198.51.100.61")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Admin 手動封鎖另一個 IP
        String manualBanIp = "203.0.113.51";
        mockMvc.perform(post("/api/v1/admin/risk/blacklist")
                        .header("X-Forwarded-For", "198.51.100.62")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new RiskDtos.BanIpRequest(manualBanIp, "手動風控封鎖", false, 30))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/campaigns")
                        .header("X-Forwarded-For", manualBanIp)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.IP_BLACKLISTED.code()));
    }

    @Test
    @DisplayName("GeoIP2 特定地區封鎖測試：動態加入封鎖國家後立即攔截 403，移除後立即放行")
    void shouldBlockRequestsFromConfiguredGeoRegions() throws Exception {
        String blockedRegionIp = "198.51.100.77";
        doReturn(Optional.of("KP")).when(geoIpService).resolveCountryCode(blockedRegionIp);

        // Admin 動態設定封鎖 KP
        mockMvc.perform(put("/api/v1/admin/risk/geo/blocked-countries")
                        .header("X-Forwarded-For", "198.51.100.70")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RiskDtos.BlockedCountriesRequest(Set.of("KP")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]").value("KP"));

        // 來源國為 KP 的請求遭 IpSecurityFilter 直接攔截 403
        mockMvc.perform(get("/api/v1/campaigns")
                        .header("X-Forwarded-For", blockedRegionIp)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.GEO_REGION_BLOCKED.code()));

        // 清空封鎖清單後立即放行
        mockMvc.perform(put("/api/v1/admin/risk/geo/blocked-countries")
                        .header("X-Forwarded-For", "198.51.100.71")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RiskDtos.BlockedCountriesRequest(Set.of()))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/campaigns")
                        .header("X-Forwarded-For", blockedRegionIp)
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Resilience4j 熔斷降級測試：查詢走 Fail-Open 降級直讀 DB、核心抽獎走 Fail-Closed 拒絕 503")
    void shouldHandleCircuitBreakerFailOpenForReadAndFailClosedForWrite() {
        CircuitBreaker readCb = circuitBreakerRegistry.circuitBreaker("redisCache");
        CircuitBreaker writeCb = circuitBreakerRegistry.circuitBreaker("redisDrawGuard");

        try {
            // 1. 查詢快取熔斷開啟 -> Fail-Open 降級直讀 DB 仍能正常回傳預設 Demo 活動 (ID=1)
            readCb.transitionToOpenState();
            CampaignDetailResponse detail = campaignCacheService.getCampaignDetail(1L);
            assertThat(detail).isNotNull();
            assertThat(detail.id()).isEqualTo(1L);
            assertThat(detail.prizes()).hasSize(4);

            // 2. 抽獎寫入防護層熔斷開啟 -> Fail-Closed 拒絕交易並回傳 503 SERVICE_UNAVAILABLE
            writeCb.transitionToOpenState();
            assertThatThrownBy(() -> lotteryDrawCommandService.draw(
                    1L, testUser.getId(), 1, "cb-test-" + UUID.randomUUID(), "127.0.0.1"))
                    .isInstanceOf(LotteryException.class)
                    .extracting(ex -> ((LotteryException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
        } finally {
            readCb.reset();
            writeCb.reset();
        }
    }

    @Test
    @DisplayName("可觀測性與 K8s 探針測試：首頁轉盤 UI 回傳 200，Actuator readiness 回傳 200 UP，Prometheus 暴露業務指標")
    void shouldExposeHealthProbesAndPrometheusMetrics() throws Exception {
        mockMvc.perform(get("/")
                        .header("X-Forwarded-For", "198.51.100.90"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());
    }
}
