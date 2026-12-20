package com.amway.lottery;

import com.amway.lottery.api.dto.DrawResponse;
import com.amway.lottery.api.exception.ErrorCode;
import com.amway.lottery.api.exception.LotteryException;
import com.amway.lottery.application.command.LotteryDrawCommandService;
import com.amway.lottery.domain.model.Campaign;
import com.amway.lottery.domain.model.CampaignStatus;
import com.amway.lottery.domain.model.DrawRecord;
import com.amway.lottery.domain.model.Prize;
import com.amway.lottery.domain.model.User;
import com.amway.lottery.domain.model.UserDrawQuota;
import com.amway.lottery.domain.model.UserRole;
import com.amway.lottery.infrastructure.persistence.CampaignRepository;
import com.amway.lottery.infrastructure.persistence.DrawRecordRepository;
import com.amway.lottery.infrastructure.persistence.PrizeRepository;
import com.amway.lottery.infrastructure.persistence.UserDrawQuotaRepository;
import com.amway.lottery.infrastructure.persistence.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class LotteryConcurrencyIntegrationTest {

    @Autowired
    private LotteryDrawCommandService drawCommandService;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private PrizeRepository prizeRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserDrawQuotaRepository quotaRepository;

    @Autowired
    private DrawRecordRepository drawRecordRepository;

    @Test
    @DisplayName("高併發防超賣測試：50 執行緒同時搶 5 件 100% 中獎庫存，保證精準發放 5 件、45 次降級、庫存歸零不為負")
    void shouldPreventOversellUnder50ConcurrentUsers() throws Exception {
        Instant now = Instant.now();
        Campaign campaign = campaignRepository.save(new Campaign(
                "高併發搶購轉盤-" + UUID.randomUUID(),
                "50人搶5件頭獎零超賣驗證",
                CampaignStatus.ACTIVE,
                1,
                1,
                now.minus(1, ChronoUnit.HOURS),
                now.plus(1, ChronoUnit.DAYS)
        ));

        Prize grandPrize = prizeRepository.save(new Prize(
                campaign.getId(), "限量頭獎", false, 10_000, 5, 5, 1));
        prizeRepository.save(new Prize(
                campaign.getId(), "銘謝惠顧", true, 0, null, null, 2));

        int threadCount = 50;
        List<User> users = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            users.add(userRepository.save(new User(
                    "oversell_user_" + i + "_" + UUID.randomUUID().toString().substring(0, 8),
                    "$2a$10$dummyhashfordbconstraintonly123456789012345678901234567",
                    UserRole.USER
            )));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threadCount);

        AtomicInteger physicalWins = new AtomicInteger();
        AtomicInteger fallbackWins = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (User user : users) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    DrawResponse response = drawCommandService.draw(
                            campaign.getId(),
                            user.getId(),
                            1,
                            "req-" + user.getId() + "-" + UUID.randomUUID(),
                            "127.0.0.1"
                    );
                    var item = response.results().get(0);
                    if (!item.consolation() && !item.fallbackOutOfStock()) {
                        physicalWins.incrementAndGet();
                    } else if (item.consolation() && item.fallbackOutOfStock()) {
                        fallbackWins.incrementAndGet();
                    }
                } catch (Throwable ex) {
                    unexpectedErrors.add(ex);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(physicalWins.get()).isEqualTo(5);
        assertThat(fallbackWins.get()).isEqualTo(45);

        // 直接驗證資料庫最終帳務一致性
        Prize refreshedPrize = prizeRepository.findById(grandPrize.getId()).orElseThrow();
        assertThat(refreshedPrize.getRemainingStock()).isZero();
        assertThat(drawRecordRepository.countByCampaignId(campaign.getId())).isEqualTo(50L);
        assertThat(drawRecordRepository.countByCampaignIdAndFallbackTrue(campaign.getId())).isEqualTo(45L);
    }

    @Test
    @DisplayName("單一用戶高併發防超抽測試：15 執行緒同時發起不同請求，最終最多僅允許抽中上限 3 次")
    void shouldPreventSingleUserOverdrawUnderConcurrency() throws Exception {
        Instant now = Instant.now();
        Campaign campaign = campaignRepository.save(new Campaign(
                "單用戶防超抽活動-" + UUID.randomUUID(),
                "每人最多抽 3 次",
                CampaignStatus.ACTIVE,
                3,
                1,
                now.minus(1, ChronoUnit.HOURS),
                now.plus(1, ChronoUnit.DAYS)
        ));
        prizeRepository.save(new Prize(campaign.getId(), "小獎", false, 5_000, 100, 100, 1));
        prizeRepository.save(new Prize(campaign.getId(), "銘謝惠顧", true, 5_000, null, null, 2));

        User user = userRepository.save(new User(
                "single_user_" + UUID.randomUUID().toString().substring(0, 8),
                "$2a$10$dummyhashfordbconstraintonly123456789012345678901234567",
                UserRole.USER
        ));

        int concurrentCalls = 15;
        ExecutorService pool = Executors.newFixedThreadPool(concurrentCalls);
        CountDownLatch ready = new CountDownLatch(concurrentCalls);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(concurrentCalls);

        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger expectedRejects = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < concurrentCalls; i++) {
            final String idemKey = "single-user-req-" + i + "-" + UUID.randomUUID();
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    drawCommandService.draw(campaign.getId(), user.getId(), 1, idemKey, "127.0.0.1");
                    successCount.incrementAndGet();
                } catch (LotteryException ex) {
                    if (ex.getErrorCode() == ErrorCode.USER_CONCURRENT_DRAW_LOCKED
                            || ex.getErrorCode() == ErrorCode.USER_DRAW_LIMIT_EXCEEDED) {
                        expectedRejects.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable ex) {
                    unexpectedErrors.add(ex);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(successCount.get()).isBetween(1, 3);
        assertThat(successCount.get() + expectedRejects.get()).isEqualTo(concurrentCalls);

        // 補抽剩餘次數至上限 3 次，再多抽第 4 次必須失敗
        while (successCount.get() < 3) {
            drawCommandService.draw(campaign.getId(), user.getId(), 1, "fill-" + UUID.randomUUID(), "127.0.0.1");
            successCount.incrementAndGet();
        }

        assertThatThrownBy(() -> drawCommandService.draw(
                campaign.getId(), user.getId(), 1, "over-limit-" + UUID.randomUUID(), "127.0.0.1"))
                .isInstanceOf(LotteryException.class)
                .extracting(ex -> ((LotteryException) ex).getErrorCode())
                .isEqualTo(ErrorCode.USER_DRAW_LIMIT_EXCEEDED);

        UserDrawQuota quota = quotaRepository.findByCampaignIdAndUserId(campaign.getId(), user.getId()).orElseThrow();
        assertThat(quota.getUsedCount()).isEqualTo(3);
        assertThat(drawRecordRepository.countByCampaignId(campaign.getId())).isEqualTo(3L);
    }

    @Test
    @DisplayName("冪等性防重複連點測試：相同 Idempotency-Key 並發與重送僅執行一次 3 連抽並回傳相同結果")
    void shouldGuaranteeIdempotencyUnderConcurrentRetries() throws Exception {
        Instant now = Instant.now();
        Campaign campaign = campaignRepository.save(new Campaign(
                "冪等連抽測試活動-" + UUID.randomUUID(),
                "驗證 Idempotency-Key",
                CampaignStatus.ACTIVE,
                5,
                3,
                now.minus(1, ChronoUnit.HOURS),
                now.plus(1, ChronoUnit.DAYS)
        ));
        prizeRepository.save(new Prize(campaign.getId(), "獎品A", false, 5_000, 100, 100, 1));
        prizeRepository.save(new Prize(campaign.getId(), "銘謝惠顧", true, 5_000, null, null, 2));

        User user = userRepository.save(new User(
                "idem_user_" + UUID.randomUUID().toString().substring(0, 8),
                "$2a$10$dummyhashfordbconstraintonly123456789012345678901234567",
                UserRole.USER
        ));

        String sharedIdempotencyKey = "idem-batch-" + UUID.randomUUID();
        int concurrentRetries = 10;
        ExecutorService pool = Executors.newFixedThreadPool(concurrentRetries);
        CountDownLatch ready = new CountDownLatch(concurrentRetries);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(concurrentRetries);

        List<DrawResponse> responses = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger conflictCount = new AtomicInteger();
        List<Throwable> unexpectedErrors = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < concurrentRetries; i++) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    DrawResponse res = drawCommandService.draw(
                            campaign.getId(), user.getId(), 3, sharedIdempotencyKey, "127.0.0.1");
                    responses.add(res);
                } catch (LotteryException ex) {
                    if (ex.getErrorCode() == ErrorCode.DUPLICATE_REQUEST_IN_PROGRESS) {
                        conflictCount.incrementAndGet();
                    } else {
                        unexpectedErrors.add(ex);
                    }
                } catch (Throwable ex) {
                    unexpectedErrors.add(ex);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();
        pool.shutdown();

        assertThat(unexpectedErrors).isEmpty();
        assertThat(responses).isNotEmpty();
        assertThat(responses.size() + conflictCount.get()).isEqualTo(concurrentRetries);

        // 並發結束後再以同一個 Idempotency-Key 重試，必須回傳完全一致的結果且不重扣次數
        DrawResponse replayed = drawCommandService.draw(
                campaign.getId(), user.getId(), 3, sharedIdempotencyKey, "127.0.0.1");
        DrawResponse first = responses.get(0);
        assertThat(replayed.requestId()).isEqualTo(sharedIdempotencyKey);
        assertThat(replayed.drawCount()).isEqualTo(3);
        assertThat(replayed.remainingUserDraws()).isEqualTo(2);
        assertThat(replayed.results()).isEqualTo(first.results());

        UserDrawQuota quota = quotaRepository.findByCampaignIdAndUserId(campaign.getId(), user.getId()).orElseThrow();
        assertThat(quota.getUsedCount()).isEqualTo(3);
        List<DrawRecord> records = drawRecordRepository
                .findByCampaignIdAndUserIdAndRequestIdOrderByDrawSeqAsc(campaign.getId(), user.getId(), sharedIdempotencyKey);
        assertThat(records).hasSize(3);
    }
}
