# com.hortifruti.sl.hortifruti.service.purchase.combinedscore

Agrupamento de vendas (`CombinedScore`) e o que gira em torno dele.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CombinedScoreService.java` | `@Service` | Criação (inclusive "somente boleto"), confirmação/cancelamento de pagamento, listagens e `findByIdForUpdate` (lock pessimista contra boleto/NF duplicados). |
| `CombinedScoreGroupingRules.java` | classe utilitária | Regras puras da criação: período válido, compras elegíveis e total. |
| `CombinedScoreRecalculationService.java` | `@Service` | Recalcula o agrupamento refazendo a busca do período; registra `CombinedScoreRecalculationLog`. |
| `CombinedScoreClientChangeService.java` | `@Service` | Troca o cliente do agrupamento (e das compras ligadas) enquanto nunca teve boleto nem NF; reaplica a tabela de preços do novo cliente. |
| `PurchaseClientChangeService.java` | `@Service` | Troca o cliente de uma compra avulsa (sem agrupamento). |
| `CombinedScoreStatusHistoryRecorder.java` | `@Component` | Grava `CombinedScoreStatusHistory` ao receber o evento `CombinedScoreStatusChanged`. |
| `GroupedProductService.java` | `@Service` | Agrupa produtos das compras por código+nome (preço fixo ou média ponderada). |
| `CombinedScorePhotoService.java` | `@Service` | Gera e serve o PDF com as fotos de comprovante das compras do agrupamento. |
| `CombinedScorePhotoFileStorageService.java` | `@Service` | Guarda o PDF de fotos no R2 (mesmo padrão do arquivo de boleto). |
| `PurchasePhotosPdfGenerator.java` | `@Component` | Junta as fotos em um PDF (uma por página A4). |
| `DueDateCalculator.java` | classe utilitária | Calcula o vencimento por regras do cliente (`ClientBusinessRules`), evitando dias não úteis. |
| `BrazilianHolidays.java` | classe utilitária | Feriados nacionais fixos e móveis (a partir da Páscoa). |
