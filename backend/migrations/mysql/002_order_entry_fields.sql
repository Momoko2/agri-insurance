-- Execute once after backup and checking that these columns do not already exist.
-- Existing orders need their true entry_mode and trusted snapshots reviewed before use.
ALTER TABLE insurance_order ADD COLUMN entry_mode VARCHAR(20) NOT NULL DEFAULT 'manual';
ALTER TABLE order_customer ADD COLUMN source_snapshot TEXT NULL;
