# com.hortifruti.sl.hortifruti.model.operation

Registro durável de operações com efeito em sistema externo (Etapa 1).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ExternalOperation.java` | `@Entity` (`external_operation`) | Uma linha por tentativa de emissão/cancelamento de NF-e (Focus NFe) ou emissão de boleto (Sicoob). Guarda a chave de correlação (`externalRef`: `ref` da NF ou `seuNumero` do boleto) **antes** da chamada HTTP, o estado, o número de tentativas de conciliação e o último erro. `@Version` protege contra duas conclusões concorrentes (requisição original × job de conciliação). Sem FK para `combined_scores` (padrão dos logs). |
| `ExternalOperationStatus.java` | `enum` | `STARTED`, `EXTERNAL_CONFIRMED`, `UNKNOWN` (abertos: bloqueiam nova operação do mesmo tipo/agrupamento) e `SUCCEEDED`, `FAILED` (encerrados). Diagrama de transições no Javadoc. Não altera `Status` do agrupamento. |
| `ExternalOperationType.java` | `enum` | `NFE_ISSUE`, `NFE_CANCEL`, `BILLET_ISSUE`. |
| `IdempotentOperation.java` | `@Entity` | Operação com efeito externo identificada por chave gerada pelo cliente (`operationKey`); criada por `INSERT ... ON DUPLICATE KEY`. |
| `IdempotentOperationItem.java` | `@Entity` | Destinatário/alvo da operação; transições por `UPDATE` condicional (compare-and-set). |
| `IdempotentOperationType.java` | `enum` | Tipo da operação (o que cada item representa). |
| `OperationItemStatus.java` | `enum` | `PENDING` → `PROCESSING` → `SUCCEEDED`/`FAILED` (falha confirmada) ou `UNKNOWN` (desfecho incerto). |
| `OperationState.java` | `enum` | Estado agregado, derivado dos itens a cada leitura (nunca gravado). |
| `OperationCounts.java` | `record` | Contagem de itens por estado. |
