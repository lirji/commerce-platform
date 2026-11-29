package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.app.CommerceApplication;
import com.lrj.commerce.kernel.BusinessNumber;
import com.lrj.commerce.kernel.DomainException;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** 锁竞争、续领与高水位检查使用真实 MySQL。 */
@SpringBootTest(classes = CommerceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderNumberAllocationMySqlTest {
    private static final Logger LOG = LoggerFactory.getLogger(OrderNumberAllocationMySqlTest.class);
    private static final Duration TEST_WAIT = Duration.ofMillis(500);
    private static final Duration SHORT_WAIT = Duration.ofMillis(50);
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("COMMERCE_TEST_DB_URL");
        if (url == null || !url.contains("/commerce_test_20260923?"))
            throw new IllegalStateException("必须显式指定本项目隔离测试库");
        registry.add("spring.datasource.url", () -> url);
        registry.add("commerce.workers-enabled", () -> false);
    }

    @Autowired OrderNumberAllocation allocation;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void segmentAndSnowflakeEachIssueTwentyThousandUniqueNumbers() throws Exception {
        var instant = Instant.now();
        try (var prefetch = Executors.newFixedThreadPool(2)) {
            var segmentA = segment(prefetch, 500, TEST_WAIT);
            var segmentB = segment(prefetch, 500, TEST_WAIT);
            var snowflakeA = new SnowflakeOrderNumbers(allocation, prefetch, 1018, TEST_WAIT);
            var snowflakeB = new SnowflakeOrderNumbers(allocation, prefetch, 1018, TEST_WAIT);

            // 两个产生器各有独立内存，号段和同节点号雪花均通过数据库协调。
            verifyConcurrent(index -> (index % 2 == 0 ? segmentA : segmentB).next(instant), 'G', "frequent-refill");
            verifyConcurrent(index -> (index % 2 == 0 ? snowflakeA : snowflakeB).next(instant), 'S', "shared-worker");

            String restarted = new SnowflakeOrderNumbers(allocation, prefetch, 1018, TEST_WAIT).next(instant);
            assertTrue(suffix(restarted) > suffix(snowflakeB.next(instant)));
        }
    }

    private void verifyConcurrent(IntFunction<String> generate, char strategy, String scenario) throws Exception {
        var numbers = ConcurrentHashMap.<String>newKeySet();
        var start = new CountDownLatch(1);
        var timings = new long[20_000];
        try (var workers = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<Future<Void>>();
            for (int i = 0; i < 8; i++) {
                int index = i;
                futures.add(workers.submit(() -> {
                    start.await();
                    for (int request = 0; request < 2500; request++) {
                        long begin = System.nanoTime();
                        String number = generate.apply(index);
                        timings[index * 2500 + request] = System.nanoTime() - begin;
                        assertTrue(numbers.add(number), () -> "重复发号 " + number);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) future.get(35, TimeUnit.SECONDS);
        }
        assertEquals(20_000, numbers.size());
        assertTrue(numbers.stream().allMatch(number -> BusinessNumber.matches(BusinessNumber.Type.ORDER, number)
                && number.charAt(15) == strategy));
        Arrays.sort(timings);
        LOG.info("order-number strategy={} scenario={} samples={} p999Micros={}", strategy, scenario, timings.length,
                TimeUnit.NANOSECONDS.toMicros(timings[19_979]));
    }

    @Test
    void segmentPrefetchAndBeijingDateRolloverUseCommittedRanges() throws Exception {
        // 用独立日期验证边界，避免触及当前订单使用的号段。
        var date = LocalDate.of(2080, 1, 1).plusDays(Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 3000));
        var midnight = date.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        try (var prefetch = Executors.newSingleThreadExecutor()) {
            var generator = segment(prefetch, 4, TEST_WAIT);
            generator.prewarm(midnight.minusSeconds(1)).get(3, TimeUnit.SECONDS);
            prefetch.submit(() -> {}).get(3, TimeUnit.SECONDS);
            long nextDayWatermark = watermark("segment-" + date);

            String first = generator.next(midnight.minusMillis(1));
            generator.next(midnight.minusMillis(1));
            prefetch.submit(() -> {}).get(3, TimeUnit.SECONDS);
            generator.next(midnight.minusMillis(1));
            generator.next(midnight.minusMillis(1));
            assertEquals(suffix(first) + 4, suffix(generator.next(midnight.minusMillis(1))));

            var nextDay = generator.next(midnight);
            assertNotEquals(first.substring(8, 14), nextDay.substring(8, 14));
            assertEquals(nextDayWatermark - 4, suffix(nextDay));
            assertEquals(suffix(first) + 5, suffix(generator.next(midnight.minusMillis(1))));
            assertEquals(suffix(nextDay) + 4, suffix(segment(prefetch, 4, TEST_WAIT).next(midnight)));
        }
    }

    @Test
    void segmentExhaustionBoundsConcurrentWaitAndReusesOneRefill() throws Exception {
        var date = LocalDate.of(2070, 1, 1).plusDays(Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 3000));
        var instant = date.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var generator = segment(worker, 4, SHORT_WAIT);
            generator.prewarm(instant).get(3, TimeUnit.SECONDS);
            long first = suffix(generator.next(instant));
            withWatermarkLocked("segment-" + date, () -> {
                for (int i = 1; i < 4; i++) assertEquals(first + i, suffix(generator.next(instant)));
                expectConcurrentUnavailable(() -> generator.next(instant));
            });
            worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
            assertEquals(first + 4, suffix(generator.next(instant)));
            assertEquals(first + 8, watermark("segment-" + date));
        }
    }

    @Test
    void snowflakeHandlesSequenceExhaustionAndRefusesLargeClockRollback() {
        var time = Instant.now();
        try (var prefetch = Executors.newSingleThreadExecutor()) {
            var generator = new SnowflakeOrderNumbers(allocation, prefetch, 1019, TEST_WAIT);
            var first = suffix(generator.next(time));
            long last = first;
            for (int i = 0; i < 4096; i++) last = suffix(generator.next(time));
            assertEquals((first >>> 22) + 1, last >>> 22);
            assertEquals(1019, (last >>> 12) & 1023);
            assertEquals(0, last & 4095);
            assertEquals(last + 1, suffix(generator.next(time.minusMillis(20))));
            assertEquals(DomainException.Code.UNAVAILABLE,
                    assertThrows(DomainException.class, () -> generator.next(time.minusSeconds(10))).code());
            assertTrue(suffix(generator.next(time.plusSeconds(2))) > last);
        }
    }

    @Test
    void snowflakeRefillWaitLeavesCurrentWindowAvailableAndRecovers() throws Exception {
        int workerId = 1017;
        var time = Instant.now();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var generator = new SnowflakeOrderNumbers(allocation, worker, workerId, SHORT_WAIT);
            var initial = generator.prewarm(time).get(3, TimeUnit.SECONDS);
            generator.next(time);
            var boundary = Instant.ofEpochMilli(SnowflakeOrderNumbers.EPOCH + initial.end());
            withWatermarkLocked("snowflake-" + workerId, () -> {
                generator.next(boundary.minusMillis(499));
                try (var callers = Executors.newSingleThreadExecutor()) {
                    var waiters = callers.submit(() -> expectConcurrentUnavailable(() -> generator.next(boundary)));
                    assertTimeout(Duration.ofMillis(400), () -> generator.next(boundary.minusMillis(1)));
                    waiters.get(1, TimeUnit.SECONDS);
                }
            });
            worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
            assertEquals(initial.end(), suffix(generator.next(boundary)) >>> 22);
            assertEquals(initial.end() + 1_000, watermark("snowflake-" + workerId));
        }
    }

    @Test
    void segmentSizingUsesPerInstancePeakAndRefillTail() throws Exception {
        var plan = new OrderNumberConfiguration.Settings(OrderNumberConfiguration.Mode.SEGMENT, -1, 10_000,
                50_000, Duration.ofMillis(200), SHORT_WAIT).segmentSizing();
        assertEquals(new OrderNumberConfiguration.SegmentSizing(40_000, 20_000), plan);
        var date = LocalDate.of(2060, 1, 1).plusDays(Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 3000));
        var time = date.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var generator = new SegmentOrderNumbers(allocation, worker, plan.size(), plan.prefetchRemaining(), SHORT_WAIT);
            var initial = generator.prewarm(time).get(3, TimeUnit.SECONDS);
            verifyConcurrent(index -> generator.next(time), 'G', "prewarmed-40000");
            worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
            assertEquals(initial.end() + plan.size(), watermark("segment-" + date));
        }
    }

    @Test
    void rangeLimitDoesNotWrapOrAdvanceExhaustedWatermark() {
        String namespace = "test-" + UUID.randomUUID().toString().substring(0, 20);
        assertEquals(new OrderNumberAllocation.Range(98, 100), allocation.reserve(namespace, 98, 99, 100, 10));
        assertEquals(DomainException.Code.UNAVAILABLE,
                assertThrows(DomainException.class, () -> allocation.reserve(namespace, 0, 99, 100, 10)).code());
        assertEquals(100L, jdbc.queryForObject("SELECT next_value FROM order_number_allocation WHERE namespace=?",
                Long.class, namespace));
    }

    private long suffix(String number) {
        return Long.parseLong(number.substring(16));
    }

    private SegmentOrderNumbers segment(Executor executor, int size, Duration wait) {
        return new SegmentOrderNumbers(allocation, executor, size, size / 2, wait);
    }

    private long watermark(String namespace) {
        return jdbc.queryForObject("SELECT next_value FROM order_number_allocation WHERE namespace=?", Long.class,
                namespace);
    }

    private void withWatermarkLocked(String namespace, org.junit.jupiter.api.function.Executable verify) throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactions);
        transaction.setTimeout(10);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var holder = pool.submit(() -> transaction.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT next_value FROM order_number_allocation WHERE namespace=? FOR UPDATE",
                        Long.class, namespace);
                locked.countDown();
                try {
                    assertTrue(release.await(8, TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(interrupted);
                }
            }));
            try {
                assertTrue(locked.await(3, TimeUnit.SECONDS));
                assertDoesNotThrow(verify);
            } finally {
                release.countDown();
            }
            holder.get(3, TimeUnit.SECONDS);
        }
    }

    private void expectConcurrentUnavailable(Runnable take) {
        try (var callers = Executors.newFixedThreadPool(12)) {
            var start = new CountDownLatch(1);
            var attempts = new ArrayList<Future<DomainException.Code>>();
            for (int index = 0; index < 12; index++) {
                attempts.add(callers.submit(() -> {
                    start.await();
                    return assertThrows(DomainException.class, take::run).code();
                }));
            }
            assertTimeoutPreemptively(Duration.ofMillis(500), () -> {
                long begin = System.nanoTime();
                start.countDown();
                for (var attempt : attempts) assertEquals(DomainException.Code.UNAVAILABLE, attempt.get());
                LOG.info("order-number blockedRefill concurrent={} allReturnedMillis={}", attempts.size(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin));
            });
        }
    }
}
