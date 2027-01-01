# com.hortifruti.sl.hortifruti.controller.operation

Operações externas e operações idempotentes.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `OperationController.java` | `@RestController` (`/api/operations`) | Registro do lote, consulta de status e cancelamento. Consultar e cancelar nunca reenviam nada; quem não é dono (nem gerente) recebe 404. |
| `ExternalOperationController.java` | `@RestController` (`/external-operations`) | Somente `MANAGER`: resumo, listagem, detalhe, `POST /{id}/reconcile` e `POST /{id}/resolve-not-executed` (encerramento manual com justificativa) das operações de NF-e/boleto. |
