package com.lrj.commerce.ordering.order.application.number;

import java.time.Instant;
import java.util.function.Function;

/** 下单用例使用的发号策略，绑定部署时配置的一个来源。 */
public record OrderNumberGenerator(boolean legacy, Function<Instant, String> generate) {
    /** 生成该业务时刻对应的完整订单号。 */
    public String next(Instant createdAt) {
        return generate.apply(createdAt);
    }
}
