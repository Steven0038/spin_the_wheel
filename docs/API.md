# REST API 規格書（Spin The Wheel Lottery Service）

- **Base URL**：`http://localhost:8080`（或 AWS EKS ALB DNS）
- **OpenAPI / Swagger UI**：`/swagger-ui.html`（OpenAPI JSON：`/v3/api-docs`）
- **追蹤標頭**：所有請求可自帶 `X-Request-Id`（若未提供系統會自動產生 UUID），並同時寫入回應標頭與錯誤 JSON 的 `traceId`。

---

## 1. 認證 API（公開端點）

### 1.1 註冊一般會員 (`ROLE_USER`)
- `POST /api/v1/auth/register`

```bash
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"alice01","password":"Password123!"}'
```

回應 `201 Created`：
```json
{
  "success": true,
  "message": "註冊成功",
  "data": {
    "accessToken": "<JWT>",
    "tokenType": "Bearer",
    "expiresInSeconds": 3600,
    "userId": 1,
    "username": "alice01",
    "role": "USER"
  },
  "timestamp": "2026-12-20T11:30:00Z"
}
```

### 1.2 登入取得 JWT
- `POST /api/v1/auth/login`

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"alice01","password":"Password123!"}'
```

---

## 2. 會員抽獎與活動查詢 API（需 `ROLE_USER` 或 `ROLE_ADMIN`）

所有受保護端點皆須帶入：`Authorization: Bearer <JWT>`

### 2.1 查詢進行中的活動列表
- `GET /api/v1/campaigns`

### 2.2 查詢單一活動詳情、獎品庫存與個人剩餘抽獎次數（Redis Cache-Aside 加速）
- `GET /api/v1/campaigns/{campaignId}`

### 2.3 執行單次或多次連續抽獎（必帶 `Idempotency-Key`）
- `POST /api/v1/campaigns/{campaignId}/draws`
- 必要 Header：`Idempotency-Key: <UUID>`（相同 Key 重試會直接回傳原抽獎結果，不重扣次數與庫存）

```bash
curl -X POST http://localhost:8080/api/v1/campaigns/1/draws \
  -H "Authorization: Bearer <USER_JWT>" \
  -H "Idempotency-Key: 8f14e45f-ea9a-4d30-9f5e-123456789abc" \
  -H "Content-Type: application/json" \
  -d '{"drawCount": 3}'
```

回應 `200 OK`：
```json
{
  "success": true,
  "message": "抽獎完成",
  "data": {
    "requestId": "8f14e45f-ea9a-4d30-9f5e-123456789abc",
    "campaignId": 1,
    "drawCount": 3,
    "remainingUserDraws": 7,
    "results": [
      {
        "drawRecordId": 101,
        "drawSeq": 1,
        "prizeId": 3,
        "prizeName": "三獎 - 商城 100 元購物金",
        "consolation": false,
        "fallbackOutOfStock": false,
        "createdAt": "2026-12-20T11:31:00Z"
      }
    ]
  }
}
```

### 2.4 查詢個人中獎紀錄（分頁，強制綁定 JWT userId 防 IDOR）
- `GET /api/v1/campaigns/{campaignId}/draws/me?page=0&size=20`

---

## 3. 管理員活動與獎品配置 API（僅限 `ROLE_ADMIN`）

### 3.1 建立新活動與獎品配置
- `POST /api/v1/admin/campaigns`
- 約束：必須恰好包含 **1 個** `consolation: true` 的「銘謝惠顧」，且所有項目 `probabilityPercent` 總和必須嚴格等於 `100.00`（精確至小數後 2 位）。

### 3.2 更新活動基本設定（狀態、效期、每人抽獎次數上限、單批連抽上限）
- `PUT /api/v1/admin/campaigns/{campaignId}`

### 3.3 整批動態修改獎品名稱、庫存與中獎機率（主動失效 Redis 快取）
- `PUT /api/v1/admin/campaigns/{campaignId}/prizes`

```bash
curl -X PUT http://localhost:8080/api/v1/admin/campaigns/1/prizes \
  -H "Authorization: Bearer <ADMIN_JWT>" \
  -H "Content-Type: application/json" \
  -d '{
    "prizes": [
      {"id": 1, "name": "頭獎 - 雙X旗艦禮盒", "consolation": false, "probabilityPercent": 10.00, "totalStock": 20, "remainingStock": 20, "sortOrder": 1},
      {"id": 2, "name": "二獎 - eSpring 折抵券", "consolation": false, "probabilityPercent": 20.00, "totalStock": 50, "remainingStock": 50, "sortOrder": 2},
      {"id": 3, "name": "三獎 - 100 元購物金", "consolation": false, "probabilityPercent": 30.00, "totalStock": 200, "remainingStock": 200, "sortOrder": 3},
      {"id": 4, "name": "銘謝惠顧", "consolation": true, "probabilityPercent": 40.00, "totalStock": null, "remainingStock": null, "sortOrder": 4}
    ]
  }'
```

### 3.4 查詢活動全體中獎紀錄 / 活動統計
- `GET /api/v1/admin/campaigns/{campaignId}/records?page=0&size=20`
- `GET /api/v1/admin/campaigns/{campaignId}/stats`

---

## 4. 管理員風控 API（僅限 `ROLE_ADMIN`）

| 方法與路徑 | 說明 |
| --- | --- |
| `GET /api/v1/admin/risk/blacklist` | 查詢所有 IP 黑名單審計紀錄 |
| `POST /api/v1/admin/risk/blacklist` | 手動封鎖指定 IP（支援臨時 `durationMinutes` 或 `permanent: true`） |
| `DELETE /api/v1/admin/risk/blacklist/{ipAddress}` | 解除指定 IP 黑名單（同步清理 Redis 與 PostgreSQL） |
| `GET /api/v1/admin/risk/geo/blocked-countries` | 查詢目前 GeoIP2 封鎖的 ISO 國家代碼清單 |
| `PUT /api/v1/admin/risk/geo/blocked-countries` | 動態更新 GeoIP2 封鎖國家清單（免重啟即時生效） |

---

## 5. 可觀測性與探針端點

- `GET /actuator/health/readiness`：Kubernetes Readiness Probe & AWS ALB Health Check
- `GET /actuator/health/liveness`：Kubernetes Liveness Probe
- `GET /actuator/prometheus`：Micrometer Prometheus 格式指標

---

## 6. 統一錯誤碼對照

| HTTP | ErrorCode | 說明 |
| --- | --- | --- |
| `400` | `LOTTERY_4001` ~ `LOTTERY_4009` | 參數驗證失敗、機率總和非 100%、超抽上限、活動未開放、缺少 `Idempotency-Key` |
| `401` | `AUTH_4010`, `AUTH_4011` | 未攜帶有效 JWT 或帳密錯誤 |
| `403` | `AUTH_4030`, `SEC_4031`, `SEC_4032` | 權限不足 (RBAC)、來源 IP 在黑名單內、來源國別受 GeoIP2 封鎖 |
| `404` | `LOTTERY_4041`, `LOTTERY_4042` | 找不到指定活動或資源 |
| `409` | `LOTTERY_4091`, `LOTTERY_4092` | 帳號已註冊、相同 `Idempotency-Key` 正在併發處理中 |
| `429` | `SEC_4290`, `LOTTERY_4291` | 觸發雙層限流（附 `Retry-After`）、同一用戶併發抽獎鎖衝突或 Bulkhead 滿載 |
| `503` | `SYS_5030` | 核心寫入路徑 Fail-Closed 熔斷保護中 |
