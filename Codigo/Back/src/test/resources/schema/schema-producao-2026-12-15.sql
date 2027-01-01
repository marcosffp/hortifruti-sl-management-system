-- Esquema REAL de produção (SHOW CREATE TABLE) em 15/12/2026, após as migrations V1..V27.
-- Somente referência/versionamento (C-01). AUTO_INCREMENT removido. Não é uma migration.

CREATE TABLE `billet_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `cancelled_at` datetime(6) DEFAULT NULL,
  `combined_score_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `object_key` varchar(500) NOT NULL,
  `status` enum('ACTIVE','CANCELLED') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK8didatr9wxue6jijre3249i5t` (`object_key`),
  KEY `idx_billet_files_combined_score_id` (`combined_score_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `capturas_nota_pendentes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `atualizada_em` datetime(6) DEFAULT NULL,
  `content_type` varchar(255) NOT NULL,
  `criada_em` datetime(6) NOT NULL,
  `dispositivo_id` bigint DEFAULT NULL,
  `extracao_json` text,
  `mensagem_erro` varchar(255) DEFAULT NULL,
  `r2_key` varchar(255) NOT NULL,
  `status` enum('CONFIRMADA','DESCARTADA','ERRO','EXTRAINDO','PRONTA','RECEBIDA') NOT NULL,
  `usuario_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_capturas_nota_pendentes_usuario_id` (`usuario_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `chat_session` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `client_id` bigint DEFAULT NULL,
  `context` enum('BOLETO','NOTA_FISCAL','OUTRO','PEDIDO') DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `paused_until` datetime(6) DEFAULT NULL,
  `phone_number` varchar(20) NOT NULL,
  `status` enum('AWAITING_DOCUMENT','AWAITING_HUMAN','CLOSED','MENU','PAUSED') NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_chat_session_phone_number` (`phone_number`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_alerta` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `estabelecimento` varchar(255) NOT NULL,
  `tipo` varchar(40) NOT NULL,
  `venda_id` bigint DEFAULT NULL,
  `texto` varchar(500) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cielo_alerta_estabelecimento` (`estabelecimento`),
  KEY `fk_cielo_alerta_venda` (`venda_id`),
  CONSTRAINT `fk_cielo_alerta_venda` FOREIGN KEY (`venda_id`) REFERENCES `cielo_venda` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_carga` (
  `estabelecimento` varchar(255) NOT NULL,
  `historico_inicio` date DEFAULT NULL,
  `historico_fim` date DEFAULT NULL,
  `hoje_data` date DEFAULT NULL,
  `hoje_ate_hora` time DEFAULT NULL,
  `atualizado_em` datetime NOT NULL,
  `atualizado_por` varchar(255) DEFAULT NULL,
  `avisos` text,
  PRIMARY KEY (`estabelecimento`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_importacao_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `estabelecimento` varchar(255) NOT NULL,
  `usuario` varchar(255) DEFAULT NULL,
  `enviado_em` datetime NOT NULL,
  `arquivos` text,
  `resultado` varchar(255) NOT NULL,
  `detalhes` text,
  PRIMARY KEY (`id`),
  KEY `idx_cielo_importacao_log` (`estabelecimento`,`enviado_em`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_recebimento` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `estabelecimento` varchar(255) NOT NULL,
  `data_pagamento` date NOT NULL,
  `forma_categoria` varchar(30) NOT NULL,
  `forma_rotulo` varchar(255) NOT NULL,
  `estimado` tinyint(1) NOT NULL,
  `qtd_vendas` int NOT NULL,
  `bruto_cent` bigint NOT NULL,
  `taxa_cent` bigint NOT NULL,
  `liquido_cent` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cielo_recebimento_data` (`estabelecimento`,`data_pagamento`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_recebimento_dia_venda` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `recebimento_id` bigint NOT NULL,
  `data_venda` date NOT NULL,
  `qtd` int NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cielo_recebimento_dia_venda` (`recebimento_id`),
  CONSTRAINT `fk_cielo_dia_venda_recebimento` FOREIGN KEY (`recebimento_id`) REFERENCES `cielo_recebimento` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_recusada` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `venda_id` bigint NOT NULL,
  `refeita` tinyint(1) NOT NULL,
  `refeita_por_venda_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cielo_recusada_venda` (`venda_id`),
  KEY `fk_cielo_recusada_refeita` (`refeita_por_venda_id`),
  CONSTRAINT `fk_cielo_recusada_refeita` FOREIGN KEY (`refeita_por_venda_id`) REFERENCES `cielo_venda` (`id`),
  CONSTRAINT `fk_cielo_recusada_venda` FOREIGN KEY (`venda_id`) REFERENCES `cielo_venda` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cielo_venda` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `estabelecimento` varchar(255) NOT NULL,
  `data_venda` date NOT NULL,
  `hora_venda` time NOT NULL,
  `forma_pagamento` varchar(255) NOT NULL,
  `forma_categoria` varchar(30) NOT NULL,
  `bandeira` varchar(255) DEFAULT NULL,
  `valor_bruto_cent` bigint NOT NULL,
  `taxa_cent` bigint NOT NULL,
  `valor_liquido_cent` bigint DEFAULT NULL,
  `status` varchar(255) NOT NULL,
  `status_categoria` varchar(20) NOT NULL,
  `motivo` varchar(255) DEFAULT NULL,
  `data_lancamento` date DEFAULT NULL,
  `data_prevista_pagamento` date DEFAULT NULL,
  `estimado` tinyint(1) NOT NULL,
  `origem` varchar(20) NOT NULL,
  `nsu` varchar(255) NOT NULL,
  `codigo_autorizacao` varchar(255) DEFAULT NULL,
  `numero_maquina` varchar(255) DEFAULT NULL,
  `tipo_captura` varchar(255) DEFAULT NULL,
  `parcelas` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cielo_venda` (`estabelecimento`,`data_venda`,`forma_pagamento`,`nsu`),
  KEY `idx_cielo_venda_pagamento` (`estabelecimento`,`data_prevista_pagamento`),
  KEY `idx_cielo_venda_status` (`estabelecimento`,`status_categoria`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `cliente_produto_mapeamento` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `cliente_id` bigint NOT NULL,
  `codigo_produto_cliente` varchar(255) NOT NULL,
  `fiscal_product_id` bigint NOT NULL,
  `confirmado_em` datetime NOT NULL,
  `confirmado_por` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_cliente_produto_mapeamento` (`cliente_id`,`codigo_produto_cliente`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `clients` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `address` varchar(255) NOT NULL,
  `client_name` varchar(255) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `document` varchar(255) NOT NULL,
  `email` varchar(255) DEFAULT NULL,
  `last_purchase_date` date DEFAULT NULL,
  `phone_number` varchar(255) DEFAULT NULL,
  `state_indicator` int DEFAULT NULL,
  `state_registration` varchar(255) DEFAULT NULL,
  `total_purchase_value` decimal(38,2) DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL,
  `variable_price` bit(1) NOT NULL,
  `cide_code` varchar(255) NOT NULL DEFAULT '0000',
  `only_billet` tinyint(1) NOT NULL DEFAULT '0',
  `requires_purchase_proof` bit(1) NOT NULL,
  `nickname` varchar(255) DEFAULT NULL,
  `ativo` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKsrv16ica2c1csub334bxjjb59` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `combined_score_client_change_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `combined_score_id` bigint NOT NULL,
  `previous_client_id` bigint NOT NULL,
  `new_client_id` bigint NOT NULL,
  `transferred_purchases` int NOT NULL,
  `changed_by_user_id` bigint DEFAULT NULL,
  `changed_by_username` varchar(255) DEFAULT NULL,
  `changed_at` datetime NOT NULL,
  `repriced_items` int NOT NULL DEFAULT '0',
  `previous_total` decimal(15,2) DEFAULT NULL,
  `new_total` decimal(15,2) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cs_client_change_log_combined_score` (`combined_score_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `combined_score_photo_files` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `combined_score_id` bigint NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `object_key` varchar(500) NOT NULL,
  `status` enum('ACTIVE','CANCELLED') NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKsg3bkuge1vx3wa3orbvidle3l` (`object_key`),
  KEY `idx_combined_score_photo_files_combined_score_id` (`combined_score_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `combined_score_recalculation_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `combined_score_id` bigint NOT NULL,
  `period_start` datetime NOT NULL,
  `period_end` datetime NOT NULL,
  `added_purchase_ids` text,
  `removed_purchase_ids` text,
  `total_purchases` int NOT NULL,
  `previous_total` decimal(15,2) DEFAULT NULL,
  `new_total` decimal(15,2) DEFAULT NULL,
  `recalculated_by_user_id` bigint DEFAULT NULL,
  `recalculated_by_username` varchar(255) DEFAULT NULL,
  `recalculated_at` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_cs_recalculation_log_combined_score` (`combined_score_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `combined_scores` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `client_id` bigint NOT NULL,
  `confirmed_at` date DEFAULT NULL,
  `due_date` date DEFAULT NULL,
  `has_billet` bit(1) NOT NULL,
  `has_invoice` bit(1) NOT NULL,
  `invoice_ref` varchar(255) DEFAULT NULL,
  `our_number` varchar(255) DEFAULT NULL,
  `status` enum('CANCELADO','CANCELADO_BOLETO','CANCELADO_NOTA_FISCAL','PAGO','PENDENTE') NOT NULL,
  `total_value` decimal(15,2) NOT NULL,
  `your_number` varchar(255) DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `updated_at` datetime NOT NULL,
  `period_start` datetime DEFAULT NULL,
  `period_end` datetime DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `dispositivos_vinculados` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `nome_dispositivo` varchar(255) NOT NULL,
  `pareado_em` datetime(6) NOT NULL,
  `revogado_em` datetime(6) DEFAULT NULL,
  `token_hash` varchar(64) NOT NULL,
  `ultimo_uso_em` datetime(6) DEFAULT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK5ovf1ssqhc43plrcbuf4pusko` (`token_hash`),
  KEY `idx_dispositivos_vinculados_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `fiscal_note_annulment` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `original_ref` varchar(100) NOT NULL,
  `original_number` varchar(20) NOT NULL,
  `original_access_key` varchar(44) NOT NULL,
  `annulment_ref` varchar(100) NOT NULL,
  `status` varchar(20) NOT NULL,
  `annulment_number` varchar(20) DEFAULT NULL,
  `annulment_access_key` varchar(44) DEFAULT NULL,
  `sefaz_status` varchar(10) DEFAULT NULL,
  `sefaz_message` varchar(1000) DEFAULT NULL,
  `active_slot` int DEFAULT NULL,
  `created_at` datetime NOT NULL,
  `updated_at` datetime NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_fiscal_note_annulment_ref` (`annulment_ref`),
  UNIQUE KEY `uk_fiscal_note_annulment_active` (`original_ref`,`active_slot`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `fiscal_note_xml_storage` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `ref` varchar(100) NOT NULL,
  `nf_number` varchar(50) NOT NULL,
  `client_name` varchar(255) NOT NULL,
  `total_value` decimal(15,2) NOT NULL,
  `issued_at` date NOT NULL,
  `xml_content` longtext,
  `created_at` datetime NOT NULL,
  `cancelled_at` datetime(6) DEFAULT NULL,
  `danfe_object_key` varchar(500) DEFAULT NULL,
  `object_key` varchar(500) DEFAULT NULL,
  `status` enum('ACTIVE','CANCELLED') NOT NULL,
  `combined_score_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `ref` (`ref`),
  KEY `idx_issued_at` (`issued_at`),
  KEY `idx_ref` (`ref`),
  KEY `idx_fiscal_note_xml_storage_combined_score_id` (`combined_score_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `fiscal_products` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `cfop` varchar(255) NOT NULL,
  `code` varchar(255) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `description` varchar(255) NOT NULL,
  `icms` varchar(255) NOT NULL,
  `ncm` varchar(255) NOT NULL,
  `unidade_comercial` varchar(255) NOT NULL,
  `unidade_tributavel` varchar(255) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `peso_caixa_kg` decimal(10,3) DEFAULT NULL,
  `peso_caixa_kg_atualizado_em` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK90c3a84wpvuehpml4tq0k3lp4` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `flyway_schema_history` (
  `installed_rank` int NOT NULL,
  `version` varchar(50) DEFAULT NULL,
  `description` varchar(200) NOT NULL,
  `type` varchar(20) NOT NULL,
  `script` varchar(1000) NOT NULL,
  `checksum` int DEFAULT NULL,
  `installed_by` varchar(100) NOT NULL,
  `installed_on` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `execution_time` int NOT NULL,
  `success` tinyint(1) NOT NULL,
  PRIMARY KEY (`installed_rank`),
  KEY `flyway_schema_history_s_idx` (`success`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `freight_config` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `administrative_costs_percentage` decimal(12,4) NOT NULL,
  `base_salary` decimal(12,4) NOT NULL,
  `charges_percentage` decimal(12,4) NOT NULL,
  `depreciation_cost_per_km` decimal(12,4) NOT NULL,
  `fixed_fee` decimal(12,4) NOT NULL,
  `fuel_price` decimal(12,4) NOT NULL,
  `insurance_cost_per_km` decimal(12,4) NOT NULL,
  `km_per_liter_consumption` decimal(12,4) NOT NULL,
  `maintenance_cost_per_km` decimal(12,4) NOT NULL,
  `margin_percentage` decimal(12,4) NOT NULL,
  `monthly_hours_worked` decimal(12,4) NOT NULL,
  `tire_cost_per_km` decimal(12,4) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `google_oauth_tokens` (
  `store_key` varchar(255) NOT NULL,
  `encrypted_value` longblob NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`store_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `grouped_product` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(255) NOT NULL,
  `name` varchar(255) NOT NULL,
  `price` decimal(10,4) NOT NULL,
  `quantity` decimal(10,4) NOT NULL,
  `total_value` decimal(12,4) NOT NULL,
  `combined_score_id` bigint NOT NULL,
  `created_at` datetime NOT NULL,
  `updated_at` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKiun46ldxld099ahg03gakekne` (`combined_score_id`),
  CONSTRAINT `FKiun46ldxld099ahg03gakekne` FOREIGN KEY (`combined_score_id`) REFERENCES `combined_scores` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `invoice_products` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `code` varchar(255) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `name` varchar(255) NOT NULL,
  `price` decimal(10,4) NOT NULL,
  `quantity` decimal(10,4) NOT NULL,
  `unit_type` varchar(255) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `purchase_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  KEY `FKlvh2vn24xtr6rpbrkea0xx33y` (`purchase_id`),
  CONSTRAINT `FKlvh2vn24xtr6rpbrkea0xx33y` FOREIGN KEY (`purchase_id`) REFERENCES `purchases` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `login_audit_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `failure_reason` enum('ACCOUNT_LOCKED','BAD_PASSWORD','IP_LOCKED','USER_NOT_FOUND') DEFAULT NULL,
  `ip_address` varchar(64) NOT NULL,
  `success` bit(1) NOT NULL,
  `user_agent` varchar(512) DEFAULT NULL,
  `username` varchar(255) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_login_audit_logs_username` (`username`),
  KEY `idx_login_audit_logs_ip_address` (`ip_address`),
  KEY `idx_login_audit_logs_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `login_lockouts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `failed_attempts` int NOT NULL,
  `identifier` varchar(255) NOT NULL,
  `identifier_type` enum('ACCOUNT','IP') NOT NULL,
  `last_attempt_at` datetime(6) DEFAULT NULL,
  `last_email_sent_at` datetime(6) DEFAULT NULL,
  `locked_until` datetime(6) DEFAULT NULL,
  `lockout_level` int NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_login_lockouts_type_identifier` (`identifier_type`,`identifier`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `oauth_credential_entries` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `data_store_id` varchar(100) NOT NULL,
  `entry_key` varchar(100) NOT NULL,
  `value` tinyblob NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKf2n4vx3hrhml2sfw7s2laij3e` (`data_store_id`,`entry_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `product_box_weight_history` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `fiscal_product_id` bigint NOT NULL,
  `peso_anterior` decimal(10,3) DEFAULT NULL,
  `peso_novo` decimal(10,3) NOT NULL,
  `origem` varchar(255) NOT NULL,
  `criado_em` datetime NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_fiscal_product_id` (`fiscal_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `products` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `low_sales_months` varchar(500) DEFAULT NULL,
  `name` varchar(100) NOT NULL,
  `peak_sales_months` varchar(500) DEFAULT NULL,
  `temperature_category` enum('AMENO','CONGELANDO','FRIO','QUENTE') NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `purchase_client_change_log` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `purchase_id` bigint NOT NULL,
  `previous_client_id` bigint NOT NULL,
  `new_client_id` bigint NOT NULL,
  `changed_by_user_id` bigint DEFAULT NULL,
  `changed_by_username` varchar(255) DEFAULT NULL,
  `changed_at` datetime NOT NULL,
  `repriced_items` int NOT NULL DEFAULT '0',
  `previous_total` decimal(15,2) DEFAULT NULL,
  `new_total` decimal(15,2) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_purchase_client_change_log_purchase` (`purchase_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `purchases` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `purchase_date` datetime(6) NOT NULL,
  `total` decimal(15,2) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `client_id` bigint NOT NULL,
  `combined_score_id` bigint DEFAULT NULL,
  `imagem_r2_key` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `FKjqf6yxso9c2fay9itpx9c3n7l` (`client_id`),
  CONSTRAINT `FKjqf6yxso9c2fay9itpx9c3n7l` FOREIGN KEY (`client_id`) REFERENCES `clients` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `refresh_tokens` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `expires_at` datetime(6) NOT NULL,
  `revoked_at` datetime(6) DEFAULT NULL,
  `token_hash` varchar(64) NOT NULL,
  `user_id` bigint NOT NULL,
  `replaced_by_hash` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKo2mlirhldriil2y7krapq4frt` (`token_hash`),
  KEY `idx_refresh_tokens_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `statements` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `bank` enum('BANCO_DO_BRASIL','SICOOB','UNKNOWN') DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `file_path` longblob,
  `name` varchar(200) NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `object_key` varchar(500) DEFAULT NULL,
  `origin` enum('API','PDF_UPLOAD') DEFAULT NULL,
  `period_end` date DEFAULT NULL,
  `period_start` date DEFAULT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tabela_preco_cliente_itens` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tabela_preco_cliente_id` bigint NOT NULL,
  `codigo_produto_cliente` varchar(255) NOT NULL,
  `nome_produto_cliente` varchar(255) NOT NULL,
  `preco` decimal(10,4) DEFAULT NULL,
  `fiscal_product_id` bigint DEFAULT NULL,
  `confianca_matching` double DEFAULT NULL,
  `status_match` varchar(30) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_tabela_preco_cliente_itens_tabela` (`tabela_preco_cliente_id`),
  KEY `idx_tabela_preco_cliente_itens_fiscal_product` (`fiscal_product_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `tabelas_preco_cliente` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `cliente_id` bigint NOT NULL,
  `competencia_mes` int NOT NULL,
  `competencia_ano` int NOT NULL,
  `vigencia_inicio` date NOT NULL,
  `vigencia_fim` date NOT NULL,
  `versao` int NOT NULL,
  `status` varchar(20) NOT NULL,
  `origem_arquivo_nome` varchar(255) DEFAULT NULL,
  `importado_em` datetime NOT NULL,
  `importado_por` bigint DEFAULT NULL,
  `confirmado_em` datetime DEFAULT NULL,
  `confirmado_por` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tabela_preco_cliente_competencia_versao` (`cliente_id`,`competencia_ano`,`competencia_mes`,`versao`),
  KEY `idx_tabela_preco_cliente_vigencia` (`cliente_id`,`vigencia_inicio`,`vigencia_fim`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `transactions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `amount` decimal(15,2) NOT NULL,
  `batch` varchar(255) DEFAULT NULL,
  `category` varchar(32) NOT NULL,
  `cod_history` varchar(255) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `document` varchar(255) DEFAULT NULL,
  `hash` varchar(255) NOT NULL,
  `history` varchar(500) NOT NULL,
  `source_agency` varchar(255) DEFAULT NULL,
  `transaction_date` date NOT NULL,
  `transaction_type` enum('CREDITO','DEBITO') NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `statement_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKt8mtj04hwswyu6pbaharpwe43` (`hash`),
  KEY `FKk78y4qgfbojbdvnh6lulwp2xs` (`statement_id`),
  CONSTRAINT `FKk78y4qgfbojbdvnh6lulwp2xs` FOREIGN KEY (`statement_id`) REFERENCES `statements` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `password` varchar(255) NOT NULL,
  `position` varchar(255) NOT NULL,
  `role` enum('EMPLOYEE','MANAGER') NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `username` varchar(255) NOT NULL,
  `must_change_password` bit(1) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKr43af9ap4edm43mmtq01oddj6` (`username`),
  UNIQUE KEY `uk_users_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
