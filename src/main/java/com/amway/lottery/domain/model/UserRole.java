package com.amway.lottery.domain.model;

/**
 * 系統權限分級（對應 RBAC）：
 * <ul>
 *   <li>{@code USER}：一般會員 / 直銷商 (ABO)，可查看活動、抽獎與查詢個人紀錄</li>
 *   <li>{@code ADMIN}：內部營運人員，可動態配置活動/獎品機率庫存、管理 IP 黑名單與 GeoIP 封鎖區</li>
 * </ul>
 */
public enum UserRole {
    USER,
    ADMIN;

    public String asAuthority() {
        return "ROLE_" + name();
    }
}
