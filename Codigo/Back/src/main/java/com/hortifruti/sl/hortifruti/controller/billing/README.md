# com.hortifruti.sl.hortifruti.controller.billing

Endpoints que acionam orquestrações entre `purchase`, `invoice` e `billet`.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CombinedScoreCancellationController.java` | `@RestController` (`/combined-scores`) | `DELETE /combined-scores/{id}`: cancela o agrupamento (NF-e → boleto → registro local) via `CombinedScoreCancellationService`. Mesma rota, método, resposta e autorização de antes da Etapa 2.1-c; só saiu de `CombinedScoreController` para que `controller.purchase` não dependa da orquestração. |
