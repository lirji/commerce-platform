ALTER TABLE order_record
  MODIFY COLUMN business_no VARCHAR(35) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '商城展示订单号，兼容随机号、号段号和雪花号';

CREATE TABLE order_number_allocation (
  namespace VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '分配空间，号段按北京时间业务日划分，雪花按节点号划分',
  next_value BIGINT NOT NULL COMMENT '尚未分配的最小值，号段记录序号，雪花记录相对纪元的毫秒数',
  PRIMARY KEY (namespace),
  CHECK (next_value >= 0)
) COMMENT='商城订单号持久分配水位，提交后已领取的区间永不回收';
