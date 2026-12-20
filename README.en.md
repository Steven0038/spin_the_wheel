# Spin The Wheel — High-Concurrency Distributed Lottery Microservice

[繁體中文](README.md) | **English**

A high-concurrency, cloud-native distributed eCommerce **Spin-The-Wheel Lottery Microservice** built with **Java 21, Spring Boot 3.4, PostgreSQL 16, Liquibase, Redis 7, Resilience4j, Google Guava, and MaxMind GeoIP2**. Designed for horizontal scaling on Kubernetes / AWS EKS with strict guarantees for zero overselling, zero overdrawing, deadlock prevention, idempotency, multi-layer risk control, and full observability.

---

## 🌐 Live Demo — AWS EKS Public Access URLs

| Entry Point | Public URL | Description |
| --- | --- | --- |
| **🎡 Interactive Spin-The-Wheel UI** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/ | One-click demo registration, live single / 3x wheel spins, real-time stock bars, draw history & idempotency replay check |
| **📘 Swagger UI (OpenAPI 3)** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/swagger-ui/index.html | Interactive REST API explorer & live try-out console |
| **💚 Readiness Health Probe** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/actuator/health/readiness | Kubernetes Readiness & AWS ALB target health endpoint |
| **📊 Prometheus Metrics** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/actuator/prometheus | Real-time draw latency, oversell-prevented counters & security block metrics |
| **🧮 Simple Calculator Demo (Shared ALB)** | http://k8s-spinthew-spinthew-0a6fa3de26-114559061.us-east-1.elb.amazonaws.com/calculator | Pure Java 21 calculator hosted on the same EKS cluster & ALB |

> **Note**: Hosted on a minimal-cost AWS EKS demo cluster (`us-east-1`, `1 × t3.medium` Spot + ALB Ingress). Teardown instructions are documented in [`docs/AWS_EKS_DEPLOY.md`](docs/AWS_EKS_DEPLOY.md).

---

## Key Capabilities

| Area | Architecture & Implementation |
| --- | --- |
| **Domain-Driven Design (DDD)** | Aggregate root `Campaign` enforces strict invariants: total probability must equal `100.00%` (`10,000 bps` integer basis points to eliminate floating-point drift) and exactly 1 consolation prize. Pure domain `DrawEngine` uses `SecureRandom` + CDF intervals with zero framework dependencies. |
| **Lightweight CQRS** | Command Side (`LotteryDrawCommandService`, `AdminCampaignCommandService`) enforces strong consistency; Query Side (`CampaignQueryService`, `DrawRecordQueryService`) uses Redis Cache-Aside and read-only transactions. |
| **Zero Oversell / Zero Overdraw / Deadlock-Free** | 1) Outer `Idempotency-Key` + user-scoped Redis Lua distributed lock;<br>2) Inner `@Transactional` bean guarantees DB commit completes before lock release;<br>3) Atomic conditional SQL (`remaining_stock >= 1` & `used_count + drawCount <= maxDraws`);<br>4) Multi-draw physical prizes are sorted by `prizeId ASC` prior to `UPDATE` to break circular-wait deadlocks;<br>5) Out-of-stock draws gracefully fall back to the consolation prize via `OutOfStockStrategy`. |
| **3-Layer Cache Protection** | Redis Cache-Aside with short-TTL null sentinels (anti-penetration), mutex rebuild lock (anti-breakdown), and ±20% TTL jitter (anti-avalanche). Immediate eviction on admin prize changes or stock depletion keeps multi-Pod state consistent. |
| **Fault Tolerance (Resilience4j)** | Read cache (`redisCache`) uses **Fail-Open** (falls back to PostgreSQL to preserve availability); core draw path (`redisDrawGuard`) uses **Fail-Closed** (returns `503` to protect financial/inventory integrity); `lotteryDraw` **Bulkhead** protects HikariCP connection pools. |
| **Defense-in-Depth & OWASP Top 10** | Strict filter chain order: `CorrelationIdFilter (MDC)` → `IpSecurityFilter (Redis+PG Blacklist / GeoIP2)` → `RateLimitFilter (Guava L1 + Redis Lua L2 + Auto-Ban)` → `JwtAuthenticationFilter (Stateless JWT + RBAC)`. |
| **Observability & Operations** | Propagates `X-Request-Id` into SLF4J MDC and response headers; exposes `/actuator/health/readiness`, `/liveness`, `/actuator/prometheus`, and `/swagger-ui.html`. |

---

## System Architecture Diagrams

### 1. AWS EKS Cloud-Native & Defense-in-Depth Microservice Architecture

```mermaid
flowchart TB
    User["Member / Admin Client"] -->|HTTP / HTTPS| ALB["AWS Application Load Balancer\n(ALB Ingress, target-type: ip)"]

    subgraph EKS["AWS EKS Cluster (us-east-1, K8s 1.37, t3.medium Spot, OIDC + IRSA)"]
        ALB -->|Readiness Probe & Routing| Svc["K8s Service: spin-the-wheel\n(ClusterIP :80 -> :8080)"]
        HPA["HorizontalPodAutoscaler\n(2..3 Pods, CPU 70% / Mem 85%)"] -.->|Auto Scale| Pod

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
            Obs["Observability & UI\n/ (Spin Wheel UI), /swagger-ui.html\n/actuator/health/readiness & /prometheus"]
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

### 2. High-Concurrency Atomic Draw Sequence (Outer Lock/Idempotency + Inner `@Transactional`)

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

### 3. Core Database Schema (Liquibase Managed)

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

## Project Structure

```text
spin_the_wheel/
├── src/main/java/com/amway/lottery/
│   ├── api/                 # REST Controllers, Java 21 Record DTOs, GlobalExceptionHandler
│   ├── application/         # Lightweight CQRS: command/ & query/
│   ├── config/              # SecurityConfig, LotteryProperties, OpenApiConfig, BootstrapAdminRunner
│   ├── domain/              # DDD Aggregate/Entity/ValueObject (ProbabilityBps) & pure DrawEngine
│   └── infrastructure/      # JPA Repositories, Redis Lua Lock/Idempotency/Cache/RateLimit, GeoIP2, JWT, Metrics, MDC
├── src/main/resources/
│   ├── static/index.html    # Interactive Spin-The-Wheel web UI served at `/`
│   ├── db/changelog/        # Liquibase migrations (CHECK/UNIQUE constraints + demo campaign seed)
│   ├── lua/                 # release_lock.lua, rate_limit.lua
│   └── application*.yml     # 100% externalized environment-driven configuration
├── src/test/                # Unit + 100k Monte Carlo + 50-thread zero-oversell + Security/Risk/CircuitBreaker tests
├── nginx/nginx.conf         # Local 2-instance load-balanced Nginx config
├── load-test/               # Apache JMeter test plan & PostgreSQL reconciliation SQL
├── k8s/                     # Kustomize + minimal-cost AWS EKS (eksctl) + HPA + ALB Ingress
└── docs/                    # API spec, AWS EKS deployment guide, architecture walkthrough
```

---

## Quick Start

### 1. Run Automated Verification Suite (Zero external dependencies)

```bash
mvn clean verify
```

Covers:
- `DrawEngineTest`: CDF boundaries, extreme probabilities (`0%` / `0.01%` / `100%`), 100,000-trial Monte Carlo distribution check
- `LotteryConcurrencyIntegrationTest`: 50 concurrent threads racing for 5 physical prizes (proves 0 oversell), 15 concurrent single-user draws (proves 0 overdraw), 10 concurrent retries with identical `Idempotency-Key`
- `SecurityAndRiskIntegrationTest`: 401/403 RBAC, live prize probability updates, L2 rate limit (429) & auto-ban (403), GeoIP2 region blocking, Resilience4j Fail-Open/Fail-Closed, Actuator & Prometheus
- Liquibase migration + Hibernate `ddl-auto: validate` + JaCoCo coverage report (`target/site/jacoco/index.html`)

### 2. Local Multi-Instance Docker Compose (Nginx + 2×App + PostgreSQL 16 + Redis 7)

```bash
cp .env.example .env
# Edit .env to replace CHANGE_ME_* placeholders with strong passwords and a >=32-byte JWT_SECRET

docker compose up -d --build
curl -i http://localhost:8080/actuator/health/readiness
```

---

## Further Documentation

- **REST API Reference & cURL Examples**: [`docs/API.md`](docs/API.md)
- **AWS EKS Minimal-Cost Deployment & Teardown Runbook**: [`docs/AWS_EKS_DEPLOY.md`](docs/AWS_EKS_DEPLOY.md)
- **Architecture & OWASP Top 10 Deep-Dive Walkthrough**: [`docs/INTERVIEW_WALKTHROUGH.md`](docs/INTERVIEW_WALKTHROUGH.md)
- **Apache JMeter Load Testing & Reconciliation SQL**: [`load-test/README.md`](load-test/README.md)
