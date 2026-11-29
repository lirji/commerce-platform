package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.BusinessNumber;
import com.lrj.commerce.runtime.identity.BusinessNumberWriter;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** 旧模式可先部署读兼容代码，再单独启用新发号策略。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OrderNumberConfiguration.Settings.class)
class OrderNumberConfiguration {
    private static final int MAX_SEGMENT = 1_000_000;
    private static final long SAFETY_FACTOR = 2;
    private static final Duration STARTUP_WAIT = Duration.ofSeconds(5);
    private static final Duration PREWARM_INTERVAL = Duration.ofSeconds(10);

    enum Mode { RANDOM, SEGMENT, SNOWFLAKE }

    @ConfigurationProperties("commerce.order-number")
    record Settings(Mode mode, int workerId, int segmentSize, int segmentPeakPerSecond, Duration segmentRefillTail,
            Duration waitBudget) {
        Settings {
            if (segmentSize < 1 || segmentSize > MAX_SEGMENT)
                throw new IllegalArgumentException("订单号段长度需要在 1 到 1000000 之间");
            if (mode == Mode.SNOWFLAKE && (workerId < 0 || workerId > SnowflakeOrderNumbers.MAX_WORKER))
                throw new IllegalArgumentException("雪花发号需要显式设置 0 到 1023 的节点号");
            if (waitBudget.compareTo(Duration.ofMillis(1)) < 0 || waitBudget.compareTo(Duration.ofMillis(500)) > 0)
                throw new IllegalArgumentException("发号等待预算需要在 1 到 500 毫秒之间");
            if (segmentPeakPerSecond < 0 || segmentPeakPerSecond > MAX_SEGMENT
                    || segmentRefillTail.compareTo(Duration.ofMillis(1)) < 0
                    || segmentRefillTail.compareTo(STARTUP_WAIT) > 0)
                throw new IllegalArgumentException("号段峰值需要在 0 到 1000000 之间，补号尾延迟需要在 1 到 5000 毫秒之间");
        }

        /** 两段容量至少容下按峰值和补号分位数计算的安全余量。 */
        SegmentSizing segmentSizing() {
            if (segmentPeakPerSecond == 0) return new SegmentSizing(segmentSize, segmentSize / 2);
            long required = Math.ceilDiv(SAFETY_FACTOR * segmentPeakPerSecond * segmentRefillTail.toNanos(),
                    Duration.ofSeconds(1).toNanos());
            long size = Math.max(segmentSize, 2 * required);
            if (size > MAX_SEGMENT) throw new IllegalArgumentException("号段预取配置超过单段容量上限");
            return new SegmentSizing((int) size, (int) required);
        }
    }

    record SegmentSizing(int size, int prefetchRemaining) {}

    @Bean(defaultCandidate = false)
    ThreadPoolTaskExecutor orderNumberPrefetchExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("order-number-prefetch-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(2);
        return executor;
    }

    @Bean(defaultCandidate = false)
    @ConditionalOnProperty(name = "commerce.order-number.mode", havingValue = "segment")
    ThreadPoolTaskScheduler orderNumberWarmupScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("order-number-warmup-");
        return scheduler;
    }

    @Bean
    @DependsOnDatabaseInitialization
    OrderNumberGenerator orderNumberGenerator(Settings settings, OrderNumberAllocation allocation, Clock clock,
            @Qualifier("orderNumberPrefetchExecutor") ObjectProvider<ThreadPoolTaskExecutor> executor,
            @Qualifier("orderNumberWarmupScheduler") ObjectProvider<ThreadPoolTaskScheduler> scheduler) {
        return switch (settings.mode()) {
            case RANDOM -> new OrderNumberGenerator(true, time -> BusinessNumberWriter.next(BusinessNumber.Type.ORDER, time));
            case SEGMENT -> {
                var sizing = settings.segmentSizing();
                var generator = new SegmentOrderNumbers(allocation, executor.getObject(), sizing.size(),
                        sizing.prefetchRemaining(), settings.waitBudget());
                OrderNumberRefill.await(generator.prewarm(clock.instant()), System.nanoTime() + STARTUP_WAIT.toNanos());
                long offset = ThreadLocalRandom.current().nextLong(PREWARM_INTERVAL.toMillis());
                scheduler.getObject().scheduleWithFixedDelay(() -> generator.prewarm(clock.instant()),
                        clock.instant().plusMillis(offset), PREWARM_INTERVAL);
                yield new OrderNumberGenerator(false, generator::next);
            }
            case SNOWFLAKE -> {
                var generator = new SnowflakeOrderNumbers(allocation, executor.getObject(), settings.workerId(),
                        settings.waitBudget());
                OrderNumberRefill.await(generator.prewarm(clock.instant()), System.nanoTime() + STARTUP_WAIT.toNanos());
                yield new OrderNumberGenerator(false, generator::next);
            }
        };
    }
}
