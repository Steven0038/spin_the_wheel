package com.amway.lottery.api.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Set;

public final class RiskDtos {

    private RiskDtos() {}

    public record BanIpRequest(
            @NotBlank(message = "IP 位址不可為空")
            @Size(max = 64)
            String ipAddress,

            @NotBlank(message = "封鎖原因不可為空")
            @Size(max = 255)
            String reason,

            boolean permanent,

            @Min(value = 1, message = "封鎖分鐘數必須 >= 1")
            Integer durationMinutes
    ) {}

    public record BlockedCountriesRequest(
            Set<String> countryCodes
    ) {}
}
