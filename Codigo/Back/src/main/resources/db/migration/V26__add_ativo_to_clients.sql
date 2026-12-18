-- Fase C (B-01): cliente com histórico nunca é excluído, só inativado. 1 = em uso, 0 = arquivado.
-- Listagens e seletores filtram ativo = 1; agrupamentos antigos continuam resolvendo o nome do
-- cliente mesmo inativo (findById não filtra).
--
-- Guarda por existência da tabela: num banco novo o Flyway roda antes do Hibernate criar "clients"
-- (ver V18); aí vira no-op e o Hibernate cria a tabela já com a coluna (a entidade declara ativo).
-- DEFAULT 1 mantém todos os clientes existentes ativos, sem UPDATE.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'clients') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'clients' AND COLUMN_NAME = 'ativo') = 0,
    'ALTER TABLE clients ADD COLUMN ativo TINYINT(1) NOT NULL DEFAULT 1',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
