package com.amway.lottery.domain.engine;

import com.amway.lottery.domain.model.Prize;

import java.util.List;

/**
 * 獎品庫存耗盡時的降級策略（Strategy Pattern）。
 *
 * <p>電商實務常見兩種策略：
 * <ol>
 *   <li><b>降級為「銘謝惠顧」（本系統預設）</b>：不改變其餘獎品的原始中獎機率與成本預算模型。</li>
 *   <li>動態重新分配權重給仍有庫存的獎品：可透過實作此介面輕鬆切換。</li>
 * </ol>
 */
public interface OutOfStockStrategy {

    Prize resolveFallback(Prize outOfStockPrize, List<Prize> allPrizes);
}
