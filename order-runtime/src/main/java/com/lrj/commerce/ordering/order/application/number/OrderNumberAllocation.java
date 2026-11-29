package com.lrj.commerce.ordering.order.application.number;

import com.lrj.commerce.kernel.DomainException;
import com.lrj.commerce.ordering.order.infrastructure.persistence.OrderNumberMapper;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/** 在短事务内分配区间，事务返回后调用方才能使用该区间。 */
@Component
public class OrderNumberAllocation {
    private final OrderNumberMapper mapper;
    private final TransactionTemplate transaction;

    /** 独立事务提交水位，使订单回滚和进程重启都不能回收已分配的区间。 */
    public OrderNumberAllocation(OrderNumberMapper mapper, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setTimeout(2);
    }

    record Range(long start, long end) {}

    /** 上限耗尽或水位领先过多时拒绝分配，不覆盖原水位。 */
    Range reserve(String namespace, long minimum, long latestStart, long maximumEnd, long size) {
        try {
            return transaction.execute(status -> {
                mapper.initialize(namespace);
                long start = Math.max(minimum, mapper.lockNextValue(namespace));
                if (start > latestStart || start >= maximumEnd) throw unavailable();
                long end = start + Math.min(size, maximumEnd - start);
                if (mapper.advance(namespace, end) != 1) throw unavailable();
                return new Range(start, end);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw unavailable();
        }
    }

    static DomainException unavailable() {
        return new DomainException(DomainException.Code.UNAVAILABLE, "订单号暂时无法分配，请稍后重试");
    }
}
