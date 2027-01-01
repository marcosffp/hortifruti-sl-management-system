# com.hortifruti.sl.hortifruti.exception.operation

Exceções das operações idempotentes e externas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `OperationException.java` | `RuntimeException` | Carrega um `code` de máquina (o frontend decide por ele) e, quando existe, o estado da operação original. |
| `ExternalOperationAdminException.java` | `RuntimeException` | Erro na gestão manual de operações externas. |
