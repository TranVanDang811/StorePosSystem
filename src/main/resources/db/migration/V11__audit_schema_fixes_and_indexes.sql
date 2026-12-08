-- =====================================================================
-- POS SYSTEM - AUDIT SCHEMA SYNCHRONIZATION, OPTIMISTIC LOCKS & INDEXES (V11)
-- Engine: MySQL 8.0 InnoDB (utf8mb4_unicode_ci)
-- =====================================================================

-- 1. PAYMENT_REFUND LEDGER TABLE (Accurate shift cash drawer & refund reporting by refund time/terminal)
CREATE TABLE IF NOT EXISTS payment_refund (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    payment_id VARCHAR(64) NOT NULL,
    order_id VARCHAR(64) NOT NULL,
    refund_amount DECIMAL(15, 2) NOT NULL,
    refund_method VARCHAR(30) NOT NULL,
    terminal_id VARCHAR(50) NULL,
    shift_id VARCHAR(64) NULL,
    refunded_by VARCHAR(100) NULL,
    reason VARCHAR(255) NULL,
    refund_date DATETIME(6) NOT NULL,
    created_at DATETIME(6) NULL,
    INDEX idx_payment_refund_payment (payment_id),
    INDEX idx_payment_refund_drawer (refund_date, refund_method, terminal_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Backfill legacy refunds where total_refunded > 0 and no ledger row exists yet
INSERT INTO payment_refund (
    id, payment_id, order_id, refund_amount, refund_method,
    terminal_id, shift_id, refunded_by, reason, refund_date, created_at
)
SELECT
    UUID(),
    p.id,
    p.order_id,
    p.total_refunded,
    p.method,
    p.terminal_id,
    NULL,
    'LEGACY_BACKFILL',
    'Backfilled historical refund',
    COALESCE(p.updated_at, p.payment_date),
    NOW(6)
FROM payment p
WHERE p.total_refunded IS NOT NULL
  AND p.total_refunded > 0
  AND NOT EXISTS (SELECT 1 FROM payment_refund pr WHERE pr.payment_id = p.id);

-- 2. ALIGN V7 AI TABLES WITH HIBERNATE 6 TYPES (BIT(1) & DATETIME(6))
SET @has_ai_conv := (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_conversations');
SET @sql := IF(@has_ai_conv > 0,
    'ALTER TABLE ai_conversations MODIFY COLUMN is_archived BIT(1) NOT NULL DEFAULT b''0'', MODIFY COLUMN created_at DATETIME(6) NULL, MODIFY COLUMN updated_at DATETIME(6) NULL',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_ai_msg := (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_messages');
SET @sql := IF(@has_ai_msg > 0,
    'ALTER TABLE ai_messages MODIFY COLUMN created_at DATETIME(6) NULL, MODIFY COLUMN updated_at DATETIME(6) NULL',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_ai_usage := (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ai_usage_logs');
SET @sql := IF(@has_ai_usage > 0,
    'ALTER TABLE ai_usage_logs MODIFY COLUMN created_at DATETIME(6) NULL, MODIFY COLUMN updated_at DATETIME(6) NULL',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 3. ALIGN outbox_events & webhook_events WITH JPA ENTITIES
SET @has_last_error := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outbox_events' AND COLUMN_NAME = 'last_error');
SET @sql := IF(@has_last_error > 0, 'ALTER TABLE outbox_events DROP COLUMN last_error', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_outbox := (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outbox_events');
SET @sql := IF(@has_outbox > 0,
    'ALTER TABLE outbox_events MODIFY COLUMN max_retries INT NOT NULL DEFAULT 5',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_webhook := (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'webhook_events');
SET @sql := IF(@has_webhook > 0,
    'UPDATE webhook_events SET status = ''PROCESSED'' WHERE status = ''RECEIVED''',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(@has_webhook > 0,
    'ALTER TABLE webhook_events MODIFY COLUMN status VARCHAR(30) NOT NULL DEFAULT ''PENDING'', MODIFY COLUMN payload LONGTEXT NULL, MODIFY COLUMN response_body LONGTEXT NULL, MODIFY COLUMN event_type VARCHAR(100) NULL DEFAULT ''PAYMENT''',
    'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 4. OPTIMISTIC LOCKING VERSION COLUMNS FOR CONCURRENCY SAFETY
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment' AND COLUMN_NAME = 'version');
SET @sql := IF(@exist = 0, 'ALTER TABLE payment ADD COLUMN version BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order' AND COLUMN_NAME = 'version');
SET @sql := IF(@exist = 0, 'ALTER TABLE import_order ADD COLUMN version BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order_detail' AND COLUMN_NAME = 'version');
SET @sql := IF(@exist = 0, 'ALTER TABLE import_order_detail ADD COLUMN version BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND COLUMN_NAME = 'version');
SET @sql := IF(@exist = 0, 'ALTER TABLE shift ADD COLUMN version BIGINT NOT NULL DEFAULT 0', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 5. DISCOUNT MANUALLY_DISABLED FLAG & ORDER_DETAIL CONSUMED INGREDIENTS SNAPSHOT
SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'discount' AND COLUMN_NAME = 'manually_disabled');
SET @sql := IF(@exist = 0, 'ALTER TABLE discount ADD COLUMN manually_disabled BIT(1) NOT NULL DEFAULT b''0''', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_detail' AND COLUMN_NAME = 'consumed_ingredients_json');
SET @sql := IF(@exist = 0, 'ALTER TABLE order_detail ADD COLUMN consumed_ingredients_json TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 6. PERFORMANCE INDEXES IDENTIFIED BY AUDIT
SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND INDEX_NAME = 'idx_orders_terminal_id');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_orders_terminal_id ON orders (terminal_id)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment' AND INDEX_NAME = 'idx_payment_user_status_date');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_payment_user_status_date ON payment (user_id, status, payment_date)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'audit_events' AND INDEX_NAME = 'idx_audit_occurred_at');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_audit_occurred_at ON audit_events (occurred_at DESC)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'audit_events' AND INDEX_NAME = 'idx_audit_aggregate_id_occurred');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_audit_aggregate_id_occurred ON audit_events (aggregate_id, occurred_at DESC)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'shift' AND INDEX_NAME = 'idx_shift_status_times');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_shift_status_times ON shift (status, start_time, end_time)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND INDEX_NAME = 'idx_user_email');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_user_email ON user (email)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND INDEX_NAME = 'idx_user_created_at');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_user_created_at ON user (created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product' AND INDEX_NAME = 'idx_product_created_at');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_product_created_at ON product (created_at DESC)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'import_order' AND INDEX_NAME = 'idx_import_order_status_date');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_import_order_status_date ON import_order (status, import_date)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exist := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'outbox_events' AND INDEX_NAME = 'idx_outbox_ordering_status_created');
SET @sql := IF(@exist = 0, 'CREATE INDEX idx_outbox_ordering_status_created ON outbox_events (ordering_key, status, created_at)', 'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
