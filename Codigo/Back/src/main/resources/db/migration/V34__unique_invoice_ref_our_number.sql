-- G5 (B-09): UNIQUE em invoice_ref e our_number (NULL é permitido várias vezes). your_number NÃO:
-- 13 valores repetidos em produção (pendência N-07).

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND INDEX_NAME = 'uk_combined_scores_invoice_ref') = 0,
    'ALTER TABLE `combined_scores` ADD CONSTRAINT `uk_combined_scores_invoice_ref` UNIQUE (`invoice_ref`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND INDEX_NAME = 'uk_combined_scores_our_number') = 0,
    'ALTER TABLE `combined_scores` ADD CONSTRAINT `uk_combined_scores_our_number` UNIQUE (`our_number`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
