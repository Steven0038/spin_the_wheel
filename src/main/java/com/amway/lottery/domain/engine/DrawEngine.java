package com.amway.lottery.domain.engine;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.ProbabilityBps;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * DDD 純領域服務：轉盤機率抽選引擎（無任何資料庫或框架狀態依賴）。
 *
 * <p>演算法說明：
 * <ol>
 *   <li>將所有獎品（含銘謝惠顧）的萬分比機率建立累積分布區間 (CDF / Prefix Sum)，總長度嚴格等於 {@code 10,000}。</li>
 *   <li>從 {@link RandomSource} 產生均勻亂數 {@code roll ∈ [0, 10000)}。</li>
 *   <li>落入 {@code [cumulativePrev, cumulativeCurrent)} 的獎品即為該次抽中項目；機率為 0 的獎品區間寬度為 0，永不會被抽中。</li>
 * </ol>
 */
@Service
public class DrawEngine {

    private final RandomSource randomSource;
    private final OutOfStockStrategy outOfStockStrategy;

    public DrawEngine(RandomSource randomSource, OutOfStockStrategy outOfStockStrategy) {
        this.randomSource = randomSource;
        this.outOfStockStrategy = outOfStockStrategy;
    }

    /**
     * 依設定機率抽選一個候選獎品（尚未執行資料庫庫存原子扣減）。
     */
    public Prize drawCandidate(List<Prize> prizes) {
        Campaign.validatePrizeConfiguration(prizes);
        int roll = randomSource.nextInt(ProbabilityBps.TOTAL_BPS);
        if (roll < 0 || roll >= ProbabilityBps.TOTAL_BPS) {
            throw new LotteryException(ErrorCode.INTERNAL_ERROR, "亂數產生超出合法範圍: " + roll);
        }

        int cumulative = 0;
        for (Prize prize : prizes) {
            int weight = prize.getProbabilityBps();
            if (weight == 0) {
                continue;
            }
            cumulative += weight;
            if (roll < cumulative) {
                return prize;
            }
        }
        // 理論上因 total == 10000 不會走到這裡，作為防禦性保底回傳銘謝惠顧
        return outOfStockStrategy.resolveFallback(null, prizes);
    }

    /**
     * 當實體獎品庫存為 0（或高併發下被搶空）時，透過策略解析降級獎品。
     */
    public Prize resolveOutOfStockFallback(Prize outOfStockPrize, List<Prize> allPrizes) {
        return outOfStockStrategy.resolveFallback(outOfStockPrize, allPrizes);
    }
}
