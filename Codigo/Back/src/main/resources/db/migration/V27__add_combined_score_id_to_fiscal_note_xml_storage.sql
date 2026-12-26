-- B-04/A-02: liga o XML fiscal ao agrupamento por id (antes só por texto: ref = invoice_ref).
-- Sem FK de propósito: o XML é documento fiscal e DEVE sobreviver à exclusão do agrupamento, e o
-- vínculo textual se perde quando clearInvoiceAfterRejection zera invoice_ref. Coluna nula = NF
-- avulsa/anulação ou ainda não ligada.
--
-- Guarda por existência da tabela (ver V18): num banco novo o Hibernate cria a tabela já com a coluna.

SET @dbname = DATABASE();

SET @stmt = (SELECT IF(
    (SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage') > 0
    AND (SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
     WHERE TABLE_SCHEMA = @dbname AND TABLE_NAME = 'fiscal_note_xml_storage'
       AND COLUMN_NAME = 'combined_score_id') = 0,
    'ALTER TABLE fiscal_note_xml_storage ADD COLUMN combined_score_id BIGINT NULL, ADD INDEX idx_fiscal_note_xml_storage_combined_score_id (combined_score_id)',
    'SELECT 1'));
PREPARE stmt FROM @stmt;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
