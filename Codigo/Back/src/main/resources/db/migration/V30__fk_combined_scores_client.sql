-- G1 (B-01/R5): combined_scores.client_id -> clients (RESTRICT). Cliente com fatura nunca é excluído;
-- deleteClient só inativa.

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND CONSTRAINT_NAME = 'fk_combined_scores_client_id') = 0,
    'ALTER TABLE `combined_scores` ADD CONSTRAINT `fk_combined_scores_client_id` FOREIGN KEY (`client_id`) REFERENCES `clients` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
