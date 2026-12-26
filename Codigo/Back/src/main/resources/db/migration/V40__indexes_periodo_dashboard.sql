-- Etapa 3 (performance): índices nas colunas de PERÍODO filtradas pelo dashboard e pelos relatórios.
--
-- `transactions.transaction_date` e `combined_scores.confirmed_at` são filtradas por intervalo
-- (BETWEEN) em DashboardService, relatórios, exportações e na listagem paginada de transações, mas
-- não tinham índice: toda consulta lia a tabela inteira. Medido em MySQL 8.4 com o esquema real de
-- produção e volume sintético (300 mil transações / 100 mil agrupamentos), consulta de 1 mês:
-- 300.001 -> 5.146 linhas lidas e ~166 ms -> ~7 ms (transactions); 100.001 -> 1.705 linhas e
-- ~57 ms -> ~2 ms (combined_scores). Detalhes: docs/implementacao-etapa-3-performance.md.
--
-- Mesmo padrão da V36: idempotente e guardada (tabela inexistente ou índice já criado => no-op).
-- Só cria índice; nenhum dado nem coluna é alterado, e o rollback é um DROP INDEX.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'transactions') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'transactions' AND INDEX_NAME = 'idx_transactions_transaction_date') = 0,
    'CREATE INDEX `idx_transactions_transaction_date` ON `transactions` (`transaction_date`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.STATISTICS
         WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores' AND INDEX_NAME = 'idx_combined_scores_confirmed_at') = 0,
    'CREATE INDEX `idx_combined_scores_confirmed_at` ON `combined_scores` (`confirmed_at`)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
