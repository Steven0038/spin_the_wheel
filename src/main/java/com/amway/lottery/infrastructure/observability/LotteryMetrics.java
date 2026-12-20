package com.amway.lottery.infrastructure.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * 業務與風控可觀測性指標（暴露於 {@code /actuator/prometheus}）。
 * 對應 ASM 維運需求：讓監控面板可即時觀測抽獎延遲、降級率、防超賣觸發數與風控攔截量。
 */
@Component
public class LotteryMetrics {

    private final MeterRegistry registry;
    private final Timer drawTimer;
    private final Counter oversellPreventedCounter;

    public LotteryMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.drawTimer = Timer.builder("lottery.draw.latency")
                .description("抽獎核心交易耗時")
                .register(registry);
        this.oversellPreventedCounter = Counter.builder("lottery.stock.oversell.prevented")
                .description("高併發條件更新攔截到零庫存並優雅降級的次數")
                .register(registry);
    }

    public <T> T recordDrawLatency(Supplier<T> supplier) {
        return drawTimer.record(supplier);
    }

    public void recordDrawOutcome(boolean consolation, boolean fallback) {
        String outcome = fallback ? "fallback_out_of_stock" : (consolation ? "consolation" : "won");
        Counter.builder("lottery.draws.total")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }

    public void recordOversellPrevented() {
        oversellPreventedCounter.increment();
    }

    public void recordSecurityBlock(String reason) {
        Counter.builder("lottery.security.blocked")
                .tag("reason", reason)
                .register(registry)
                .increment();
    }
}
