package com.lrj.commerce.ordering.order.infrastructure.persistence;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 串行化同一发号空间的申请，不锁定订单或库存。 */
@Mapper
public interface OrderNumberMapper {
    /** 初始化水位行，重复申请保留既有水位。 */
    void initialize(@Param("namespace") String namespace);

    /** 读取并锁定当前分配水位。 */
    long lockNextValue(@Param("namespace") String namespace);

    /** 持久推进水位，已领取区间不再分配。 */
    int advance(@Param("namespace") String namespace, @Param("nextValue") long nextValue);
}
