-- Recebimentos de cartão (Cielo). Dados derivados de CSVs enviados manualmente: cada envio substitui
-- por completo os dados do estabelecimento (ver CieloPersistenciaService). Dinheiro SEMPRE em
-- centavos inteiros (BIGINT). Não há coluna para número de cartão nem dado de pagador do Pix.
CREATE TABLE IF NOT EXISTS cielo_venda (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    estabelecimento VARCHAR(30) NOT NULL,
    data_venda DATE NOT NULL,
    hora_venda TIME NOT NULL,
    forma_pagamento VARCHAR(100) NOT NULL,
    forma_categoria VARCHAR(30) NOT NULL,
    bandeira VARCHAR(60) NULL,
    valor_bruto_cent BIGINT NOT NULL,
    taxa_cent BIGINT NOT NULL,
    valor_liquido_cent BIGINT NULL,
    status VARCHAR(60) NOT NULL,
    status_categoria VARCHAR(20) NOT NULL,
    motivo VARCHAR(255) NULL,
    data_lancamento DATE NULL,
    data_prevista_pagamento DATE NULL,
    estimado BOOLEAN NOT NULL,
    origem VARCHAR(20) NOT NULL,
    nsu VARCHAR(60) NOT NULL,
    codigo_autorizacao VARCHAR(60) NULL,
    numero_maquina VARCHAR(60) NULL,
    tipo_captura VARCHAR(60) NULL,
    parcelas INT NULL,
    UNIQUE KEY uk_cielo_venda (estabelecimento, data_venda, forma_pagamento, nsu),
    INDEX idx_cielo_venda_pagamento (estabelecimento, data_prevista_pagamento),
    INDEX idx_cielo_venda_status (estabelecimento, status_categoria)
);

CREATE TABLE IF NOT EXISTS cielo_recebimento (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    estabelecimento VARCHAR(30) NOT NULL,
    data_pagamento DATE NOT NULL,
    forma_categoria VARCHAR(30) NOT NULL,
    forma_rotulo VARCHAR(100) NOT NULL,
    estimado BOOLEAN NOT NULL,
    qtd_vendas INT NOT NULL,
    bruto_cent BIGINT NOT NULL,
    taxa_cent BIGINT NOT NULL,
    liquido_cent BIGINT NOT NULL,
    INDEX idx_cielo_recebimento_data (estabelecimento, data_pagamento)
);

CREATE TABLE IF NOT EXISTS cielo_recebimento_dia_venda (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recebimento_id BIGINT NOT NULL,
    data_venda DATE NOT NULL,
    qtd INT NOT NULL,
    INDEX idx_cielo_recebimento_dia_venda (recebimento_id),
    CONSTRAINT fk_cielo_dia_venda_recebimento FOREIGN KEY (recebimento_id)
        REFERENCES cielo_recebimento (id)
);

CREATE TABLE IF NOT EXISTS cielo_recusada (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    venda_id BIGINT NOT NULL,
    refeita BOOLEAN NOT NULL,
    refeita_por_venda_id BIGINT NULL,
    UNIQUE KEY uk_cielo_recusada_venda (venda_id),
    CONSTRAINT fk_cielo_recusada_venda FOREIGN KEY (venda_id) REFERENCES cielo_venda (id),
    CONSTRAINT fk_cielo_recusada_refeita FOREIGN KEY (refeita_por_venda_id) REFERENCES cielo_venda (id)
);

CREATE TABLE IF NOT EXISTS cielo_alerta (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    estabelecimento VARCHAR(30) NOT NULL,
    tipo VARCHAR(40) NOT NULL,
    venda_id BIGINT NULL,
    texto VARCHAR(500) NOT NULL,
    INDEX idx_cielo_alerta_estabelecimento (estabelecimento),
    CONSTRAINT fk_cielo_alerta_venda FOREIGN KEY (venda_id) REFERENCES cielo_venda (id)
);

-- Estado atual: uma linha por estabelecimento.
CREATE TABLE IF NOT EXISTS cielo_carga (
    estabelecimento VARCHAR(30) NOT NULL PRIMARY KEY,
    historico_inicio DATE NULL,
    historico_fim DATE NULL,
    hoje_data DATE NULL,
    hoje_ate_hora TIME NULL,
    atualizado_em DATETIME NOT NULL,
    atualizado_por VARCHAR(100) NULL,
    avisos TEXT NULL
);

-- Auditoria mínima do envio (quem, quando, quais arquivos). Nunca guarda conteúdo de venda.
CREATE TABLE IF NOT EXISTS cielo_importacao_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    estabelecimento VARCHAR(30) NOT NULL,
    usuario VARCHAR(100) NULL,
    enviado_em DATETIME NOT NULL,
    arquivos TEXT NULL,
    resultado VARCHAR(10) NOT NULL,
    detalhes TEXT NULL,
    INDEX idx_cielo_importacao_log (estabelecimento, enviado_em)
);
