# 系統架構深度導讀與面試逐點解析（ASM / 高併發微服務視角）

本文件針對筆試題目與實際線上高併發維運（Application Support & Architecture）情境，逐一說明每個核心模組的「為什麼這樣設計」與「如何驗證」。

---

## 1. 為什麼使用整數萬分比 (`ProbabilityBps`) 而不是 `double` / `float`？

- **問題**：浮點數相加會出現 `0.1 + 0.2 = 0.30000000000000004`，導致「機率總和必須等於 100%」校驗不穩或區間邊界漂移。
- **解方**：領域值物件 [`ProbabilityBps`](../src/main/java/com/amway/lottery/domain/model/ProbabilityBps.java) 將 API 的 `BigDecimal` 百分比（如 `12.34%`）無損轉換為整數 `1234`（總和嚴格為 `10,000`），精確支援至 `0.01%` 且絕無精度誤差。
- **演算法**：[`DrawEngine`](../src/main/java/com/amway/lottery/domain/engine/DrawEngine.java) 以 `SecureRandom`（加密安全亂數，避免 `Random` 種子可預測）產生 `roll ∈ [0, 10000)`，對應左閉右開累積區間 `[prev, curr)`；機率為 `0` 的獎品寬度為 `0` 永不被抽中。

---

## 2. 高併發防超賣、防超抽、防死鎖與防重複抽獎的四層設計

### (1) 為什麼把分散式鎖 (`LotteryDrawCommandService`) 與資料庫交易 (`LotteryDrawTransactionExecutor`) 拆成兩個 Bean？
- 若在同一個 `@Transactional` 方法內執行 `tryLock() ... finally unlock()`，Spring AOP 會在方法返回**之後**才 Commit 交易，導致鎖比 DB Commit 更早釋放，高併發下另一個執行緒會讀到尚未提交的舊庫存/舊配額。
- 拆分成外層協調 Service + 內層 `@Transactional` Executor，嚴格確保執行順序：
  `Idempotency 檢查 → Redis 加鎖 → DB Transaction 開始 → 扣配額/扣庫存/寫紀錄 → DB Commit → 寫入冪等快取 → Redis Lua 解鎖`。

### (2) 為什麼 Redis 分散式解鎖必須用 Lua 腳本 (`release_lock.lua`)？
- 若某個 Pod 發生長時間 GC 停頓導致鎖過期被自動釋放，其他 Pod 已拿到新鎖；原本的 Pod 醒來若直接 `DEL key` 會誤刪別人的鎖。
- `release_lock.lua` 在 Redis 單執行緒內原子完成 `GET key == token` 後才 `DEL`，徹底杜絕誤刪。

### (3) 為什麼「單一用戶鎖」加上「資料庫原子條件更新」缺一不可？
- **鎖粒度**：僅鎖 `lottery:lock:user:{campaignId}:{userId}`，不鎖整個活動，避免不同用戶互相阻塞造成吞吐雪崩。
- **防超賣 SQL** (`PrizeRepository.decrementStockAtomically`)：
  ```sql
  UPDATE Prize p
  SET p.remainingStock = p.remainingStock - 1, p.version = p.version + 1
  WHERE p.id = :prizeId AND p.consolation = false AND p.remainingStock >= 1
  ```
  單一 SQL 利用 PostgreSQL 行級排他鎖 (X-Lock) 原子完成檢查與扣減，搭配資料庫層 `CHECK (remaining_stock >= 0)` 雙重兜底；當回傳 `0` 表示最後一件已被搶空，立即透過 `OutOfStockStrategy` 優雅降級為「銘謝惠顧」並上報 `lottery.stock.oversell.prevented` 指標。
- **防死鎖排序**：多次連續抽獎（例如 5 連抽同時抽中獎品 A 與 B）在執行 `UPDATE` 前，統一依 `prizeId ASC` 排序，從根本打破多筆交易交叉鎖定不同列所造成的循環等待 (Circular Wait) 死鎖。
- **雙重冪等防重**：外層 Redis `IdempotencyStore` 攔截連點（處理中回 `409`，已完成直接重播快取結果）；底層 `draw_record` 表的 `UNIQUE (campaign_id, user_id, request_id, draw_seq)` 與交易起始回查作為 Redis 重啟或過期後的持久化防線。

---

## 3. Redis 快取三大防護與 Resilience4j 差異化熔斷策略

- **Cache-Aside + 三大防護** ([`CampaignCacheService`](../src/main/java/com/amway/lottery/infrastructure/cache/CampaignCacheService.java))：
  - **防穿透**：查無活動時寫入短 TTL `__NULL__` 標記，擋掉惡意掃描不存在 ID。
  - **防擊穿**：快取未命中時以互斥鎖單執行緒回源 DB + Double-Check。
  - **防雪崩**：基礎 TTL 加入 `±20%` 隨機抖動錯開過期尖峰。
  - **多 Pod 一致性**：Admin 動態調整獎品配置或實體獎被抽走後立即 `evict` Redis 快取。
- **差異化熔斷策略（面試高分亮點）**：
  - **讀路徑 (`redisCache`) → Fail-Open**：Redis 故障時降級直讀 PostgreSQL，確保前端仍能瀏覽活動頁。
  - **寫路徑 (`redisDrawGuard`) → Fail-Closed**：Redis 鎖/冪等層故障時明確回傳 `503 SERVICE_UNAVAILABLE`，寧可暫時拒絕抽獎也絕不冒帳務錯亂風險；並搭配 `ignoreExceptions: LotteryException` 確保正常業務拒絕（如次數已滿）不會誤觸熔斷器。
  - **執行緒隔離 (`lotteryDraw` Bulkhead)**：限制單 Pod 同時進入抽獎交易的併發數，防止慢查詢耗盡 HikariCP 連線池。
  - **實戰踩坑防範**：Resilience4j 的 fallback 方法皆宣告為 `public`，避開 Resilience4j 2.x 在高併發反射呼叫 `private` fallback 時因 `setAccessible(false)` 競態引發的 `UndeclaredThrowableException`。

---

## 4. 多層風控安全過濾鏈與 OWASP Top 10 檢核

請求進入應用後依固定順序通過四道防線（`/actuator/*` 探針明確豁免，避免誤殺 K8s / ALB 健康檢查）：
1. **`CorrelationIdFilter` (Highest Precedence)**：透傳/生成 `X-Request-Id` 寫入 SLF4J MDC 與回應標頭，支援跨 Pod 根因追蹤 (RCA)。
2. **`IpSecurityFilter`**：優先查 Redis `O(1)` IP 黑名單，再由 `GeoIpService`（MaxMind GeoIP2，使用 `InputStream` 載入避免 Fat JAR 路徑踩坑，且內網/Loopback 自動放行）檢查封鎖國別。
3. **`RateLimitFilter`**：
   - **L1 Google Guava `RateLimiter`**：單 Pod 記憶體令牌桶，零網路開銷保護 JVM。
   - **L2 Redis Lua 分散式限流 (`rate_limit.lua`)**：跨 Pod 共享單 IP 額度；連續觸發限流達門檻自動寫入 Redis+PG 黑名單，累犯升級為永久封鎖。
4. **`JwtAuthenticationFilter` + Spring Security RBAC**：無狀態 HMAC-SHA256 JWT（啟動時強制驗證 `JWT_SECRET >= 32 bytes`）+ Deny-by-Default 權限分級。

### OWASP Top 10 對應檢核表
- **A01 Broken Access Control**：`/api/v1/admin/**` 強制 `ROLE_ADMIN`（Filter Chain + `@PreAuthorize` 雙重驗證）；會員查紀錄與抽獎一律由 JWT `UserPrincipal.userId()` 取值，杜絕 IDOR 越權。
- **A02 Cryptographic Failures**：密碼使用 `BCryptPasswordEncoder`；亂數採用 `SecureRandom`；所有密鑰/密碼完全外部化，Git Repo 零寫死憑證。
- **A03 Injection**：全數使用 Spring Data JPA 參數化查詢與 Bean Validation，零字串拼接 SQL。
- **A04 Insecure Design**：冪等防重、防超賣原子 SQL、防死鎖排序、Fail-Closed 保護核心帳務。
- **A05 Security Misconfiguration**：統一 `GlobalExceptionHandler` 不洩漏 StackTrace；啟用 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`；非 root 容器執行 (`UID 1001`) 與 K8s `allowPrivilegeEscalation: false` + `capabilities.drop: ["ALL"]`。
- **A07 Identification & Auth Failures**：Stateless JWT 驗簽、強制 issuer 與過期檢查、無硬編碼預設管理員帳號密碼（僅由外部 Secret 啟動初始化）。
- **A09 Security Logging & Monitoring Failures**：所有日誌皆附 `traceId`；Prometheus 即時統計限流、黑名單、GeoIP 攔截與防超賣降級次數。
