package com.lrj.commerce.ordering.order.application.number;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 同一缓存槽共用一笔补号，调用方只在状态锁外等待。 */
final class OrderNumberRefill {
    private static final Logger LOG = LoggerFactory.getLogger(OrderNumberRefill.class);
    private static final long FAILURE_RETRY_NANOS = TimeUnit.MILLISECONDS.toNanos(100);

    private final Executor executor;
    private CompletableFuture<OrderNumberAllocation.Range> pending;
    private long retryNotBefore;

    OrderNumberRefill(Executor executor) {
        this.executor = executor;
    }

    /** 调用方持有状态锁，只有完成的已提交区间才允许切换。 */
    OrderNumberAllocation.Range takeReady() {
        if (pending == null || !pending.isDone() || pending.isCompletedExceptionally()) return null;
        var range = pending.getNow(null);
        pending = null;
        return range;
    }

    /** 调用方持有状态锁，专用线程池只负责提交数据库事务。 */
    CompletableFuture<OrderNumberAllocation.Range> request(Supplier<OrderNumberAllocation.Range> load) {
        if (!canRequest()) return pending;
        retryNotBefore = System.nanoTime() + FAILURE_RETRY_NANOS;
        try {
            pending = CompletableFuture.supplyAsync(load, executor);
        } catch (RejectedExecutionException saturated) {
            LOG.debug("Order number refill executor is busy");
            pending = CompletableFuture.failedFuture(saturated);
        }
        return pending;
    }

    /** 已有下一段时跳过调度，快速失败时限制回源频率。 */
    boolean canRequest() {
        return pending == null || pending.isCompletedExceptionally() && System.nanoTime() - retryNotBefore >= 0;
    }

    /** 请求在同一个截止时刻前等待，共用任务可在单个请求退出后继续提交。 */
    static void await(CompletableFuture<OrderNumberAllocation.Range> pending, long deadline) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw OrderNumberAllocation.unavailable();
        try {
            pending.get(remaining, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw OrderNumberAllocation.unavailable();
        } catch (ExecutionException | TimeoutException unavailable) {
            throw OrderNumberAllocation.unavailable();
        }
    }
}
