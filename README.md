# Spin The Wheel — High-Concurrency Distributed Lottery Microservice

**繁體中文** | [English](README.en.md)

以 **Java 21 + Spring Boot 3.4 + PostgreSQL 16 + Liquibase + Redis 7 + Resilience4j + Guava + MaxMind GeoIP2** 打造的高併發分散式電商「大轉盤抽獎」微服務，完整覆蓋雲端原生水平擴展（Kubernetes / AWS EKS）、防超賣、防超抽、防死鎖、防重複抽獎、多層風控防禦與可觀測性。

---

## 🌐 AWS EKS 線上展示端點（Live Demo Access URLs）

| 服務入口 | 公開存取網址 | 說明 |
| --- | --- | --- |
| **🎡 互動式大轉盤首頁** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/ | 支援一鍵註冊體驗帳號、單抽/三連抽真實動畫、即時庫存更新、個人中獎紀錄與冪等重送驗證 |
| **📘 Swagger UI (OpenAPI 3)** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/swagger-ui/index.html | 完整互動式 REST API 文件與測試介面 |
| **💚 Readiness Health Probe** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/actuator/health/readiness | Kubernetes Readiness / AWS ALB 健康檢查端點 |
| **📊 Prometheus Metrics** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/actuator/prometheus | 抽獎延遲、防超賣降級計數、限流與風控攔截等即時指標 |
| **🧮 Simple Calculator 共用試玩頁** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/calculator | 第一題純 Java 21 計算機共用同座 EKS 與同一顆 ALB |

> **註**：上述端點部署於最低成本 AWS EKS（`us-east-1`、`1 × t3.medium` Spot + ALB Ingress）；展示期結束並執行 [`docs/AWS_EKS_DEPLOY.md`](docs/AWS_EKS_DEPLOY.md) 清理流程後將停止計費並下線。

---

## 核心特性一覽

| 面向 | 設計與實作重點 |
| --- | --- |
| **領域建模 (DDD)** | 聚合根 `Campaign` 內聚機率總和必為 `100.00%` (`10,000 bps` 整數萬分比防浮點誤差) 與「恰好 1 個銘謝惠顧」不變量；純領域服務 `DrawEngine` 使用 `SecureRandom` + CDF 區間抽選，完全無框架依賴。 |
| **輕量 CQRS** | Command Side (`LotteryDrawCommandService`, `AdminCampaignCommandService`) 走寫庫與強一致防護；Query Side (`CampaignQueryService`, `DrawRecordQueryService`) 走 Redis Cache-Aside 與唯讀交易。 |
| **零超賣 / 零超抽 / 防死鎖** | 1) 外層 `Idempotency-Key` + 用戶級 Redis Lua 分散式鎖；<br>2) 內層獨立 `@Transactional` Bean 確保 DB Commit 後才解鎖；<br>3) 資料庫條件原子更新 `remaining_stock >= 1` 與 `used_count + drawCount <= maxDraws`；<br>4) 多連抽實體獎項依 `prizeId ASC` 排序扣庫存打破循環等待死鎖；<br>5) 售罄時透過 `OutOfStockStrategy` 優雅降級為「銘謝惠顧」。 |
| **快取三大防護** | Redis Cache-Aside + 空值短 TTL（防穿透）+ 回源互斥鎖（防擊穿）+ TTL ±20% 隨機抖動（防雪崩）；Admin 動態調整獎品或中獎扣庫存後立即主動失效，多 Pod 天然強一致。 |
| **容錯與熔斷 (Resilience4j)** | 讀取快取 `redisCache` 採 **Fail-Open**（Redis 異常直讀 DB 保可用性）；核心寫入 `redisDrawGuard` 採 **Fail-Closed**（拒絕寫入回 503 保帳務安全）；`lotteryDraw` **Bulkhead** 保護資料庫連線池。 |
| **多層安全與風控 (OWASP Top 10)** | 過濾器嚴格順序：`CorrelationIdFilter (MDC)` → `IpSecurityFilter (Redis+PG 黑名單 / GeoIP2 國別封鎖)` → `RateLimitFilter (Guava L1 + Redis Lua L2 + 超限自動拉黑)` → `JwtAuthenticationFilter (Stateless JWT + RBAC)`。 |
| **可觀測性與維運** | 透傳 `X-Request-Id` 寫入日誌 MDC 與回應標頭；Actuator `/actuator/health/readiness` & `/liveness` 探針；`/actuator/prometheus` 暴露抽獎延遲、防超賣降級數與風控攔截指標；Swagger UI `/swagger-ui.html`。 |

---

## 系統架構圖

### 1. AWS EKS 雲端原生與多層防禦微服務架構

```mermaid
flowchart TB
    User["Member / Admin Client"] -->|HTTP / HTTPS| ALB["AWS Application Load Balancer\n(ALB Ingress, target-type: ip)"]

    subgraph EKS["AWS EKS Cluster (us-east-1, K8s 1.37, t3.medium Spot, OIDC + IRSA)"]
        ALB -->|Readiness Probe & Routing| Svc["K8s Service: spin-the-wheel\n(ClusterIP :80 -> :8080)"]
        HPA["HorizontalPodAutoscaler\n(2..6 Pods, CPU 70% / Mem 80%)"] -.->|Auto Scale| Pod

        subgraph Pod["spin-the-wheel Pods (Non-Root UID 1001, JRE 21 Alpine)"]
            direction TB
            F1["1. CorrelationIdFilter\n(X-Request-Id -> SLF4J MDC)"]
            F2["2. IpSecurityFilter\n(Redis/PG Blacklist + MaxMind GeoIP2)"]
            F3["3. RateLimitFilter\n(L1 Guava + L2 Redis Lua + Auto-Ban)"]
            F4["4. JwtAuthenticationFilter\n(Stateless JWT + RBAC)"]
            F1 --> F2 --> F3 --> F4

            F4 --> CmdSide["CQRS Command Side\nLotteryDraw / AdminCampaign / Auth\n(Resilience4j Bulkhead + Fail-Closed CB)"]
            F4 --> QrySide["CQRS Query Side\nCampaignQuery / DrawRecordQuery\n(Cache-Aside + Fail-Open CB)"]
            CmdSide --> Domain["DDD Pure Domain\nCampaign Aggregate + ProbabilityBps\nDrawEngine (SecureRandom CDF)"]
            Obs["Observability\n/actuator/health/readiness\n/actuator/prometheus & Swagger UI"]
        end

        subgraph DataPlane["In-Cluster Private Data Layer (Strictly ClusterIP)"]
            Redis[("Redis 7\nLua Distributed Lock\nIdempotency Store\nCache-Aside (Anti-Penetration/Breakdown/Avalanche)\nLua Rate Limit & Hot IP Blacklist")]
            PG[("PostgreSQL 16 (Liquibase)\nAtomic Stock & Quota SQL\nCHECK & UNIQUE Constraints\nDraw Records & IP Audit")]
        end

        CmdSide --> Redis
        CmdSide --> PG
        QrySide --> Redis
        QrySide --> PG
        F2 --> Redis
        F3 --> Redis
        F3 --> PG
    end
```

### 2. 高併發防超賣、防超抽與防死鎖抽獎時序（內外雙 Bean 設計）

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant Filters as Security & RateLimit Filters
    participant Cmd as LotteryDrawCommandService
    participant Redis as Redis 7 (Lua)
    participant Tx as LotteryDrawTransactionExecutor
    participant Engine as DrawEngine (Pure Domain)
    participant PG as PostgreSQL 16

    Client->>Filters: POST /api/v1/campaigns/{id}/draws (JWT + Idempotency-Key)
    Filters->>Cmd: Pass IP/GeoIP, Guava+Redis RateLimit, JWT

    Cmd->>Redis: tryAcquire(idemKey)
    alt Completed Idempotency Hit
        Redis-->>Client: Replay cached DrawResponse (200 OK)
    else In-Progress Duplicate Click
        Redis-->>Client: Reject 409 DUPLICATE_REQUEST_IN_PROGRESS
    end

    Cmd->>Redis: SET lock:user:{cid}:{uid} token NX PX ttl
    Cmd->>Tx: executeAtomicDraw() [Begin DB Transaction]
    Tx->>PG: Check DB draw_record idempotency fallback
    Tx->>PG: Atomic Quota UPDATE (used_count + N <= max_draws)
    Tx->>Engine: drawCandidate() x N (SecureRandom CDF, 10000 bps)
    Note over Tx,PG: Sort physical prizes by prizeId ASC to prevent Deadlock
    loop Each Physical Prize (sorted by prizeId ASC)
        Tx->>PG: UPDATE prize SET remaining_stock = remaining_stock - 1 WHERE remaining_stock >= 1
        alt updated == 0 (Out of Stock under Concurrency)
            Tx->>Engine: resolveOutOfStockFallback() -> Consolation Prize
        end
    end
    Tx->>PG: Batch INSERT draw_record (UNIQUE idempotency key)
    Tx-->>Cmd: DB Transaction COMMIT
    Cmd->>Redis: markCompleted(idemKey, payload) & evict(campaignCache)
    Cmd->>Redis: EVAL release_lock.lua (verify token then DEL)
    Cmd-->>Client: 200 OK DrawResponse + X-Request-Id
```

### 3. 核心資料模型（Liquibase 版控 Schema）

```mermaid
erDiagram
    users ||--o{ user_draw_quota : has
    users ||--o{ draw_record : wins
    campaign ||--|{ prize : contains
    campaign ||--o{ user_draw_quota : tracks
    campaign ||--o{ draw_record : logs
    prize ||--o{ draw_record : awarded_in

    users {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR password_hash
        VARCHAR role
        TIMESTAMPTZ created_at
    }
    campaign {
        BIGINT id PK
        VARCHAR name
        VARCHAR status
        INT max_draws_per_user
        INT max_batch_draw_size
        TIMESTAMPTZ start_time
        TIMESTAMPTZ end_time
        BIGINT version
    }
    prize {
        BIGINT id PK
        BIGINT campaign_id FK
        VARCHAR name
        BOOLEAN is_consolation
        INT probability_bps
        INT total_stock
        INT remaining_stock
        BIGINT version
    }
    user_draw_quota {
        BIGINT id PK
        BIGINT campaign_id FK
        BIGINT user_id FK
        INT used_count
    }
    draw_record {
        BIGINT id PK
        VARCHAR request_id
        INT draw_seq
        BIGINT campaign_id FK
        BIGINT user_id FK
        BIGINT prize_id FK
        BOOLEAN is_consolation
        BOOLEAN is_fallback
        VARCHAR client_ip
    }
    ip_blacklist {
        BIGINT id PK
        VARCHAR ip_address UK
        VARCHAR reason
        VARCHAR country_code
        INT violation_count
        BOOLEAN permanent
        TIMESTAMPTZ expires_at
    }
```

---

## 專案架構

```text
spin_the_wheel/
├── src/main/java/com/amway/lottery/
│   ├── api/                 # REST Controllers, Java 21 Record DTOs, GlobalExceptionHandler
│   ├── application/         # 輕量 CQRS: command/ (抽獎、活動管理、認證) & query/ (快取查詢、紀錄統計)
│   ├── config/              # SecurityConfig, LotteryProperties, OpenApiConfig, BootstrapAdminRunner
│   ├── domain/              # DDD Aggregate/Entity/ValueObject (ProbabilityBps) & 純領域 DrawEngine
│   └── infrastructure/      # JPA Repositories, Redis Lua 鎖/冪等/快取/限流, GeoIP2, JWT, Metrics, MDC
├── src/main/resources/
│   ├── db/changelog/        # Liquibase 版本控管 (含 CHECK / UNIQUE 約束與 Demo 活動種子資料)
│   ├── lua/                 # release_lock.lua, rate_limit.lua
│   └── application*.yml     # 100% 外部化環境變數配置 (dev / prod)
├── src/test/                # 單元 + 10萬次蒙地卡羅 + 50執行緒防超賣 + 資安風控/熔斷整合測試
├── nginx/nginx.conf         # 本機雙實例負載平衡示範
├── load-test/               # Apache JMeter 壓測腳本與 PostgreSQL 帳務對帳 SQL
├── k8s/                     # Kustomize + 最低成本 AWS EKS (eksctl) + HPA + ALB Ingress
└── docs/                    # API 規格、AWS EKS 部署指南、面試逐行架構解說
```

---

## 快速啟動

### 1. 執行自動化測試（零外部相依，使用 H2 PostgreSQL 模式 + InMemory 實作）

```bash
mvn clean verify
```

驗證內容包含：
- `DrawEngineTest`：CDF 邊界、0%/0.01%/100% 極端機率、100,000 次蒙地卡羅統計分布驗證
- `LotteryConcurrencyIntegrationTest`：50 執行緒搶 5 件 100% 中獎庫存（證明 0 超賣）、單用戶 15 並發防超抽、同 `Idempotency-Key` 10 並發防重複
- `SecurityAndRiskIntegrationTest`：401/403 RBAC、動態修改獎品機率、L2 限流 429 與自動拉黑、GeoIP2 封鎖、Resilience4j Fail-Open/Fail-Closed、Actuator & Prometheus
- Liquibase Migration + Hibernate `ddl-auto: validate` 雙重驗證 + JaCoCo 覆蓋率報表 (`target/site/jacoco/index.html`)

### 2. 本機 Docker Compose 雙實例叢集啟動（Nginx + 2×App + PostgreSQL 16 + Redis 7）

```bash
cp .env.example .env
# 請編輯 .env，將 CHANGE_ME_* 替換為隨機安全密碼與至少 32 bytes 的 JWT_SECRET

docker compose up -d --build

# 確認就緒探針與 Swagger UI
curl -i http://localhost:8080/actuator/health/readiness
# 瀏覽器開啟 http://localhost:8080/swagger-ui.html
```

---

## 延伸閱讀文件

- **完整 REST API 規格與 cURL 範例**：[`docs/API.md`](docs/API.md)
- **AWS EKS 最低成本部署與清理手冊**：[`docs/AWS_EKS_DEPLOY.md`](docs/AWS_EKS_DEPLOY.md)
- **高併發與資安設計深度解說（含 OWASP 檢核）**：[`docs/INTERVIEW_WALKTHROUGH.md`](docs/INTERVIEW_WALKTHROUGH.md)
- **JMeter 壓測與資料庫對帳腳本**：[`load-test/README.md`](load-test/README.md)
