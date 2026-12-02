-- =====================================================================
-- POS SYSTEM - PAYMENT TERMINAL SUPPORT (V9)
-- Engine: MySQL 8.0 InnoDB
-- Objectives: Associate payments with terminal_id for accurate multi-terminal
--             cash shift settlement and cashier reporting.
-- =====================================================================

SET @exist := (SELECT COUNT(*) FROM information_schema.COLUMNS 
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment' AND COLUMN_NAME = 'terminal_id');
SET @sqlstmt := IF(@exist = 0, 'ALTER TABLE payment ADD COLUMN terminal_id VARCHAR(50) NULL DEFAULT ''POS_1''', 'SELECT 1');
PREPARE stmt FROM @sqlstmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @exist_idx := (SELECT COUNT(*) FROM information_schema.STATISTICS 
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment' AND INDEX_NAME = 'idx_payment_terminal_date');
SET @sql_idx := IF(@exist_idx = 0, 'CREATE INDEX idx_payment_terminal_date ON payment (terminal_id, payment_date)', 'SELECT 1');
PREPARE stmt FROM @sql_idx;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
