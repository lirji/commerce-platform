package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.BusinessNumber;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 一天一套缓存，当前、次日和少量跨午夜在途请求可同时取用各自的区间。 */
final class SegmentOrderNumbers {
    private static final long EXCLUSIVE_LIMIT = 10_000_000_000L;
    private static final int RETAINED_DAYS = 3;
    private static final Duration MIDNIGHT_PREWARM = Duration.ofMinutes(1);
    private final OrderNumberAllocation allocation;
    private final Executor executor;
    private final int size;
    private final int prefetchRemaining;
    private final Duration wait;
    private final LinkedHashMap<LocalDate, Day> days = new LinkedHashMap<>(RETAINED_DAYS + 1, 0.75f, true);

    /** 缓存状态由生成器的实例锁保护，后台线程只提交区间。 */
    private static final class Day {
        private final OrderNumberRefill refill;
        private long cursor;
        private long end;

        private Day(Executor executor) {
            this.refill = new OrderNumberRefill(executor);
        }
    }

    SegmentOrderNumbers(OrderNumberAllocation allocation, Executor executor, int size, int prefetchRemaining,
            Duration wait) {
        this.allocation = allocation;
        this.executor = executor;
        this.size = size;
        this.prefetchRemaining = prefetchRemaining;
        this.wait = wait;
    }

    /** 当天无可用号段时合并补号，所有调用在实例锁外独立计时。 */
    String next(Instant createdAt) {
        var date = LocalDate.ofInstant(createdAt, BusinessNumber.BUSINESS_ZONE);
        return BusinessNumber.segmentOrder(createdAt, allocate(date));
    }

    private long allocate(LocalDate date) {
        long deadline = System.nanoTime() + wait.toNanos();
        while (true) {
            CompletableFuture<OrderNumberAllocation.Range> pending;
            synchronized (this) {
                Day day = day(date);
                if (day.cursor == day.end) {
                    var ready = day.refill.takeReady();
                    if (ready != null) {
                        day.cursor = ready.start();
                        day.end = ready.end();
                    }
                }

                if (day.cursor < day.end) {
                    long sequence = day.cursor++;
                    if (day.end < EXCLUSIVE_LIMIT && day.end - day.cursor <= prefetchRemaining && day.refill.canRequest())
                        request(date, day);
                    return sequence;
                }
                if (day.end == EXCLUSIVE_LIMIT) throw OrderNumberAllocation.unavailable();
                pending = request(date, day);
            }
            OrderNumberRefill.await(pending, deadline);
        }
    }

    /** 启动时准备首段，午夜前准备次日首段。预领的号码只在对应日期下单时使用。 */
    synchronized CompletableFuture<OrderNumberAllocation.Range> prewarm(Instant instant) {
        var date = LocalDate.ofInstant(instant, BusinessNumber.BUSINESS_ZONE);
        var today = warmDay(date);
        var tomorrow = date.plusDays(1);
        var midnight = tomorrow.atStartOfDay(BusinessNumber.BUSINESS_ZONE).toInstant();
        if (!instant.isBefore(midnight.minus(MIDNIGHT_PREWARM))) warmDay(tomorrow);
        return today;
    }

    private CompletableFuture<OrderNumberAllocation.Range> warmDay(LocalDate date) {
        Day day = day(date);
        return day.cursor == day.end && day.end < EXCLUSIVE_LIMIT ? request(date, day) : null;
    }

    private Day day(LocalDate date) {
        Day cached = days.computeIfAbsent(date, ignored -> new Day(executor));
        if (days.size() > RETAINED_DAYS) days.pollFirstEntry();
        return cached;
    }

    private CompletableFuture<OrderNumberAllocation.Range> request(LocalDate date, Day day) {
        return day.refill.request(() -> allocation.reserve("segment-" + date, 1, EXCLUSIVE_LIMIT - 1,
                EXCLUSIVE_LIMIT, size));
    }
}
