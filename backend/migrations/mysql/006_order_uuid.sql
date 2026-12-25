-- 对已有订单补全随机外部标识；关联表继续使用 insurance_order.id。
ALTER TABLE insurance_order ADD COLUMN order_uuid CHAR(36) NULL;
UPDATE insurance_order SET order_uuid=LOWER(CONCAT(
  HEX(RANDOM_BYTES(4)), '-', HEX(RANDOM_BYTES(2)), '-4', SUBSTRING(HEX(RANDOM_BYTES(2)), 2, 3), '-',
  ELT(1 + (CONV(HEX(RANDOM_BYTES(1)), 16, 10) MOD 4), '8', '9', 'a', 'b'),
  SUBSTRING(HEX(RANDOM_BYTES(2)), 2, 3), '-', HEX(RANDOM_BYTES(6)))) WHERE order_uuid IS NULL;
ALTER TABLE insurance_order MODIFY COLUMN order_uuid CHAR(36) NOT NULL;
CREATE UNIQUE INDEX uq_insurance_order_uuid ON insurance_order(order_uuid);
