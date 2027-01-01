# com.hortifruti.sl.hortifruti.repository.operation

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ExternalOperationRepository.java` | `JpaRepository<ExternalOperation, Long>` | Busca de operação aberta por agrupamento+tipo (bloqueio de duplicidade) e de operações abertas sem atividade desde um instante (candidatas à conciliação). |
| `IdempotentOperationRepository.java` | `JpaRepository` | Operações idempotentes (inserção com `ON DUPLICATE KEY`, leituras por chave). |
| `IdempotentOperationItemRepository.java` | `JpaRepository` | Itens, com `UPDATE` condicional ao estado atual. |
