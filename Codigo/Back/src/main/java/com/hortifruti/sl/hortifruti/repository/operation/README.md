# com.hortifruti.sl.hortifruti.repository.operation

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ExternalOperationRepository.java` | `JpaRepository<ExternalOperation, Long>` | Busca de operação aberta por agrupamento+tipo (bloqueio de duplicidade) e de operações abertas sem atividade desde um instante (candidatas à conciliação). |
