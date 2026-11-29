package com.lrj.commerce.ordering.order.application.number;

import java.time.Instant;

import com.lrj.commerce.kernel.BusinessNumber;

/** 41 位逻辑毫秒、10 位节点号及 12 位序号，热路径在本机生成。 */
final class SnowflakeOrderNumbers {
    private static final int WORKER_BITS = 10;
    private static final int SEQUENCE_BITS = 12;
    static final int MAX_WORKER = (1 << WORKER_BITS) - 1;
    static final long EPOCH = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();
    private static final long TIME_LIMIT = 1L << 41;
    private static final int SEQUENCE_LIMIT = 1 << SEQUENCE_BITS;
    private static final long WINDOW_MILLIS = 1_000;
    private static final long MAX_LOGICAL_LEAD_MILLIS = 5_000;

    private final OrderNumberAllocation allocation;
    private final int worker;
    private final String namespace;
    private long windowEnd;
    private long lastMillis = -1;
    private int sequence;

    SnowflakeOrderNumbers(OrderNumberAllocation allocation, int worker) {
        this.allocation = allocation;
        this.worker = worker;
        namespace = "snowflake-" + worker;
    }

    /** 回拨和序号耗尽时有限推进逻辑时钟，超过允许范围时暂停发号。 */
    String next(Instant createdAt) {
        return BusinessNumber.snowflakeOrder(createdAt, allocate(createdAt.toEpochMilli() - EPOCH));
    }

    private synchronized long allocate(long observed) {
        if (observed < 0 || observed >= TIME_LIMIT) throw OrderNumberAllocation.unavailable();
        long millis = Math.max(observed, lastMillis);
        int ordinal = millis == lastMillis ? sequence + 1 : 0;
        if (ordinal == SEQUENCE_LIMIT) {
            millis++;
            ordinal = 0;
        }
        long latest = Math.min(observed + MAX_LOGICAL_LEAD_MILLIS, TIME_LIMIT - 1);
        if (millis > latest) throw OrderNumberAllocation.unavailable();

        if (millis >= windowEnd) {
            // 即使节点号重复配置或上个进程来不及落盘，旧窗口也不会重新领取。
            var window = allocation.reserve(namespace, millis, latest, TIME_LIMIT, WINDOW_MILLIS);
            millis = window.start();
            windowEnd = window.end();
            ordinal = 0;
        }
        lastMillis = millis;
        sequence = ordinal;
        return (millis << (WORKER_BITS + SEQUENCE_BITS)) | ((long) worker << SEQUENCE_BITS) | ordinal;
    }
}
