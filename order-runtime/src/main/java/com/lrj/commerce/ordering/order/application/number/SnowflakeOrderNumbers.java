package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.BusinessNumber;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 41 位逻辑毫秒、10 位节点号及 12 位序号，热路径在本机生成。 */
final class SnowflakeOrderNumbers {
    private static final int WORKER_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    static final int MAX_WORKER = (1 << WORKER_BITS) - 1;
    static final long EPOCH = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    private static final long TIME_LIMIT = 1L << 41;
    private static final int SEQUENCE_LIMIT = 1 << SEQUENCE_BITS;
    private static final long WINDOW_MILLIS = 1_000;
    private static final long PREFETCH_MILLIS = WINDOW_MILLIS / 2;
    private static final long MAX_LOGICAL_LEAD_MILLIS = 5_000;

    private final OrderNumberAllocation allocation;
    private final OrderNumberRefill refill;
    private final Duration wait;
    private final int worker;
    private final String namespace;
    private OrderNumberAllocation.Range window;
    private long lastMillis = -1;
    private int sequence;

    SnowflakeOrderNumbers(OrderNumberAllocation allocation, Executor executor, int worker, Duration wait) {
        this.allocation = allocation;
        this.refill = new OrderNumberRefill(executor);
        this.wait = wait;
        this.worker = worker;
        namespace = "snowflake-" + worker;
    }

    /** 回拨和序号耗尽时有限推进逻辑时钟，超过允许范围时暂停发号。 */
    String next(Instant createdAt) {
        return BusinessNumber.snowflakeOrder(createdAt, allocate(createdAt.toEpochMilli() - EPOCH));
    }

    private long allocate(long observed) {
        long latest = latestStart(observed);
        long deadline = System.nanoTime() + wait.toNanos();
        while (true) {
            CompletableFuture<OrderNumberAllocation.Range> pending;
            synchronized (this) {
                long millis = Math.max(observed, lastMillis);
                int ordinal = millis == lastMillis ? sequence + 1 : 0;
                if (ordinal == SEQUENCE_LIMIT) {
                    millis++;
                    ordinal = 0;
                }
                if (millis > latest) throw OrderNumberAllocation.unavailable();

                if (window == null || millis >= window.end()) {
                    var ready = refill.takeReady();
                    if (ready != null) window = ready;
                }
                if (window != null && millis < window.start()) {
                    millis = window.start();
                    ordinal = 0;
                }
                if (millis > latest) throw OrderNumberAllocation.unavailable();
                if (window != null && millis < window.end()) {
                    lastMillis = millis;
                    sequence = ordinal;
                    if (window.end() - millis <= PREFETCH_MILLIS && window.end() <= latest && refill.canRequest())
                        request(window.end(), latest);
                    return (millis << (WORKER_BITS + SEQUENCE_BITS)) | ((long) worker << SEQUENCE_BITS) | ordinal;
                }
                pending = request(millis, latest);
            }
            OrderNumberRefill.await(pending, deadline);
        }
    }

    /** 启动时同样从持久水位领取，避免重启或重复节点号复用旧窗口。 */
    synchronized CompletableFuture<OrderNumberAllocation.Range> prewarm(Instant instant) {
        long observed = instant.toEpochMilli() - EPOCH;
        return request(observed, latestStart(observed));
    }

    private long latestStart(long observed) {
        if (observed < 0 || observed >= TIME_LIMIT) throw OrderNumberAllocation.unavailable();
        return Math.min(observed + MAX_LOGICAL_LEAD_MILLIS, TIME_LIMIT - 1);
    }

    private CompletableFuture<OrderNumberAllocation.Range> request(long minimum, long latest) {
        return refill.request(() -> allocation.reserve(namespace, minimum, latest, TIME_LIMIT, WINDOW_MILLIS));
    }
}
