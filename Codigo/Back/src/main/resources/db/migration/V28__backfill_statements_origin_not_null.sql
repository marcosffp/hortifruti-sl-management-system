-- C-09: a V7 (backfill de statements.origin) foi pulada pela baseline do Flyway (version 11) e
-- deixou 19 extratos com origin NULL. Preenche com PDF_UPLOAD (upload manual, fluxo removido) e
-- passa a coluna para NOT NULL: só os fluxos de API (BB/Sicoob) criam extratos e ambos gravam origin.
--
-- Guarda por existência da coluna (num banco novo o Hibernate ainda não criou a tabela).

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'statements' AND COLUMN_NAME = 'origin') > 0,
    'UPDATE statements SET origin = ''PDF_UPLOAD'' WHERE origin IS NULL',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'statements' AND COLUMN_NAME = 'origin'
       AND IS_NULLABLE = 'YES') > 0,
    'ALTER TABLE statements MODIFY origin ENUM(''API'',''PDF_UPLOAD'') NOT NULL',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
