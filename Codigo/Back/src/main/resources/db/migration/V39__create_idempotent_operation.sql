-- Etapa 4.2: operações idempotentes (envio de notificações e importação de extratos).
--
-- O cliente gera UMA chave por operação (UUID) e a reutiliza em toda tentativa/consulta. O backend
-- registra a operação (e um item por destinatário/alvo) ANTES de falar com o provedor externo; uma
-- repetição com a mesma chave reconhece o registro e devolve/consulta o resultado em vez de enviar de
-- novo. Os provedores (e-mail, WhatsApp, bancos) NÃO oferecem idempotência: esta tabela impede a
-- duplicidade provocada pelo PRÓPRIO sistema; o que for incerto fica UNKNOWN, nunca é reenviado.
--
-- Sem FK para users de propósito (padrão dos logs, ver V37/V38): o registro sobrevive à exclusão do
-- usuário e num banco novo a ordem de criação não importa. Os itens têm FK para a operação.

CREATE TABLE IF NOT EXISTS idempotent_operation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operation_key VARCHAR(64) NOT NULL,
    operation_type VARCHAR(40) NOT NULL,
    owner_user_id BIGINT NOT NULL,
    owner_username VARCHAR(255) NOT NULL,
    registration_hash CHAR(64) NULL,
    cancel_requested_at DATETIME(6) NULL,
    cancel_requested_by VARCHAR(255) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    -- A chave é única no sistema todo: a unicidade é o que torna "criar se não existir" atômico.
    CONSTRAINT uk_idempotent_operation_key UNIQUE (operation_key),
    INDEX idx_idempotent_operation_owner (owner_user_id, created_at)
);

CREATE TABLE IF NOT EXISTS idempotent_operation_item (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operation_id BIGINT NOT NULL,
    recipient_ref VARCHAR(120) NOT NULL,
    -- PENDING | PROCESSING | SUCCEEDED | FAILED | UNKNOWN | CANCELLED
    status VARCHAR(20) NOT NULL,
    request_hash CHAR(64) NULL,
    message VARCHAR(500) NULL,
    detail_json TEXT NULL,
    claimed_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_idempotent_item_recipient UNIQUE (operation_id, recipient_ref),
    CONSTRAINT fk_idempotent_item_operation FOREIGN KEY (operation_id)
        REFERENCES idempotent_operation (id) ON DELETE CASCADE,
    INDEX idx_idempotent_item_status_claimed (status, claimed_at)
);
