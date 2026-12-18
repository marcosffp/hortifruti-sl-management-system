# com.hortifruti.sl.hortifruti.service.billing

Orquestração entre os domínios `purchase`, `invoice` e `billet`. Este pacote **depende** deles; nenhum deles depende dele (regra de dependência que evita ciclos de pacote).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CombinedScoreCancellationService.java` | `@Service` | Cancela um agrupamento em cascata: NF-e (Focus) → boleto (Sicoob) → registro local. Cada etapa externa roda na própria transação; **não** há `@Transactional` abrangente (o estado intermediário fica registrado, não revertido). Movido de `service.purchase` na Etapa 2.1-c. |
| `CombinedScoreHardDeleteService.java` | `@Service` | Exclusão local (`hardDeleteLocally`, transacional) ou cancelamento lógico (`cancelLogically`) do agrupamento, e detecção de "já teve documento". A limpeza de arquivos de boleto é feita por `BilletFileStorageService` (domínio `billet`). Movido de `service.purchase` na Etapa 2.1-c. |
