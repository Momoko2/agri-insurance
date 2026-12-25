-- Run once after backing up the database and confirming this column does not exist.
-- The application copies legacy product.detail.typeContent[type_id] into empty
-- product_type.detail on startup and leaves the original product JSON untouched.
ALTER TABLE product_type ADD COLUMN detail TEXT NULL;
