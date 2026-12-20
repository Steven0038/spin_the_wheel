package com.amway.lottery.infrastructure.security;

import com.amway.lottery.domain.model.UserRole;

/**
 * 存放於 {@code SecurityContextHolder} 的無狀態使用者主體，
 * 所有與個人相關的查詢與抽獎皆強制取用此 {@code userId}，徹底防範 OWASP A01 (IDOR / BOLA)。
 */
public record UserPrincipal(Long userId, String username, UserRole role) {
}
