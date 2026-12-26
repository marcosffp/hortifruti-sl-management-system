-- R8: 6 linhas ACTIVE em combined_score_photo_files sem agrupamento.
-- Decisão: APAGAR (não religar). Cada linha é um PDF GERADO a partir das fotos das compras
-- (purchases.imagem_r2_key), que continuam intactas; o PDF é regenerável sob demanda e o
-- agrupamento a que pertencia não existe mais, então não há a que religar.
-- Rodar via `railway connect`, um passo por vez. Pré-requisito: backup recente.

-- 1) Listar (somente leitura). Esperado: 6 linhas. ANOTE os object_key: os objetos no R2 NÃO
--    são apagados por este SQL e precisam ser removidos à parte (passo 4).
SELECT p.id, p.combined_score_id, p.status, p.object_key, p.created_at
FROM combined_score_photo_files p
LEFT JOIN combined_scores cs ON cs.id = p.combined_score_id
WHERE cs.id IS NULL
ORDER BY p.id;

-- 2) Conferência de segurança: nenhum deles pode ser foto original de compra. Esperado: 0.
SELECT COUNT(*) AS usados_por_compras
FROM purchases pu
JOIN combined_score_photo_files p ON p.object_key = pu.imagem_r2_key
LEFT JOIN combined_scores cs ON cs.id = p.combined_score_id
WHERE cs.id IS NULL;

-- 3) Apagar as linhas (em transação; só dê COMMIT se afetar exatamente 6).
START TRANSACTION;
DELETE p FROM combined_score_photo_files p
LEFT JOIN combined_scores cs ON cs.id = p.combined_score_id
WHERE cs.id IS NULL;                      -- esperado: 6 linhas afetadas
SELECT COUNT(*) AS orfaos_restantes FROM combined_score_photo_files p
LEFT JOIN combined_scores cs ON cs.id = p.combined_score_id
WHERE cs.id IS NULL;                      -- esperado: 0
-- COMMIT;  ou  ROLLBACK;

-- 4) Objetos no R2: apague cada object_key anotado no passo 1 (console do Cloudflare R2, rclone
--    ou wrangler). Faça só depois do COMMIT e só com as chaves listadas no passo 1.
