package com.amway.lottery.domain.engine;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * 生產環境隨機源：使用密碼學安全亂數 {@link SecureRandom}（OWASP A02 規範），
 * 防止攻擊者推測 {@code java.util.Random} 線性同餘種子以預測抽獎結果。
 */
@Component
public class SecureRandomSource implements RandomSource {

    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public int nextInt(int bound) {
        return secureRandom.nextInt(bound);
    }
}
