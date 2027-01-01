-- G7 (C-02/C-07): índices de consulta em combined_scores e remoção dos redundantes.
-- client_id, invoice_ref e our_number já têm índice (FK/UNIQUE); falta status+due_date e your_number.

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND INDEX_NAME = 'idx_combined_scores_status_due_date') = 0,
    'CREATE INDEX `idx_combined_scores_status_due_date` ON `combined_scores` (`status`, `due_date`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND INDEX_NAME = 'idx_combined_scores_your_number') = 0,
    'CREATE INDEX `idx_combined_scores_your_number` ON `combined_scores` (`your_number`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'users' AND INDEX_NAME = 'UKr43af9ap4edm43mmtq01oddj6') > 0,
    'ALTER TABLE `users` DROP INDEX `UKr43af9ap4edm43mmtq01oddj6`',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage' AND INDEX_NAME = 'idx_ref') > 0,
    'ALTER TABLE `fiscal_note_xml_storage` DROP INDEX `idx_ref`',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
