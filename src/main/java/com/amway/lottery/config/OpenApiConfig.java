package com.amway.lottery.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI spinTheWheelOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Spin The Wheel — 電商轉盤抽獎微服務 API")
                        .version("v1.0.0")
                        .description("""
                                高併發、可水平擴展之電商轉盤抽獎後端服務。
                                具備：單抽與多連抽、動態獎品機率與庫存配置、冪等防重複、防超賣、防超抽、
                                Guava + Redis 雙層限流、異常 IP 黑名單、GeoIP2 地區封鎖與 Resilience4j 熔斷保護。
                                """)
                        .contact(new Contact().name("Steven Chan")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("請先呼叫 /api/v1/auth/login 或 /register 取得 JWT Token")));
    }
}
