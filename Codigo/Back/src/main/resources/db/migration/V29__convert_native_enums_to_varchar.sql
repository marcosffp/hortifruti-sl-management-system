-- B-11: converte ENUM nativo do MySQL em VARCHAR(30) (o ddl-auto=update nunca altera a lista de um
-- ENUM existente: causa de V9 e V12-V14 não terem efeito, ver V15). Valores e nulidade preservados.
--
-- Cada coluna só é alterada se a tabela/coluna existir E ainda for ENUM (idempotente; num banco
-- novo as tabelas ainda não existem quando o Flyway roda e o Hibernate as cria já com VARCHAR, pois
-- as entidades declaram columnDefinition). chat_session (sem entidade, vazia) fica de fora.

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `billet_files` MODIFY `status` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'billet_files' AND COLUMN_NAME = 'status' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `capturas_nota_pendentes` MODIFY `status` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'capturas_nota_pendentes' AND COLUMN_NAME = 'status' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `combined_score_photo_files` MODIFY `status` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_score_photo_files' AND COLUMN_NAME = 'status' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `combined_scores` MODIFY `status` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND COLUMN_NAME = 'status' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `fiscal_note_xml_storage` MODIFY `status` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage' AND COLUMN_NAME = 'status' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `login_audit_logs` MODIFY `failure_reason` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'login_audit_logs' AND COLUMN_NAME = 'failure_reason' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `login_lockouts` MODIFY `identifier_type` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'login_lockouts' AND COLUMN_NAME = 'identifier_type' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `products` MODIFY `temperature_category` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'products' AND COLUMN_NAME = 'temperature_category' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `statements` MODIFY `bank` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'statements' AND COLUMN_NAME = 'bank' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `statements` MODIFY `origin` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'statements' AND COLUMN_NAME = 'origin' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `transactions` MODIFY `transaction_type` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'transactions' AND COLUMN_NAME = 'transaction_type' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @dbname = DATABASE();
SET @stmt = (SELECT IF(
    COUNT(*) > 0,
    CONCAT('ALTER TABLE `users` MODIFY `role` VARCHAR(30) ', IF(MAX(IS_NULLABLE) = 'NO', 'NOT NULL', 'NULL')),
    'SELECT 1')
  FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'users' AND COLUMN_NAME = 'role' AND DATA_TYPE = 'enum');
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
