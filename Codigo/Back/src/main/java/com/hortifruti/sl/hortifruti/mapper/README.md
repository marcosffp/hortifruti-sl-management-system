# com.hortifruti.sl.hortifruti.mapper

Interfaces MapStruct (`componentModel = "spring"`) que convertem entre entidades JPA (`model`) e DTOs (`dto`); a implementação é gerada em tempo de compilação. O pacote raiz não tem classes: os mappers acompanham o domínio que os usa.

- `climate/` — `ProductMapper` (`ProductRequest` ↔ `ClimateProduct` ↔ `ProductResponse`; `toProductResponse` é `default`, manual).
- `finance/` — `TransactionMapper` (`Transaction` ↔ `TransactionRequest`/`TransactionResponse`, com dados do extrato; atualização parcial ignora `id`, `createdAt`, `updatedAt`, `hash`).
- `freight/` — `FreightConfigMapper` (`FreightConfig` → `FreightConfigDTO` e `updateEntityFromDTO`, ignorando `id`).
- `purchase/` — `ClientMapper`, `CombinedScoreMapper` (inclui `updateEntityFromRequest`; ignora `id`, `confirmedAt` e `totalValue` na escrita), `GroupedProductMapper`, `InvoiceProductMapper` e `PurchaseMapper`.
- `user/` — `UserMapper` (`UserRequest` → `User` → `UserResponse`).
