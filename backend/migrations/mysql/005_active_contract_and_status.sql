-- Back up first. Check the SELECT result and resolve duplicate live contracts before running DDL.
SELECT TRIM(contract_no) AS contract_no, COUNT(*) AS duplicate_count FROM insurance_order
 WHERE contract_no IS NOT NULL AND TRIM(contract_no) <> '' AND status NOT IN ('CANCELLED','FAILED')
 GROUP BY TRIM(contract_no) HAVING COUNT(*) > 1;
ALTER TABLE insurance_order ADD COLUMN active_contract VARCHAR(255) NULL;
UPDATE insurance_order SET active_contract=TRIM(contract_no) WHERE contract_no IS NOT NULL AND TRIM(contract_no) <> '' AND status NOT IN ('CANCELLED','FAILED');
CREATE UNIQUE INDEX uq_order_active_contract ON insurance_order(active_contract);
ALTER TABLE product MODIFY status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用';
ALTER TABLE product_type MODIFY status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用';
ALTER TABLE plan MODIFY status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用';
ALTER TABLE coverage MODIFY status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用';
ALTER TABLE insurance_order MODIFY status VARCHAR(32) NOT NULL COMMENT 'DRAFT=草稿；SUBMITTING=核保提交中；WAITING_PAYMENT=待支付；COMPLETED=已完成；SUBMIT_UNKNOWN=结果待确认；CANCELLED=取消作废；FAILED=历史失败作废';
ALTER TABLE insurance_order MODIFY entry_mode VARCHAR(20) NOT NULL DEFAULT 'manual' COMMENT 'manual=自行填写；authorized=授权查询';
ALTER TABLE order_customer MODIFY customer_type VARCHAR(20) NULL COMMENT 'PERSON=个人；COMPANY=企业';
ALTER TABLE policy MODIFY status VARCHAR(32) NOT NULL COMMENT 'ISSUED=已出单';
CREATE TRIGGER audit_insurance_order_insert BEFORE INSERT ON insurance_order FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.active_contract=IF(NEW.status IN ('CANCELLED','FAILED') OR NEW.contract_no IS NULL OR TRIM(NEW.contract_no)='',NULL,TRIM(NEW.contract_no));
CREATE TRIGGER audit_insurance_order_update BEFORE UPDATE ON insurance_order FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.active_contract=IF(NEW.status IN ('CANCELLED','FAILED') OR NEW.contract_no IS NULL OR TRIM(NEW.contract_no)='',NULL,TRIM(NEW.contract_no));
