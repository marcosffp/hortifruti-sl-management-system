-- G2 (R6/R7/R8): compras e arquivos do agrupamento -> combined_scores (RESTRICT).
-- O código já desvincula as compras e apaga boletos/PDF de fotos antes de excluir o agrupamento.

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'purchases') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'purchases' AND CONSTRAINT_NAME = 'fk_purchases_combined_score_id') = 0,
    'ALTER TABLE `purchases` ADD CONSTRAINT `fk_purchases_combined_score_id` FOREIGN KEY (`combined_score_id`) REFERENCES `combined_scores` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'billet_files') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'billet_files' AND CONSTRAINT_NAME = 'fk_billet_files_combined_score_id') = 0,
    'ALTER TABLE `billet_files` ADD CONSTRAINT `fk_billet_files_combined_score_id` FOREIGN KEY (`combined_score_id`) REFERENCES `combined_scores` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_score_photo_files') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_score_photo_files' AND CONSTRAINT_NAME = 'fk_combined_score_photo_files_combined_score_id') = 0,
    'ALTER TABLE `combined_score_photo_files` ADD CONSTRAINT `fk_combined_score_photo_files_combined_score_id` FOREIGN KEY (`combined_score_id`) REFERENCES `combined_scores` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
