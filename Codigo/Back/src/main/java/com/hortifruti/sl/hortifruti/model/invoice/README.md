# com.hortifruti.sl.hortifruti.model.invoice

Entidade referente ao armazenamento de notas fiscais emitidas via Focus NFe.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FiscalNoteXmlStorage.java` | `@Entity` (`fiscal_note_xml_storage`) | Armazena os metadados e o conteúdo (XML/DANFE) de uma nota fiscal emitida. Guarda `ref` (referência única na Focus NFe), `nfNumber`, `clientName`, `totalValue`, `issuedAt`, `status` (`@Enumerated` de `model.FileStatus`, default `ACTIVE`) e `cancelledAt`. `xmlContent` (`@Lob`, `LONGTEXT`) é legado; registros novos usam `objectKey`/`danfeObjectKey` (Cloudflare R2). |
| `FiscalNoteAnnulment.java` | `@Entity` | Vínculo entre a NF-e de venda e a NF-e de entrada emitida para anulá-la. |
| `AnnulmentStatus.java` | `enum` | Situação da NF-e de anulação na Sefaz. |
