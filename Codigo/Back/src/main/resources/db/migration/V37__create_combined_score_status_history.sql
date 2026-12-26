-- C-05: histórico de transições de status do agrupamento (de, para, quando, quem, por quê).
-- Sem FK de propósito (padrão dos logs): sobrevive à exclusão do agrupamento.
-- Guarda: num banco novo a tabela do agrupamento ainda não existe quando o Flyway roda.

CREATE TABLE IF NOT EXISTS combined_score_status_history (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    combined_score_id BIGINT NOT NULL,
    from_status VARCHAR(30) NULL,
    to_status VARCHAR(30) NOT NULL,
    changed_at DATETIME(6) NOT NULL,
    changed_by VARCHAR(255) NULL,
    reason VARCHAR(255) NULL,
    INDEX idx_cs_status_history_combined_score (combined_score_id)
);

-- Ponto de partida: uma linha por agrupamento com o status ATUAL (não é o passado, que não foi
-- registrado). Só roda se ainda não há histórico algum, então reexecutar não duplica.
SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'combined_scores') > 0
    AND (SELECT COUNT(*) FROM combined_score_status_history) = 0,
    'INSERT INTO combined_score_status_history (combined_score_id, from_status, to_status, changed_at, changed_by, reason) SELECT id, NULL, status, COALESCE(updated_at, created_at), ''migracao-C-05'', ''Estado inicial (histórico anterior não registrado)'' FROM combined_scores',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
