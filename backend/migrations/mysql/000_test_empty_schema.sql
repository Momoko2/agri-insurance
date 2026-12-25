-- 仅供全新、空的 insurance_test 测试库使用；不得用于已有表的库或生产库。
-- MySQL DDL 会隐式提交，失败后可能留下部分表；先检查状态，再制定恢复方案。
-- 本文件包含当前 H2 结构中的字段和审计逻辑；初始化后不得盲目执行历史增量脚本。
USE insurance_test;

CREATE TABLE product (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255) NOT NULL,
  description TEXT, detail TEXT, status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用',
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE product_type (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, product_id BIGINT NOT NULL,
  name VARCHAR(255) NOT NULL, detail TEXT NULL, status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用',
  FOREIGN KEY (product_id) REFERENCES product(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plan (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, product_type_id BIGINT NOT NULL,
  name VARCHAR(255) NOT NULL, description TEXT, status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用',
  FOREIGN KEY (product_type_id) REFERENCES product_type(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE coverage (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, code VARCHAR(64) NOT NULL UNIQUE, name VARCHAR(255) NOT NULL, description TEXT,
  limit_amount VARCHAR(255) NULL, deductible VARCHAR(255) NULL, detail TEXT NULL, status VARCHAR(20) NOT NULL COMMENT 'ACTIVE=启用',
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE plan_coverage (
  plan_id BIGINT NOT NULL, coverage_id BIGINT NOT NULL,
  coverage_type VARCHAR(255) NULL, sort_order INT NOT NULL,
  PRIMARY KEY (plan_id, coverage_id), FOREIGN KEY (plan_id) REFERENCES plan(id),
  FOREIGN KEY (coverage_id) REFERENCES coverage(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE insurance_order (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL, product_type_id BIGINT NOT NULL,
  order_uuid VARCHAR(36) NOT NULL UNIQUE,
  entry_mode VARCHAR(20) NOT NULL DEFAULT 'manual' COMMENT 'manual=自行填写; authorized=授权查询', contract_no VARCHAR(255), active_contract VARCHAR(255) NULL UNIQUE,
  status VARCHAR(32) NOT NULL COMMENT 'DRAFT=草稿; SUBMITTING=核保提交中; WAITING_PAYMENT=待支付; COMPLETED=已完成; SUBMIT_UNKNOWN=结果待确认; CANCELLED=取消作废; FAILED=历史失败作废', total_premium DECIMAL(12,2),
  created_at VARCHAR(19) NOT NULL, updated_at VARCHAR(19) NOT NULL,
  extra LONGTEXT NULL, FOREIGN KEY(product_id) REFERENCES product(id),
  FOREIGN KEY(product_type_id) REFERENCES product_type(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE order_customer (
  order_id BIGINT PRIMARY KEY, customer_type VARCHAR(20) COMMENT 'PERSON=个人; COMPANY=企业', customer_name VARCHAR(255),
  detail TEXT, source_snapshot TEXT, FOREIGN KEY (order_id) REFERENCES insurance_order(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE order_plan (
  order_id BIGINT PRIMARY KEY, plan_id BIGINT, plan_name VARCHAR(255),
  total_premium DECIMAL(12,2), detail TEXT, FOREIGN KEY (order_id) REFERENCES insurance_order(id),
  FOREIGN KEY (plan_id) REFERENCES plan(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE order_invoice (
  order_id BIGINT PRIMARY KEY, detail TEXT, FOREIGN KEY (order_id) REFERENCES insurance_order(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE policy (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, order_id BIGINT UNIQUE NOT NULL,
  policy_no VARCHAR(128) UNIQUE, status VARCHAR(32) NOT NULL COMMENT 'ISSUED=已出单', detail TEXT,
  current_version BIGINT, FOREIGN KEY (order_id) REFERENCES insurance_order(id),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE policy_endorsement (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, policy_id BIGINT NOT NULL, endorsement_no VARCHAR(128),
  version_no BIGINT, latest_policy_detail TEXT, received_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  FOREIGN KEY (policy_id) REFERENCES policy(id), UNIQUE (policy_id, endorsement_no),
  created_at VARCHAR(19) NULL, updated_at VARCHAR(19) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TRIGGER audit_product_insert BEFORE INSERT ON product FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_product_update BEFORE UPDATE ON product FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_product_type_insert BEFORE INSERT ON product_type FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_product_type_update BEFORE UPDATE ON product_type FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_plan_insert BEFORE INSERT ON plan FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_plan_update BEFORE UPDATE ON plan FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_coverage_insert BEFORE INSERT ON coverage FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_coverage_update BEFORE UPDATE ON coverage FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_plan_coverage_insert BEFORE INSERT ON plan_coverage FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_plan_coverage_update BEFORE UPDATE ON plan_coverage FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_order_customer_insert BEFORE INSERT ON order_customer FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_order_customer_update BEFORE UPDATE ON order_customer FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_order_plan_insert BEFORE INSERT ON order_plan FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_order_plan_update BEFORE UPDATE ON order_plan FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_order_invoice_insert BEFORE INSERT ON order_invoice FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_order_invoice_update BEFORE UPDATE ON order_invoice FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_policy_insert BEFORE INSERT ON policy FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_policy_update BEFORE UPDATE ON policy FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');

CREATE TRIGGER audit_policy_endorsement_insert BEFORE INSERT ON policy_endorsement FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_policy_endorsement_update BEFORE UPDATE ON policy_endorsement FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s');
CREATE TRIGGER audit_insurance_order_insert BEFORE INSERT ON insurance_order FOR EACH ROW SET NEW.created_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.active_contract=IF(NEW.status IN ('CANCELLED','FAILED') OR NEW.contract_no IS NULL OR TRIM(NEW.contract_no)='',NULL,TRIM(NEW.contract_no));
CREATE TRIGGER audit_insurance_order_update BEFORE UPDATE ON insurance_order FOR EACH ROW SET NEW.created_at=OLD.created_at, NEW.updated_at=DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), NEW.active_contract=IF(NEW.status IN ('CANCELLED','FAILED') OR NEW.contract_no IS NULL OR TRIM(NEW.contract_no)='',NULL,TRIM(NEW.contract_no));
