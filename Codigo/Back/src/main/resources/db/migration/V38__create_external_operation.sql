-- Etapa 1 (fronteiras transacionais): registro durável de operações com efeito em sistema externo
-- (emissão/cancelamento de NF-e na Focus NFe, emissão de boleto no Sicoob).
--
-- A operação é registrada ANTES da chamada HTTP (transação curta T1) e concluída DEPOIS (T2). Se o
-- processo cair, ou a resposta se perder, a linha continua aberta (STARTED/UNKNOWN/EXTERNAL_CONFIRMED)
-- e o job de reconciliação consulta o sistema externo pela chave de correlação (external_ref).
--
-- Sem FK para combined_scores de propósito (padrão dos logs, ver V37): num banco novo essa tabela
-- ainda não existe quando o Flyway roda, e o registro deve sobreviver à exclusão do agrupamento.

CREATE TABLE IF NOT EXISTS external_operation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operation_type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    combined_score_id BIGINT NULL,
    external_ref VARCHAR(100) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    last_error VARCHAR(500) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    finished_at DATETIME(6) NULL,
    resolved_by VARCHAR(255) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    INDEX idx_external_operation_score_type_status (combined_score_id, operation_type, status),
    INDEX idx_external_operation_status_updated (status, updated_at),
    INDEX idx_external_operation_ref (external_ref)
);
