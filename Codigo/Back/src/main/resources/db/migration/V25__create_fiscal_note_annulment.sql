-- NF-e de entrada emitida para anular os efeitos de uma NF-e de venda com destinatário incorreto.
-- active_slot = 1 enquanto a anulação está em processamento/autorizada e NULL quando rejeitada:
-- a UNIQUE (original_ref, active_slot) impede duas anulações ativas para a mesma nota (o MySQL
-- permite vários NULLs), mas libera nova tentativa depois de uma rejeição.
CREATE TABLE IF NOT EXISTS fiscal_note_annulment (
    id BIGINT NOT NULL AUTO_INCREMENT,
    original_ref VARCHAR(100) NOT NULL,
    original_number VARCHAR(20) NOT NULL,
    original_access_key VARCHAR(44) NOT NULL,
    annulment_ref VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL,
    annulment_number VARCHAR(20) NULL,
    annulment_access_key VARCHAR(44) NULL,
    sefaz_status VARCHAR(10) NULL,
    sefaz_message VARCHAR(1000) NULL,
    active_slot TINYINT NULL,
    created_at DATETIME NOT NULL,
    updated_at DATETIME NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_fiscal_note_annulment_ref UNIQUE (annulment_ref),
    CONSTRAINT uk_fiscal_note_annulment_active UNIQUE (original_ref, active_slot)
);
