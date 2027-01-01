-- G6 (B-07): CHECKs que os dados já satisfazem. grouped_product.price >= 0 (NÃO > 0: preço zero é
-- bonificação real). due_date nulo passa.

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND CONSTRAINT_NAME = 'chk_combined_scores_total_value_positive') = 0,
    'ALTER TABLE `combined_scores` ADD CONSTRAINT `chk_combined_scores_total_value_positive` CHECK (total_value > 0)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'purchases') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'purchases' AND CONSTRAINT_NAME = 'chk_purchases_total_positive') = 0,
    'ALTER TABLE `purchases` ADD CONSTRAINT `chk_purchases_total_positive` CHECK (total > 0)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND CONSTRAINT_NAME = 'chk_combined_scores_due_after_confirmed') = 0,
    'ALTER TABLE `combined_scores` ADD CONSTRAINT `chk_combined_scores_due_after_confirmed` CHECK (due_date >= confirmed_at)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'grouped_product') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'grouped_product' AND CONSTRAINT_NAME = 'chk_grouped_product_price_nonnegative') = 0,
    'ALTER TABLE `grouped_product` ADD CONSTRAINT `chk_grouped_product_price_nonnegative` CHECK (price >= 0)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabelas_preco_cliente') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabelas_preco_cliente' AND CONSTRAINT_NAME = 'chk_tabelas_preco_vigencia') = 0,
    'ALTER TABLE `tabelas_preco_cliente` ADD CONSTRAINT `chk_tabelas_preco_vigencia` CHECK (vigencia_inicio <= vigencia_fim)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
