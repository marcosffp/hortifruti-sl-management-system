-- Fase 0: diagnóstico SOMENTE LEITURA (H1–H8 da avaliação independente).
-- Rodar em prod e hml; colar a saída de volta na conversa.

-- H5/H6: tabelas, estimativa de linhas e tamanho
SELECT table_name, table_rows, ROUND((data_length+index_length)/1024/1024,2) AS mb
FROM information_schema.tables WHERE table_schema = DATABASE() ORDER BY table_name;

-- Histórico do Flyway
SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank;

-- H1: colunas ENUM nativas / binárias / texto longo
SELECT table_name, column_name, column_type FROM information_schema.columns
WHERE table_schema = DATABASE() AND data_type IN ('enum','set','longblob','blob','longtext','text','json')
ORDER BY table_name, column_name;

-- FKs existentes
SELECT table_name, column_name, referenced_table_name, constraint_name
FROM information_schema.key_column_usage
WHERE table_schema = DATABASE() AND referenced_table_name IS NOT NULL ORDER BY table_name;

-- H8: índices existentes
SELECT table_name, index_name, non_unique, GROUP_CONCAT(column_name ORDER BY seq_in_index) AS colunas
FROM information_schema.statistics WHERE table_schema = DATABASE()
GROUP BY table_name, index_name, non_unique ORDER BY table_name, index_name;

-- H2: órfãos (só contagens)
SELECT 'combined_scores sem cliente' AS caso, COUNT(*) AS n FROM combined_scores cs LEFT JOIN clients c ON c.id = cs.client_id WHERE c.id IS NULL
UNION ALL SELECT 'purchases com combined_score inexistente', COUNT(*) FROM purchases p LEFT JOIN combined_scores cs ON cs.id = p.combined_score_id WHERE p.combined_score_id IS NOT NULL AND cs.id IS NULL
UNION ALL SELECT 'billet_files sem agrupamento', COUNT(*) FROM billet_files b LEFT JOIN combined_scores cs ON cs.id = b.combined_score_id WHERE cs.id IS NULL
UNION ALL SELECT 'photo_files sem agrupamento', COUNT(*) FROM combined_score_photo_files f LEFT JOIN combined_scores cs ON cs.id = f.combined_score_id WHERE cs.id IS NULL
UNION ALL SELECT 'tabelas_preco sem cliente', COUNT(*) FROM tabelas_preco_cliente t LEFT JOIN clients c ON c.id = t.cliente_id WHERE c.id IS NULL
UNION ALL SELECT 'itens_tabela sem tabela', COUNT(*) FROM tabela_preco_cliente_itens i LEFT JOIN tabelas_preco_cliente t ON t.id = i.tabela_preco_cliente_id WHERE t.id IS NULL
UNION ALL SELECT 'mapeamento sem cliente', COUNT(*) FROM cliente_produto_mapeamento m LEFT JOIN clients c ON c.id = m.cliente_id WHERE c.id IS NULL
UNION ALL SELECT 'mapeamento sem produto fiscal', COUNT(*) FROM cliente_produto_mapeamento m LEFT JOIN fiscal_products f ON f.id = m.fiscal_product_id WHERE f.id IS NULL
UNION ALL SELECT 'refresh_tokens sem usuario', COUNT(*) FROM refresh_tokens r LEFT JOIN users u ON u.id = r.user_id WHERE u.id IS NULL
UNION ALL SELECT 'NF (xml_storage) sem agrupamento', COUNT(*) FROM fiscal_note_xml_storage x LEFT JOIN combined_scores cs ON cs.invoice_ref = x.ref WHERE cs.id IS NULL;

-- H3: duplicatas
SELECT 'invoice_ref duplicado' AS caso, COUNT(*) AS n FROM (SELECT invoice_ref FROM combined_scores WHERE invoice_ref IS NOT NULL GROUP BY invoice_ref HAVING COUNT(*) > 1) d
UNION ALL SELECT 'our_number duplicado', COUNT(*) FROM (SELECT our_number FROM combined_scores WHERE our_number IS NOT NULL GROUP BY our_number HAVING COUNT(*) > 1) d
UNION ALL SELECT 'your_number duplicado', COUNT(*) FROM (SELECT your_number FROM combined_scores WHERE your_number IS NOT NULL GROUP BY your_number HAVING COUNT(*) > 1) d
UNION ALL SELECT 'documento de cliente duplicado', COUNT(*) FROM (SELECT REGEXP_REPLACE(document,'[^0-9]','') FROM clients GROUP BY 1 HAVING COUNT(*) > 1) d;

-- Status e inconsistência de flags
SELECT status, has_billet, has_invoice, COUNT(*) AS n FROM combined_scores GROUP BY status, has_billet, has_invoice ORDER BY n DESC;

-- NF cancelada cujo XML ainda existe / já foi apagado (F-03)
SELECT cs.status, cs.invoice_ref IS NOT NULL AS tem_ref, COUNT(*) AS n,
       SUM(x.id IS NULL) AS sem_xml_storage
FROM combined_scores cs LEFT JOIN fiscal_note_xml_storage x ON x.ref = cs.invoice_ref
WHERE cs.status IN ('CANCELADO','CANCELADO_NOTA_FISCAL') GROUP BY cs.status, tem_ref;

-- H4: compras fora de agrupamentos válidos já cobertas acima; pagamento: existe data de pagamento?
SHOW CREATE TABLE combined_scores;
SHOW CREATE TABLE transactions;
SHOW GRANTS;
