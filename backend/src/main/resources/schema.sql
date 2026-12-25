CREATE TABLE IF NOT EXISTS product (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255) NOT NULL, description TEXT, detail TEXT, status VARCHAR(20) NOT NULL);
CREATE TABLE IF NOT EXISTS product_type (id BIGINT AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, product_id BIGINT NOT NULL, name VARCHAR(255) NOT NULL, detail TEXT NULL, status VARCHAR(20) NOT NULL, FOREIGN KEY(product_id) REFERENCES product(id));
ALTER TABLE product_type ADD COLUMN IF NOT EXISTS detail TEXT NULL;
CREATE TABLE IF NOT EXISTS plan (id BIGINT AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, product_type_id BIGINT NOT NULL, name VARCHAR(255) NOT NULL, description TEXT, status VARCHAR(20) NOT NULL, FOREIGN KEY(product_type_id) REFERENCES product_type(id));
CREATE TABLE IF NOT EXISTS coverage (id BIGINT AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, name VARCHAR(255) NOT NULL, description TEXT, limit_amount VARCHAR(255) NULL, deductible VARCHAR(255) NULL, status VARCHAR(20) NOT NULL);
ALTER TABLE coverage ADD COLUMN IF NOT EXISTS limit_amount VARCHAR(255) NULL;
ALTER TABLE coverage ADD COLUMN IF NOT EXISTS deductible VARCHAR(255) NULL;
ALTER TABLE coverage ADD COLUMN IF NOT EXISTS detail TEXT NULL;
CREATE TABLE IF NOT EXISTS plan_coverage (plan_id BIGINT NOT NULL, coverage_id BIGINT NOT NULL, sort_order INT NOT NULL, PRIMARY KEY(plan_id, coverage_id), FOREIGN KEY(plan_id) REFERENCES plan(id), FOREIGN KEY(coverage_id) REFERENCES coverage(id));
ALTER TABLE plan_coverage ADD COLUMN IF NOT EXISTS coverage_type VARCHAR(255) NULL;
CREATE TABLE IF NOT EXISTS insurance_order (id BIGINT AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL, product_type_id BIGINT NOT NULL, entry_mode VARCHAR(20) NOT NULL DEFAULT 'manual', contract_no VARCHAR(255), status VARCHAR(32) NOT NULL, total_premium DECIMAL(12,2), created_at VARCHAR(19) NOT NULL, updated_at VARCHAR(19) NOT NULL, FOREIGN KEY(product_id) REFERENCES product(id), FOREIGN KEY(product_type_id) REFERENCES product_type(id));
ALTER TABLE insurance_order ADD COLUMN IF NOT EXISTS order_uuid VARCHAR(36);
UPDATE insurance_order SET order_uuid=CAST(RANDOM_UUID() AS VARCHAR) WHERE order_uuid IS NULL;
ALTER TABLE insurance_order ALTER COLUMN order_uuid SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_insurance_order_uuid ON insurance_order(order_uuid);
ALTER TABLE insurance_order ADD COLUMN IF NOT EXISTS entry_mode VARCHAR(20) NOT NULL DEFAULT 'manual';
ALTER TABLE insurance_order ADD COLUMN IF NOT EXISTS extra TEXT NULL;
CREATE TABLE IF NOT EXISTS order_customer (order_id BIGINT PRIMARY KEY, customer_type VARCHAR(20), customer_name VARCHAR(255), detail TEXT, source_snapshot TEXT, FOREIGN KEY(order_id) REFERENCES insurance_order(id));
ALTER TABLE order_customer ADD COLUMN IF NOT EXISTS source_snapshot TEXT;
CREATE TABLE IF NOT EXISTS order_plan (order_id BIGINT PRIMARY KEY, plan_id BIGINT, plan_name VARCHAR(255), total_premium DECIMAL(12,2), detail TEXT, FOREIGN KEY(order_id) REFERENCES insurance_order(id), FOREIGN KEY(plan_id) REFERENCES plan(id));
CREATE TABLE IF NOT EXISTS order_invoice (order_id BIGINT PRIMARY KEY, detail TEXT, FOREIGN KEY(order_id) REFERENCES insurance_order(id));
CREATE TABLE IF NOT EXISTS policy (id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT UNIQUE NOT NULL, policy_no VARCHAR(128) UNIQUE, status VARCHAR(32) NOT NULL, detail TEXT, current_version BIGINT, FOREIGN KEY(order_id) REFERENCES insurance_order(id));
CREATE TABLE IF NOT EXISTS policy_endorsement (id BIGINT AUTO_INCREMENT PRIMARY KEY, policy_id BIGINT NOT NULL, endorsement_no VARCHAR(128), version_no BIGINT, latest_policy_detail TEXT, received_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(policy_id) REFERENCES policy(id), UNIQUE(policy_id, endorsement_no));

ALTER TABLE product ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE product ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_product BEFORE INSERT, UPDATE ON product FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE product_type ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE product_type ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_product_type BEFORE INSERT, UPDATE ON product_type FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE plan ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE plan ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_plan BEFORE INSERT, UPDATE ON plan FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE coverage ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE coverage ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_coverage BEFORE INSERT, UPDATE ON coverage FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE plan_coverage ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE plan_coverage ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_plan_coverage BEFORE INSERT, UPDATE ON plan_coverage FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE order_customer ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE order_customer ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_order_customer BEFORE INSERT, UPDATE ON order_customer FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE order_plan ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE order_plan ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_order_plan BEFORE INSERT, UPDATE ON order_plan FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE order_invoice ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE order_invoice ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_order_invoice BEFORE INSERT, UPDATE ON order_invoice FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE policy ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE policy ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_policy BEFORE INSERT, UPDATE ON policy FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE policy_endorsement ADD COLUMN IF NOT EXISTS created_at VARCHAR(19);
ALTER TABLE policy_endorsement ADD COLUMN IF NOT EXISTS updated_at VARCHAR(19);
CREATE TRIGGER IF NOT EXISTS audit_policy_endorsement BEFORE INSERT, UPDATE ON policy_endorsement FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';

ALTER TABLE insurance_order ADD COLUMN IF NOT EXISTS active_contract VARCHAR(255);
UPDATE insurance_order SET active_contract=TRIM(contract_no) WHERE active_contract IS NULL AND contract_no IS NOT NULL AND TRIM(contract_no) <> '' AND status NOT IN ('CANCELLED','FAILED');
CREATE UNIQUE INDEX IF NOT EXISTS uq_order_active_contract ON insurance_order(active_contract);
CREATE TRIGGER IF NOT EXISTS audit_insurance_order BEFORE INSERT, UPDATE ON insurance_order FOR EACH ROW CALL 'cn.insurance.portal.AuditTimestampTrigger';
COMMENT ON COLUMN product.status IS 'ACTIVE=启用';
COMMENT ON COLUMN product_type.status IS 'ACTIVE=启用';
COMMENT ON COLUMN plan.status IS 'ACTIVE=启用';
COMMENT ON COLUMN coverage.status IS 'ACTIVE=启用';
COMMENT ON COLUMN insurance_order.status IS 'DRAFT=草稿；SUBMITTING=核保提交中；WAITING_PAYMENT=待支付；COMPLETED=已完成；SUBMIT_UNKNOWN=核保结果待确认；CANCELLED=已取消作废；FAILED=历史失败作废';
COMMENT ON COLUMN policy.status IS 'ISSUED=已出单';
COMMENT ON COLUMN insurance_order.entry_mode IS 'manual=自行填写；authorized=授权查询';
COMMENT ON COLUMN order_customer.customer_type IS 'PERSON=个人；COMPANY=企业';
