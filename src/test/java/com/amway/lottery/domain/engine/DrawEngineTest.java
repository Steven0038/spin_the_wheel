package com.amway.lottery.domain.engine;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.ProbabilityBps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class DrawEngineTest {

    private final OutOfStockStrategy fallbackStrategy = new FallbackToConsolationStrategy();

    private List<Prize> samplePrizes() {
        return List.of(
                Prize.forTest(1L, 1L, "頭獎", false, 500, 10, 10, 1),    // [0, 500)
                Prize.forTest(2L, 1L, "二獎", false, 1500, 50, 50, 2),   // [500, 2000)
                Prize.forTest(3L, 1L, "三獎", false, 3000, 200, 200, 3), // [2000, 5000)
                Prize.forTest(4L, 1L, "銘謝惠顧", true, 5000, null, null, 4) // [5000, 10000)
        );
    }

    @Test
    @DisplayName("確定性邊界測試：精準驗證累積機率區間左閉右開邊界 [start, end)")
    void shouldMatchExactCdfIntervalBoundaries() {
        List<Prize> prizes = samplePrizes();
        AtomicInteger nextRoll = new AtomicInteger(0);
        DrawEngine engine = new DrawEngine(bound -> nextRoll.get(), fallbackStrategy);

        nextRoll.set(0);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(1L);

        nextRoll.set(499);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(1L);

        nextRoll.set(500);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(2L);

        nextRoll.set(1999);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(2L);

        nextRoll.set(2000);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(3L);

        nextRoll.set(4999);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(3L);

        nextRoll.set(5000);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(4L);

        nextRoll.set(9999);
        assertThat(engine.drawCandidate(prizes).getId()).isEqualTo(4L);
    }

    @Test
    @DisplayName("極端機率測試：0% 永不抽中、0.01% (1 bps) 僅 roll=0 命中、100% 必中")
    void shouldHandleExtremeProbabilitiesAccurately() {
        List<Prize> extremePrizes = List.of(
                Prize.forTest(1L, 1L, "零機率獎品", false, 0, 10, 10, 1),
                Prize.forTest(2L, 1L, "極稀有大獎 (0.01%)", false, 1, 1, 1, 2),
                Prize.forTest(3L, 1L, "銘謝惠顧 (99.99%)", true, 9999, null, null, 3)
        );

        AtomicInteger nextRoll = new AtomicInteger(0);
        DrawEngine engine = new DrawEngine(bound -> nextRoll.get(), fallbackStrategy);

        nextRoll.set(0);
        assertThat(engine.drawCandidate(extremePrizes).getId()).isEqualTo(2L);

        nextRoll.set(1);
        assertThat(engine.drawCandidate(extremePrizes).getId()).isEqualTo(3L);

        nextRoll.set(9999);
        assertThat(engine.drawCandidate(extremePrizes).getId()).isEqualTo(3L);

        // 100% 實體獎 + 0% 銘謝惠顧
        List<Prize> guaranteedWin = List.of(
                Prize.forTest(10L, 1L, "必中獎品", false, 10000, 100, 100, 1),
                Prize.forTest(11L, 1L, "銘謝惠顧", true, 0, null, null, 2)
        );
        for (int roll : new int[]{0, 1, 4999, 9999}) {
            nextRoll.set(roll);
            assertThat(engine.drawCandidate(guaranteedWin).getId()).isEqualTo(10L);
        }
    }

    @Test
    @DisplayName("蒙地卡羅統計驗證：100,000 次 SecureRandom 抽獎分布符合設定機率 (±0.5%)")
    void shouldFollowConfiguredProbabilityDistributionInMonteCarloSimulation() {
        List<Prize> prizes = samplePrizes();
        DrawEngine engine = new DrawEngine(new SecureRandomSource(), fallbackStrategy);

        int trials = 100_000;
        Map<Long, Integer> counts = new HashMap<>();
        for (int i = 0; i < trials; i++) {
            Prize won = engine.drawCandidate(prizes);
            counts.merge(won.getId(), 1, Integer::sum);
        }

        assertThat((double) counts.getOrDefault(1L, 0) / trials).isCloseTo(0.05, within(0.005));
        assertThat((double) counts.getOrDefault(2L, 0) / trials).isCloseTo(0.15, within(0.005));
        assertThat((double) counts.getOrDefault(3L, 0) / trials).isCloseTo(0.30, within(0.005));
        assertThat((double) counts.getOrDefault(4L, 0) / trials).isCloseTo(0.50, within(0.005));
    }

    @Test
    @DisplayName("庫存歸零降級策略：實體獎售罄時優雅降級為銘謝惠顧")
    void shouldFallbackToConsolationWhenPhysicalPrizeOutOfStock() {
        List<Prize> prizes = samplePrizes();
        DrawEngine engine = new DrawEngine(new SecureRandomSource(), fallbackStrategy);

        Prize fallback = engine.resolveOutOfStockFallback(prizes.get(0), prizes);
        assertThat(fallback.isConsolation()).isTrue();
        assertThat(fallback.getId()).isEqualTo(4L);
    }

    @Test
    @DisplayName("領域不變量校驗：機率總和不等於 100% 或銘謝惠顧數量非 1 應拋出異常")
    void shouldRejectInvalidPrizeConfigurations() {
        List<Prize> sumNot100 = List.of(
                Prize.forTest(1L, 1L, "頭獎", false, 4000, 10, 10, 1),
                Prize.forTest(2L, 1L, "銘謝惠顧", true, 5000, null, null, 2)
        );
        assertThatThrownBy(() -> Campaign.validatePrizeConfiguration(sumNot100))
                .isInstanceOf(LotteryException.class)
                .extracting(ex -> ((LotteryException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PROBABILITY);

        List<Prize> missingConsolation = List.of(
                Prize.forTest(1L, 1L, "頭獎", false, 10000, 10, 10, 1)
        );
        assertThatThrownBy(() -> Campaign.validatePrizeConfiguration(missingConsolation))
                .isInstanceOf(LotteryException.class)
                .extracting(ex -> ((LotteryException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PRIZE_CONFIG);

        // 超過兩位小數之機率應被 ProbabilityBps 拒絕
        assertThatThrownBy(() -> ProbabilityBps.fromPercentage(new BigDecimal("12.345")))
                .isInstanceOf(LotteryException.class)
                .extracting(ex -> ((LotteryException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_PROBABILITY);
    }
}
