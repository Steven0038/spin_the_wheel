package com.amway.lottery.domain.engine;

import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.domain.model.Prize;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class FallbackToConsolationStrategy implements OutOfStockStrategy {

    @Override
    public Prize resolveFallback(Prize outOfStockPrize, List<Prize> allPrizes) {
        return allPrizes.stream()
                .filter(Prize::isConsolation)
                .findFirst()
                .orElseThrow(() -> new LotteryException(
                        ErrorCode.INVALID_PRIZE_CONFIG, "找不到活動的「銘謝惠顧」降級獎品"));
    }
}
