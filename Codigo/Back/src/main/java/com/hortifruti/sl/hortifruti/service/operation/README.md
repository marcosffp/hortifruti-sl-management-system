# com.hortifruti.sl.hortifruti.service.operation

Infraestrutura da fronteira transacional T1 / HTTP / T2 (Etapa 1). **Nada aqui fala com sistema externo.**

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ExternalOperationService.java` | `@Service` | Único ponto de escrita de `ExternalOperation`. Cada método é uma transação curta; `begin` entra na transação do chamador (T1) para ser atômico com o lock `FOR UPDATE` do agrupamento. `markSucceeded` é idempotente. |
| `ExternalOperationReconciler.java` | interface | Contrato de conciliação por tipo: consultar o sistema externo pela chave de correlação e concluir a operação. Nunca repete a ação externa. Implementações: `InvoiceOperationReconcilers.IssueReconciler/CancelReconciler` (`service.invoice`) e `BilletIssueReconciler` (`service.billet`). |
| `ExternalOperationAdminService.java` | `@Service` | Consulta (lista filtrada, resumo), conciliação sob demanda e encerramento **manual** (só `STARTED`/`UNKNOWN`, com justificativa e auditoria). Exposto por `controller/operation/ExternalOperationController` (somente `MANAGER`). |
| `IdempotentOperationService.java` | `@Service` | Idempotência e estado de operações com efeito externo; cada método é uma transação curta e nunca fala com sistema externo. |
| `IdempotentOperationRecovery.java` | `@Component` | Na subida, itens `PROCESSING` além do prazo viram `UNKNOWN` (nunca são reenviados). |
| `OperatorAlertService.java` | `interface` | Porta de alerta ativo aos gestores (implementada por e-mail). |

## Sem conciliação automática

Não há job agendado que varra operações abertas (`ExternalOperationRecoveryJob` foi removido). Operações
que terminarem em `STARTED`, `UNKNOWN` ou `EXTERNAL_CONFIRMED` (queda do processo, timeout, resposta perdida,
falha ao registrar localmente) **permanecem abertas e bloqueiam nova operação do mesmo tipo no agrupamento
até verificação manual**: o gerente (`MANAGER`) usa a conciliação sob demanda (`reconcileNow`, só consulta o
sistema externo) ou o encerramento manual (`resolveAsNotExecuted`) pela API administrativa.
