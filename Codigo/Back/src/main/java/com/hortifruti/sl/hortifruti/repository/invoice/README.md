# com.hortifruti.sl.hortifruti.repository.invoice

Repositório do armazenamento local de XML das notas fiscais eletrônicas emitidas via Focus NFe.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `FiscalNoteXmlStorageRepository.java` | `JpaRepository<FiscalNoteXmlStorage, Long>` | Entidade `FiscalNoteXmlStorage`. `findByRef(String)` busca o XML armazenado pela referência da NF-e; `findByIssuedAtBetweenOrderByIssuedAtDesc(LocalDate, LocalDate)` lista todos os XMLs do período, inclusive cancelados (exportação fiscal); `findByIssuedAtBetweenAndStatusOrderByIssuedAtDesc(LocalDate, LocalDate, FileStatus)` lista XMLs emitidos num período filtrando por status (ex.: só `ACTIVE`, excluindo NFs canceladas), mais recentes primeiro. |
| `FiscalNoteAnnulmentRepository.java` | `JpaRepository` | Acesso às anulações de NF-e. |
