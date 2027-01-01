# com.hortifruti.sl.hortifruti.service.invoice.annulment

Anulação de NF-e de venda emitida com destinatário incorreto: emite uma NF-e de entrada que anula os efeitos da original, sem alterá-la.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `InvoiceAnnulmentService.java` | `@Service` | Emite a NF-e de entrada e grava o vínculo em `FiscalNoteAnnulment`. |
| `AnnulmentInvoicePayload.java` | `@Component` | Monta o payload da NF-e de entrada a partir da requisição da nota original. |
| `AnnulmentPoller.java` | `@Component` | Job assíncrono: consulta a Focus NFe até a Sefaz autorizar ou rejeitar; se estourar o tempo, segue `PROCESSING` e pode ser atualizada pela consulta manual. |
| `AnnulmentStatusUpdater.java` | `@Component` | Grava status, número/chave da nota de entrada e motivo de rejeição; usado pelo job e pela consulta manual. |
