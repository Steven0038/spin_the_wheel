package com.amway.lottery.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AuthRequest(
        @Schema(description = "使用者帳號", example = "member01")
        @NotBlank(message = "帳號不可為空")
        @Size(min = 3, max = 64, message = "帳號長度須為 3 ~ 64 字元")
        String username,

        @Schema(description = "登入密碼（至少 8 碼）", example = "StrongPass123!")
        @NotBlank(message = "密碼不可為空")
        @Size(min = 8, max = 100, message = "密碼長度須為 8 ~ 100 字元")
        String password
) {}
