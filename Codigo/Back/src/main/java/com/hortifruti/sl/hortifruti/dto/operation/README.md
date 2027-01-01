# com.hortifruti.sl.hortifruti.dto.operation

DTOs das operações idempotentes e externas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `RegisterOperationRequest.java` | `record` | Registra o lote antes do primeiro envio; cada destinatário nasce `PENDING`. Repetir devolve o estado atual. |
| `OperationStatusResponse.java` | `record` | Estado real de uma operação (derivado dos itens a cada consulta). |
| `OperationItemResponse.java` | `record` | Situação de um destinatário/alvo. |
| `ExternalOperationResponse.java` | `record` | Operação externa (NF-e/boleto) para a tela de gestão. |
| `ResolveOperationRequest.java` | `record` | Justificativa obrigatória (mín. 10 caracteres) para encerrar manualmente. |
