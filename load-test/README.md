# Apache JMeter 高併發壓測指南與帳務一致性驗收

本目錄提供標準化 Apache JMeter 壓測腳本 [`lottery-load-test.jmx`](lottery-load-test.jmx)，可用於對本機 `docker-compose`（Nginx + 2×App + PostgreSQL + Redis）或 AWS EKS ALB 公開端點進行高併發抽獎驗證。

## 1. 執行壓測（Non-GUI 模式）

```bash
# 對本機 docker-compose 壓測（100 併發用戶，每人抽 2 次）
jmeter -n -t load-test/lottery-load-test.jmx \
  -Jprotocol=http \
  -Jhost=localhost \
  -Jport=8080 \
  -JcampaignId=1 \
  -Jthreads=100 \
  -JrampUp=5 \
  -JdrawLoops=2 \
  -l load-test/results.jtl \
  -e -o load-test/html-report

# 對 AWS EKS ALB 公開端點壓測
jmeter -n -t load-test/lottery-load-test.jmx \
  -Jprotocol=http \
  -Jhost=<YOUR_ALB_DNS_NAME> \
  -Jport=80 \
  -JcampaignId=1 \
  -Jthreads=50 \
  -JrampUp=5 \
  -JdrawLoops=2 \
  -l load-test/eks-results.jtl
```

> **提示**：腳本為每個虛擬用戶自動注入不同的 `X-Forwarded-For: 198.51.100.<threadNum>` 以模擬真實分散用戶 IP；若欲專門壓測「單 IP 觸發 429 限流與自動拉黑」，可將該 Header 改為固定 IP。

## 2. 壓測後 PostgreSQL 帳務強一致性驗收 SQL

壓測結束後，連線至 PostgreSQL 執行以下四條核對 SQL，**預期全部為 0 異常**：

```sql
-- 驗收 1：零超賣檢查（所有實體獎品剩餘庫存必 >= 0）
SELECT id, name, total_stock, remaining_stock
FROM prize
WHERE is_consolation = FALSE AND remaining_stock < 0;
-- 預期：0 rows

-- 驗收 2：庫存對帳（total_stock - remaining_stock 必嚴格等於實際中獎發放數）
SELECT p.id,
       p.name,
       p.total_stock,
       p.remaining_stock,
       (p.total_stock - p.remaining_stock) AS deducted_stock,
       COUNT(dr.id) AS actual_awarded
FROM prize p
LEFT JOIN draw_record dr ON dr.prize_id = p.id
WHERE p.is_consolation = FALSE
GROUP BY p.id, p.name, p.total_stock, p.remaining_stock
HAVING (p.total_stock - p.remaining_stock) <> COUNT(dr.id);
-- 預期：0 rows

-- 驗收 3：單用戶防超抽檢查（無人超過活動設定的 max_draws_per_user）
SELECT q.campaign_id, q.user_id, q.used_count, c.max_draws_per_user
FROM user_draw_quota q
JOIN campaign c ON c.id = q.campaign_id
WHERE q.used_count > c.max_draws_per_user;
-- 預期：0 rows

-- 驗收 4：配額總和 vs 中獎紀錄總數對帳
SELECT q.campaign_id,
       q.user_id,
       q.used_count,
       COUNT(dr.id) AS record_count
FROM user_draw_quota q
LEFT JOIN draw_record dr
  ON dr.campaign_id = q.campaign_id AND dr.user_id = q.user_id
GROUP BY q.campaign_id, q.user_id, q.used_count
HAVING q.used_count <> COUNT(dr.id);
-- 預期：0 rows
```

## 3. Prometheus 關鍵可觀測性指標

壓測期間可即時查詢 `/actuator/prometheus` 觀察：
- `lottery_draw_latency_seconds_*`：核心抽獎 P95/P99 延遲
- `lottery_draws_total{outcome="won|consolation|fallback_out_of_stock"}`：中獎、銘謝惠顧與售罄降級計數
- `lottery_stock_oversell_prevented_total`：資料庫原子條件更新攔截到零庫存並優雅降級次數
- `lottery_security_blocked_total{reason="..."}`：黑名單、GeoIP 與雙層限流攔截次數
