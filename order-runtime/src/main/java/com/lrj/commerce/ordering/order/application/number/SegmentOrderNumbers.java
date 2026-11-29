package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.BusinessNumber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 业务日独占号段在本机递增，第二个缓冲区负责吸收数据库领取延迟。 */
final class SegmentOrderNumbers {
    private static final Logger LOG = LoggerFactory.getLogger(SegmentOrderNumbers.class);
    private static final long EXCLUSIVE_LIMIT = 10_000_000_000L;
    private final OrderNumberAllocation allocation;
    private final Executor executor;
    private final int size;
    private LocalDate businessDate;
    private long cursor;
    private long end;
    private CompletableFuture<OrderNumberAllocation.Range> nextRange;

    SegmentOrderNumbers(OrderNumberAllocation allocation, Executor executor, int size) {
        this.allocation = allocation;
        this.executor = executor;
        this.size = size;
    }

    /** 只使用已提交的号段，跨业务日舍弃旧缓存；后台任务不修改当前缓存。 */
    String next(Instant createdAt) {
        var date = LocalDate.ofInstant(createdAt, BusinessNumber.BUSINESS_ZONE);
        return BusinessNumber.segmentOrder(createdAt, allocate(date));
    }

    private synchronized long allocate(LocalDate date) {
        if (!date.equals(businessDate)) {
            businessDate = date;
            cursor = end = 0;
            nextRange = null;
        }
        if (cursor == end) {
            var range = activate(date);
            cursor = range.start();
            end = range.end();
        }

        long sequence = cursor++;
        if (end < EXCLUSIVE_LIMIT && end - cursor <= size / 2 && nextRange == null) {
            try {
                nextRange = CompletableFuture.supplyAsync(() -> reserve(date), executor);
            } catch (RejectedExecutionException saturated) {
                // 当前号段照常使用，剩余号码用完时走有界的同步领取。
                LOG.debug("Order number prefetch executor is busy");
            }
        }
        return sequence;
    }

    private OrderNumberAllocation.Range activate(LocalDate date) {
        if (nextRange == null) return reserve(date);
        try {
            var range = nextRange.get(4, TimeUnit.SECONDS);
            nextRange = null;
            return range;
        } catch (ExecutionException failed) {
            nextRange = null;
            throw OrderNumberAllocation.unavailable();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw OrderNumberAllocation.unavailable();
        } catch (TimeoutException pending) {
            throw OrderNumberAllocation.unavailable();
        }
    }

    private OrderNumberAllocation.Range reserve(LocalDate date) {
        return allocation.reserve("segment-" + date, 1, EXCLUSIVE_LIMIT - 1, EXCLUSIVE_LIMIT, size);
    }
}
