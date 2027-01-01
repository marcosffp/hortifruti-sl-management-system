# com.hortifruti.sl.hortifruti.mapper.purchase

Mappers do domínio de compras/vendas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ClientMapper.java` | `interface` (`@Mapper`) | `ClientRequest` ↔ `Client` ↔ `ClientResponse`, incluindo campos fiscais e a flag `onlyBillet`. |
| `CombinedScoreMapper.java` | `interface` (`@Mapper`) | `CombinedScoreRequest` ↔ `CombinedScore` ↔ `CombinedScoreResponse`; `updateEntityFromRequest` ignora `id`, `confirmedAt` e `totalValue`. |
| `GroupedProductMapper.java` | `interface` (`@Mapper`) | `GroupedProduct` → `GroupedProductResponse`. |
| `InvoiceProductMapper.java` | `interface` (`@Mapper`) | `InvoiceProduct` → `InvoiceProductResponse`, com `unitType`. |
| `PurchaseMapper.java` | classe abstrata (`@Mapper`) | `Purchase` → `PurchaseResponse` (data, total e última atualização). |
