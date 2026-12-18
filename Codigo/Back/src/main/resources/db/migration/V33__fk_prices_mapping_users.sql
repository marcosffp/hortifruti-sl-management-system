-- G4 (R11-R18): preços, mapeamento, histórico de peso, tokens, dispositivos e capturas.

-- Idempotente e guardada (tabela/constraint inexistente => no-op). Pré-condições verificadas em
-- produção em 15/12/2026 (0 órfãos/duplicatas/violações). Uma migration por grupo: se uma falhar,
-- o Flyway para nela e o estado fica restrito a esse grupo.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabelas_preco_cliente') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabelas_preco_cliente' AND CONSTRAINT_NAME = 'fk_tabelas_preco_cliente_cliente_id') = 0,
    'ALTER TABLE `tabelas_preco_cliente` ADD CONSTRAINT `fk_tabelas_preco_cliente_cliente_id` FOREIGN KEY (`cliente_id`) REFERENCES `clients` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabela_preco_cliente_itens') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabela_preco_cliente_itens' AND CONSTRAINT_NAME = 'fk_tabela_preco_cliente_itens_tabela_preco_cliente_id') = 0,
    'ALTER TABLE `tabela_preco_cliente_itens` ADD CONSTRAINT `fk_tabela_preco_cliente_itens_tabela_preco_cliente_id` FOREIGN KEY (`tabela_preco_cliente_id`) REFERENCES `tabelas_preco_cliente` (`id`) ON DELETE CASCADE',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabela_preco_cliente_itens') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'tabela_preco_cliente_itens' AND CONSTRAINT_NAME = 'fk_tabela_preco_cliente_itens_fiscal_product_id') = 0,
    'ALTER TABLE `tabela_preco_cliente_itens` ADD CONSTRAINT `fk_tabela_preco_cliente_itens_fiscal_product_id` FOREIGN KEY (`fiscal_product_id`) REFERENCES `fiscal_products` (`id`) ON DELETE SET NULL',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'cliente_produto_mapeamento') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'cliente_produto_mapeamento' AND CONSTRAINT_NAME = 'fk_cliente_produto_mapeamento_cliente_id') = 0,
    'ALTER TABLE `cliente_produto_mapeamento` ADD CONSTRAINT `fk_cliente_produto_mapeamento_cliente_id` FOREIGN KEY (`cliente_id`) REFERENCES `clients` (`id`) ON DELETE CASCADE',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'cliente_produto_mapeamento') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'cliente_produto_mapeamento' AND CONSTRAINT_NAME = 'fk_cliente_produto_mapeamento_fiscal_product_id') = 0,
    'ALTER TABLE `cliente_produto_mapeamento` ADD CONSTRAINT `fk_cliente_produto_mapeamento_fiscal_product_id` FOREIGN KEY (`fiscal_product_id`) REFERENCES `fiscal_products` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'product_box_weight_history') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'product_box_weight_history' AND CONSTRAINT_NAME = 'fk_product_box_weight_history_fiscal_product_id') = 0,
    'ALTER TABLE `product_box_weight_history` ADD CONSTRAINT `fk_product_box_weight_history_fiscal_product_id` FOREIGN KEY (`fiscal_product_id`) REFERENCES `fiscal_products` (`id`) ON DELETE CASCADE',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'refresh_tokens') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'refresh_tokens' AND CONSTRAINT_NAME = 'fk_refresh_tokens_user_id') = 0,
    'ALTER TABLE `refresh_tokens` ADD CONSTRAINT `fk_refresh_tokens_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'dispositivos_vinculados') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'dispositivos_vinculados' AND CONSTRAINT_NAME = 'fk_dispositivos_vinculados_user_id') = 0,
    'ALTER TABLE `dispositivos_vinculados` ADD CONSTRAINT `fk_dispositivos_vinculados_user_id` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'capturas_nota_pendentes') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'capturas_nota_pendentes' AND CONSTRAINT_NAME = 'fk_capturas_nota_pendentes_usuario_id') = 0,
    'ALTER TABLE `capturas_nota_pendentes` ADD CONSTRAINT `fk_capturas_nota_pendentes_usuario_id` FOREIGN KEY (`usuario_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'capturas_nota_pendentes') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'capturas_nota_pendentes' AND CONSTRAINT_NAME = 'fk_capturas_nota_pendentes_dispositivo_id') = 0,
    'ALTER TABLE `capturas_nota_pendentes` ADD CONSTRAINT `fk_capturas_nota_pendentes_dispositivo_id` FOREIGN KEY (`dispositivo_id`) REFERENCES `dispositivos_vinculados` (`id`) ON DELETE SET NULL',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
