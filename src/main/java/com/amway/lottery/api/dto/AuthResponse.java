package com.amway.lottery.api.dto;

import com.amway.lottery.domain.model.UserRole;

public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        Long userId,
        String username,
        UserRole role
) {}
