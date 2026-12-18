-- N-02: reatribui os agrupamentos sem cliente (ids 10, 11, 21) a um cliente arquivado.
-- Rodar PRIMEIRO na homologação, e em produção só com backup recém-feito.
-- Pré-requisito: migration V26 aplicada (coluna clients.ativo existe).
-- Colunas conferidas contra V19/V22 (combined_score_client_change_log) e a entidade Client.
--
-- COMO RODAR: UM COMANDO POR VEZ, na ordem dos passos (consoles web como o do Railway não aceitam
-- vários comandos juntos nem mantêm sessão). Por isso o script NÃO usa variável de sessão nem
-- transação: o cliente arquivado é achado por document = 'ARQUIVADO'. Se tiver acesso por CLI
-- (railway connect), pode rodar tudo numa sessão com START TRANSACTION ... COMMIT/ROLLBACK.
-- Cada passo é seguro de repetir SE o anterior falhou antes de gravar; se o passo 3 falhar depois
-- do passo 2, apague o log com: DELETE FROM combined_score_client_change_log
--   WHERE changed_by_username = 'migracao-N-02';  e refaça do passo 2.

-- 0) Pré-checagem (somente leitura). Esperado: 12 órfãos, soma 6354.08, ids 10/11/21.
SELECT COUNT(*) AS orfaos, SUM(cs.total_value) AS soma,
       GROUP_CONCAT(DISTINCT cs.client_id ORDER BY cs.client_id) AS client_ids
FROM combined_scores cs LEFT JOIN clients c ON c.id = cs.client_id
WHERE c.id IS NULL;
SELECT COUNT(*) AS ja_existe_arquivado FROM clients WHERE document = 'ARQUIVADO';  -- esperado: 0
-- Se algum valor divergir (principalmente na homologação, onde os ids podem ser outros): PARE.

-- 1) Cliente arquivado (ativo = 0: nunca aparece em lista nem seletor).
INSERT INTO clients
  (client_name, address, document, variable_price, only_billet, requires_purchase_proof,
   ativo, created_at, updated_at)
VALUES
  ('CLIENTE ARQUIVADO / NÃO IDENTIFICADO', '-', 'ARQUIVADO', 0, 0, 0, 0, NOW(), NOW());
SELECT id AS arquivado_id FROM clients WHERE document = 'ARQUIVADO';  -- esperado: 1 linha

-- 2) Trilha de auditoria ANTES de mover (guarda os ids originais 10, 11 e 21).
INSERT INTO combined_score_client_change_log
  (combined_score_id, previous_client_id, new_client_id, transferred_purchases,
   changed_by_user_id, changed_by_username, changed_at, repriced_items, previous_total, new_total)
SELECT cs.id, cs.client_id, (SELECT id FROM clients WHERE document = 'ARQUIVADO'), 0, NULL, 'migracao-N-02', NOW(), 0, cs.total_value, cs.total_value
FROM combined_scores cs LEFT JOIN clients c ON c.id = cs.client_id
WHERE c.id IS NULL;                                   -- esperado: 12 linhas

-- 3) Reatribuição.
UPDATE combined_scores cs LEFT JOIN clients c ON c.id = cs.client_id
SET cs.client_id = (SELECT id FROM clients WHERE document = 'ARQUIVADO')
WHERE c.id IS NULL;                                   -- esperado: 12 linhas afetadas

-- 4) Verificações.
SELECT COUNT(*) AS orfaos_restantes FROM combined_scores cs
  LEFT JOIN clients c ON c.id = cs.client_id WHERE c.id IS NULL;          -- esperado: 0
SELECT COUNT(*) AS movidos, SUM(total_value) AS soma
  FROM combined_scores
  WHERE client_id = (SELECT id FROM clients WHERE document = 'ARQUIVADO');                            -- esperado: 12 e 6354.08
SELECT COUNT(*) AS log_gerado FROM combined_score_client_change_log
  WHERE changed_by_username = 'migracao-N-02';                            -- esperado: 12

-- Algo divergiu? Pare e me envie as saídas antes de continuar.
