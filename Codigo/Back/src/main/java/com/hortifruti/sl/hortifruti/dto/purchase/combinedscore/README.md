# com.hortifruti.sl.hortifruti.dto.purchase.combinedscore

DTOs do agrupamento de vendas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CombinedScoreRequest.java` | `record` | Criação do agrupamento. |
| `CombinedScoreResponse.java` | `record` | Agrupamento completo. |
| `CombinedScoreSummaryResponse.java` | `record` | Resumo para listagens. |
| `RecalculateCombinedScoreResponse.java` | `record` | Compras incluídas/removidas no recálculo. |
| `ChangeCombinedScoreClientRequest.java` | `record` | Novo cliente do agrupamento. |
| `ChangeCombinedScoreClientResponse.java` | `record` | Itens reprecificados pela tabela do novo cliente. |
| `ChangePurchaseClientRequest.java` | `record` | Novo cliente da compra avulsa. |
| `ChangePurchaseClientResponse.java` | `record` | Resultado da troca (itens reprecificados, se o novo cliente tem tabela). |
