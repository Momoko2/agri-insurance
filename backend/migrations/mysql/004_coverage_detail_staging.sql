-- Existing MySQL installations only: back up and inspect first; do not run on the 000 fresh schema.
-- The application migration validates legacy plan-specific values before copying missing fields
-- into coverage.detail and dropping the legacy columns. Conflicting values stop startup.
-- MySQL DDL is not transactional; inspect the schema after an interrupted run before retrying.
ALTER TABLE coverage ADD COLUMN detail TEXT NULL;
ALTER TABLE plan_coverage ADD COLUMN coverage_type VARCHAR(255) NULL;
