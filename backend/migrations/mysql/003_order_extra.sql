-- Apply once after backing up the MySQL database and checking existing columns.
ALTER TABLE insurance_order ADD COLUMN extra LONGTEXT NULL;
