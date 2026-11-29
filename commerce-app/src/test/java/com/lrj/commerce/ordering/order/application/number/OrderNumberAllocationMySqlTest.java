package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.app.CommerceApplication;
import com.lrj.commerce.kernel.BusinessNumber;
import com.lrj.commerce.kernel.DomainException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

/** 锁竞争、续领与高水位检查使用真实 MySQL。 */
@SpringBootTest(classes = CommerceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderNumberAllocationMySqlTest {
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
            var segmentA = new SegmentOrderNumbers(allocation, prefetch, 500);
            var segmentB = new SegmentOrderNumbers(allocation, prefetch, 500);
            var snowflakeA = new SnowflakeOrderNumbers(allocation, 1018);
            var snowflakeB = new SnowflakeOrderNumbers(allocation, 1018);

            // 两个产生器各有独立内存，号段和同节点号雪花均通过数据库协调。
            verifyConcurrent(index -> (index % 2 == 0 ? segmentA : segmentB).next(instant), 'G');
            verifyConcurrent(index -> (index % 2 == 0 ? snowflakeA : snowflakeB).next(instant), 'S');

            String restarted = new SnowflakeOrderNumbers(allocation, 1018).next(instant);
            assertTrue(suffix(restarted) > suffix(snowflakeB.next(instant)));
        }
    }

    private void verifyConcurrent(IntFunction<String> generate, char strategy) throws Exception {
        var numbers = ConcurrentHashMap.<String>newKeySet();
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<Future<Void>>();
            for (int i = 0; i < 8; i++) {
                int index = i;
                futures.add(workers.submit(() -> {
                    start.await();
                    for (int request = 0; request < 2500; request++) {
                        String number = generate.apply(index);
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
    }

    @Test
    void segmentPrefetchAndBeijingDateRolloverUseCommittedRanges() {
        // 用独立日期验证边界，避免触及当前订单使用的号段。
        var date = LocalDate.of(2080, 1, 1).plusDays(Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 3000));
        var midnight = date.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        var tasks = new ArrayBlockingQueue<Runnable>(2);
        var generator = new SegmentOrderNumbers(allocation, tasks::add, 4);
        String first = generator.next(midnight.minusMillis(1));
        assertTrue(tasks.isEmpty());
        generator.next(midnight.minusMillis(1));
        var prefetch = tasks.poll();
        assertNotNull(prefetch);
        prefetch.run();
        generator.next(midnight.minusMillis(1));
        generator.next(midnight.minusMillis(1));
        assertEquals(suffix(first) + 4, suffix(generator.next(midnight.minusMillis(1))));

        var nextDay = generator.next(midnight);
        assertNotEquals(first.substring(8, 14), nextDay.substring(8, 14));
        var restarted = new SegmentOrderNumbers(allocation, tasks::add, 4).next(midnight);
        assertEquals(suffix(nextDay) + 4, suffix(restarted));
    }

    @Test
    void segmentServesCachedNumbersWhileRefillFailsThenResumes() throws Exception {
        var date = LocalDate.of(2070, 1, 1).plusDays(Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 3000));
        var instant = date.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactions);
        transaction.setTimeout(10);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var generator = new SegmentOrderNumbers(allocation, pool, 4);
            long first = suffix(generator.next(instant));
            var blocking = pool.submit(() -> transaction.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT next_value FROM order_number_allocation WHERE namespace=? FOR UPDATE",
                        Long.class, "segment-" + date);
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
                for (int i = 1; i < 4; i++) assertEquals(first + i, suffix(generator.next(instant)));
                assertEquals(DomainException.Code.UNAVAILABLE,
                        assertThrows(DomainException.class, () -> generator.next(instant)).code());
            } finally {
                release.countDown();
            }
            blocking.get(4, TimeUnit.SECONDS);
            assertEquals(first + 4, suffix(generator.next(instant)));
        }
    }

    @Test
    void snowflakeHandlesSequenceExhaustionAndRefusesLargeClockRollback() {
        var time = Instant.now();
        var generator = new SnowflakeOrderNumbers(allocation, 1019);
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
}
