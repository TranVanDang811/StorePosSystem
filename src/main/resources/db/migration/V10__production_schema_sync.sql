-- =====================================================================
-- POS SYSTEM - PRODUCTION SCHEMA SYNCHRONIZATION & CONSTRAINTS (V10)
-- Engine: MySQL 8.0 InnoDB (utf8mb4_unicode_ci)
-- Objectives:
--   1. Sync BOM ProductRecipe, AutoReorder, and Unit Conversion columns
--   2. Sync PosTerminalSession table & Orders/Category/ImportOrder/Shift columns
--   3. Align webhook_events columns with WebhookEvent JPA entity
--   4. Add OrderDetail.note for item preparation notes
--   5. Enforce UNIQUE constraint on user.phone against concurrent dupes
-- =====================================================================

-- 1. PRODUCT_RECIPE (BOM) TABLE
CREATE TABLE IF NOT EXISTS product_recipe (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    created_at DATETIME(6) NULL,
    updated_at DATETIME(6) NULL,
    product_id VARCHAR(36) NOT NULL,
    ingredient_id VARCHAR(36) NOT NULL,
    quantity_required DECIMAL(12, 3) NOT NULL,
    unit VARCHAR(30) NULL,
    CONSTRAINT uk_product_recipe_item UNIQUE (product_id, ingredient_id),
    CONSTRAINT fk_product_recipe_product FOREIGN KEY (product_id) REFERENCES product (id) ON DELETE CASCADE,
    CONSTRAINT fk_product_recipe_ingredient FOREIGN KEY (ingredient_id) REFERENCES product (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. POS_TERMINAL_SESSION TABLE (Multi-terminal exclusive cashier lock)
CREATE TABLE IF NOT EXISTS pos_terminal_session (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    terminal_id VARCHAR(50) NOT NULL,
    user_id VARCHAR(64) NULL,
    username VARCHAR(100) NOT NULL,
    full_name VARCHAR(150) NULL,
    session_jti VARCHAR(100) NULL,
    active BIT(1) NOT NULL DEFAULT b'1',
    locked_at DATETIME(6) NULL,
    last_heartbeat_at DATETIME(6) NULL,
    expires_at DATETIME(6) NULL,
    CONSTRAINT uk_pos_terminal_id UNIQUE (terminal_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. PRODUCT: AUTO-REORDER, BOM PRODUCT TYPE & UNIT CONVERSION COLUMNS
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'min_stock');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN min_stock INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'target_stock');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN target_stock INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'pack_size');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN pack_size INT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'auto_reorder_enabled');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN auto_reorder_enabled BIT(1) NULL DEFAULT b''1''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'product_type');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN product_type VARCHAR(30) NULL DEFAULT ''READY_TO_SELL''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'recipe_unit');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN recipe_unit VARCHAR(30) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'conversion_factor');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN conversion_factor DECIMAL(12, 3) NULL DEFAULT 1.000', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND COLUMN_NAME = 'fractional_used');
SET @sql := IF(@exist = 0, 'ALTER TABLE product ADD COLUMN fractional_used DECIMAL(12, 3) NULL DEFAULT 0.000', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. ORDERS & ORDER_DETAIL COLUMNS
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'terminal_id');
SET @sql := IF(@exist = 0, 'ALTER TABLE orders ADD COLUMN terminal_id VARCHAR(50) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_detail' AND COLUMN_NAME = 'note');
SET @sql := IF(@exist = 0, 'ALTER TABLE order_detail ADD COLUMN note VARCHAR(255) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. CATEGORY PREFIX CODE
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'category' AND COLUMN_NAME = 'prefix_code');
SET @sql := IF(@exist = 0, 'ALTER TABLE category ADD COLUMN prefix_code VARCHAR(10) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. IMPORT_ORDER AUTO-REORDER & SUPPLIER EMAIL TRACKING COLUMNS
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order' AND COLUMN_NAME = 'auto_generated');
SET @sql := IF(@exist = 0, 'ALTER TABLE import_order ADD COLUMN auto_generated BIT(1) NULL DEFAULT b''0''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order' AND COLUMN_NAME = 'supplier_sent_at');
SET @sql := IF(@exist = 0, 'ALTER TABLE import_order ADD COLUMN supplier_sent_at DATETIME(6) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order' AND COLUMN_NAME = 'supplier_sent_to');
SET @sql := IF(@exist = 0, 'ALTER TABLE import_order ADD COLUMN supplier_sent_to VARCHAR(255) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 7. SHIFT DENOMINATION, STATS & NOTE COLUMNS
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'total_orders');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN total_orders BIGINT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'total_customers');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN total_customers BIGINT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note500k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note500k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note200k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note200k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note100k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note100k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note50k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note50k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note20k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note20k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note10k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note10k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note5k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note5k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note2k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note2k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'note1k');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN note1k BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 8. WEBHOOK_EVENTS ALIGNMENT WITH JPA ENTITY
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND COLUMN_NAME = 'order_id');
SET @sql := IF(@exist = 0, 'ALTER TABLE webhook_events ADD COLUMN order_id VARCHAR(64) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND COLUMN_NAME = 'amount');
SET @sql := IF(@exist = 0, 'ALTER TABLE webhook_events ADD COLUMN amount DECIMAL(15, 2) NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND COLUMN_NAME = 'response_body');
SET @sql := IF(@exist = 0, 'ALTER TABLE webhook_events ADD COLUMN response_body TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND COLUMN_NAME = 'retry_count');
SET @sql := IF(@exist = 0, 'ALTER TABLE webhook_events ADD COLUMN retry_count INT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND COLUMN_NAME = 'event_type');
SET @sql := IF(@exist > 0, 'ALTER TABLE webhook_events MODIFY COLUMN event_type VARCHAR(100) NULL DEFAULT ''PAYMENT''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Ensure webhook_events indexes
SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events' AND INDEX_NAME = 'idx_webhook_order_id');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_webhook_order_id ON webhook_events (order_id)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 9. USER PHONE NORMALIZATION & UNIQUE GUARD
UPDATE user SET phone = NULL WHERE phone IS NOT NULL AND TRIM(phone) = '';

SET @exist_uq := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND INDEX_NAME = 'uq_user_phone');
SET @dup_cnt := (SELECT COUNT(*) FROM (SELECT phone FROM user WHERE phone IS NOT NULL GROUP BY phone HAVING COUNT(*) > 1) t);
SET @sql_uq := IF(@exist_uq = 0 AND @dup_cnt = 0, 'ALTER TABLE user ADD CONSTRAINT uq_user_phone UNIQUE (phone)', 'SELECT 1');
PREPARE stmt FROM @sql_uq; EXECUTE stmt; DEALLOCATE PREPARE stmt;
