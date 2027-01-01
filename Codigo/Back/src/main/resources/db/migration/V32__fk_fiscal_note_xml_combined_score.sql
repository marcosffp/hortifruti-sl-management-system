-- G3 (B-04/R9): XML fiscal -> combined_scores (SET NULL). O XML tem guarda fiscal e SOBREVIVE à
-- exclusão do agrupamento (só perde o vínculo).

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage' AND CONSTRAINT_NAME = 'fk_fiscal_note_xml_storage_combined_score_id') = 0,
    'ALTER TABLE `fiscal_note_xml_storage` ADD CONSTRAINT `fk_fiscal_note_xml_storage_combined_score_id` FOREIGN KEY (`combined_score_id`) REFERENCES `combined_scores` (`id`) ON DELETE SET NULL',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
