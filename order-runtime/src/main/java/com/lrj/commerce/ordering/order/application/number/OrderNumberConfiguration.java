package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.BusinessNumber;
import com.lrj.commerce.runtime.identity.BusinessNumberWriter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 旧模式可先部署读兼容代码，再单独启用新发号策略。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OrderNumberConfiguration.Settings.class)
class OrderNumberConfiguration {
    enum Mode { RANDOM, SEGMENT, SNOWFLAKE }

    @ConfigurationProperties("commerce.order-number")
    record Settings(Mode mode, int workerId, int segmentSize) {
        Settings {
            if (segmentSize < 1 || segmentSize > 1_000_000)
                throw new IllegalArgumentException("订单号段长度需要在 1 到 1000000 之间");
            if (mode == Mode.SNOWFLAKE && (workerId < 0 || workerId > SnowflakeOrderNumbers.MAX_WORKER))
                throw new IllegalArgumentException("雪花发号需要显式设置 0 到 1023 的节点号");
        }
    }

    @Bean(defaultCandidate = false)
    @ConditionalOnProperty(name = "commerce.order-number.mode", havingValue = "segment")
    ThreadPoolTaskExecutor orderNumberPrefetchExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("order-number-prefetch-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        return executor;
    }

    @Bean
    OrderNumberGenerator orderNumberGenerator(Settings settings, OrderNumberAllocation allocation,
            @Qualifier("orderNumberPrefetchExecutor") ObjectProvider<ThreadPoolTaskExecutor> executor) {
        return switch (settings.mode()) {
            case RANDOM -> new OrderNumberGenerator(true, time -> BusinessNumberWriter.next(BusinessNumber.Type.ORDER, time));
            case SEGMENT -> new OrderNumberGenerator(false,
                    new SegmentOrderNumbers(allocation, executor.getObject(), settings.segmentSize())::next);
            case SNOWFLAKE -> new OrderNumberGenerator(false,
                    new SnowflakeOrderNumbers(allocation, settings.workerId())::next);
        };
    }
}
