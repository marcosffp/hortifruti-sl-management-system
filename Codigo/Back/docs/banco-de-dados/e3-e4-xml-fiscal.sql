-- E3 (B-04/A-02) e E4 (A-04): ligar o XML fiscal ao agrupamento e marcar como cancelado o XML de
-- NF cancelada. Rodar via `railway connect`, DEPOIS do deploy da V27 (coluna combined_score_id).
-- Backup recente antes. Cada bloco com START TRANSACTION termina em COMMIT/ROLLBACK à mão.

-- 0) Pré-checagem. Esperado: coluna existe; 218 ACTIVE; 19 sem agrupamento por invoice_ref.
SHOW COLUMNS FROM fiscal_note_xml_storage LIKE 'combined_score_id';
SELECT COUNT(*) AS total, SUM(combined_score_id IS NULL) AS sem_vinculo FROM fiscal_note_xml_storage;

-- ---------------------------------------------------------------------------------------------
-- E3a) Vínculo CERTO: invoice_ref do agrupamento = ref do XML. Esperado: 199 linhas (218 - 19).
START TRANSACTION;
UPDATE fiscal_note_xml_storage x
JOIN combined_scores cs ON cs.invoice_ref = x.ref
SET x.combined_score_id = cs.id
WHERE x.combined_score_id IS NULL;
SELECT COUNT(*) AS ligados FROM fiscal_note_xml_storage WHERE combined_score_id IS NOT NULL;
-- COMMIT;  ou  ROLLBACK;

-- E3b) Vínculo POR EVIDÊNCIA (16 NF): mesmo valor, mesma data (±3 dias), número de NF vizinho e o
-- agrupamento guarda hoje a NF seguinte. São EMISSÕES ANTERIORES (reemitidas) do mesmo agrupamento.
-- ATENÇÃO fiscal: se alguma dessas NF foi AUTORIZADA e não cancelada na Sefaz, existe NF em
-- duplicidade para a mesma venda. Este SQL só liga; NÃO altera status. Confirmar na Focus NFe.
-- Três delas têm cliente diferente do agrupamento (xml 137, 189, 209): conferir antes.
START TRANSACTION;
UPDATE fiscal_note_xml_storage SET combined_score_id = CASE id
  WHEN 83 THEN 385 WHEN 84 THEN 385 WHEN 85 THEN 385 WHEN 86 THEN 385
  WHEN 99 THEN 398 WHEN 101 THEN 399 WHEN 102 THEN 399 WHEN 104 THEN 400
  WHEN 116 THEN 417 WHEN 137 THEN 439 WHEN 141 THEN 442 WHEN 162 THEN 471
  WHEN 189 THEN 505 WHEN 193 THEN 508 WHEN 209 THEN 524
  WHEN 213 THEN 527 END
WHERE id IN (83,84,85,86,99,101,102,104,116,137,141,162,189,193,209,213)
  AND combined_score_id IS NULL;                          -- esperado: 16 linhas
-- (inclui a NF-1210 -> agrupamento 527: mesmo padrão, 1950.79 x 1950.78)
-- COMMIT;  ou  ROLLBACK;

-- E3 verificação. Esperado: sem vínculo = 3 (xml 61 sem explicação; 219 e 220 = anulações).
SELECT id, nf_number, client_name, total_value, issued_at FROM fiscal_note_xml_storage
WHERE combined_score_id IS NULL;

-- ---------------------------------------------------------------------------------------------
-- E4) Cancelado: SÓ onde é CERTO. Agrupamento CANCELADO com has_invoice = 0 e invoice_ref
-- preservado => a NF foi cancelada pelo fluxo (updateStatusAfterInvoiceCancellation zera
-- has_invoice). Esperado: 9 linhas.
-- NÃO marcar: CANCELADO_BOLETO (8; só o boleto caiu, a NF segue VÁLIDA) nem CANCELADO com
-- has_invoice = 1 (8; estado inconsistente, precisa da situação na Focus NFe).
START TRANSACTION;
UPDATE fiscal_note_xml_storage x
JOIN combined_scores cs ON cs.invoice_ref = x.ref
SET x.status = 'CANCELLED', x.cancelled_at = NOW()
WHERE cs.status = 'CANCELADO' AND cs.has_invoice = 0 AND x.status = 'ACTIVE';   -- esperado: 9
SELECT status, COUNT(*) FROM fiscal_note_xml_storage GROUP BY status;           -- 9 CANCELLED
-- COMMIT;  ou  ROLLBACK;
