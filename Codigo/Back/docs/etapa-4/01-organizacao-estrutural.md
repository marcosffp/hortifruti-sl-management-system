# Etapa 4 — 01. Organização estrutural (Fases 4.1 proposta e 4.2 execução)

## 1. Critério

Cada domínio do Hortifruti SL já tem o mesmo nome de subpacote em várias camadas (`controller.user`, `service.user`, `dto.user`, `exception.user`…). A proposta foi **completar essa simetria onde faltava** e **dividir `service/dto.purchase` pelos blocos de dependência reais** — não criar pastas novas, nem `common/shared/utils/core`.

Regra do projeto que limita a proposta: `DependencyCycleAnalysisTest` define "domínio" como o 2º segmento do pacote (`service.purchase.client` ainda é o domínio `purchase`) e trata **classes na raiz de uma camada como base compartilhada, fora do grafo**. Por isso: subpacotes dentro de um domínio existente são livres de ciclo; mover uma classe compartilhada da raiz para um domínio a **inclui** no grafo e pode fechar ciclo.

## 2. Executado (59 classes de produção, 20 testes)

| Origem | Destino | Classes |
|---|---|---|
| `model` | `model.user` | `RefreshToken`, `LoginAuditLog`, `LoginLockout` |
| `model` | `model.device` | `DispositivoVinculado` |
| `model` | `model.freight` | `FreightConfig` |
| `repository` | `repository.user` | `RefreshTokenRepository`, `LoginAuditLogRepository`, `LoginLockoutRepository` |
| `repository` | `repository.device` / `.freight` | `DispositivoVinculadoRepository` / `FreightConfigRepository` |
| `mapper` | `mapper.purchase` | `ClientMapper`, `CombinedScoreMapper`, `PurchaseMapper`, `GroupedProductMapper`, `InvoiceProductMapper` |
| `mapper` | `mapper.climate` | `ProductMapper` (só `service.climate.ProductService` o usa; em `mapper.product` fechava o ciclo `climate ↔ product`) |
| `mapper` | `mapper.freight` / `.finance` / `.user` | `FreightConfigMapper` / `TransactionMapper` / `UserMapper` |
| `service.notification` | `dto.notification` | `StorageAlertTestResult` (remove `dto → service`) |
| `service.cielo` | `dto.cielo` | `CieloErro` (remove `exception → service`) |
| `service.purchase` | `service.purchase.client` | `ClientService`, `ClienteMatchingService`, `ClientAddressParser`, `ClientBusinessRules` |
| `service.purchase` | `service.purchase.combinedscore` | `CombinedScoreService`, `…ClientChangeService`, `…RecalculationService`, `…PhotoService`, `…PhotoFileStorageService`, `…StatusHistoryRecorder`, `…GroupingRules`, `GroupedProductService`, `DueDateCalculator`, `BrazilianHolidays`, `PurchasePhotosPdfGenerator`, `PurchaseClientChangeService` |
| `service.purchase` | `service.purchase.nota` | `NotaUploadService`, `GeminiExtractionService`, `CapturaExtracaoAsyncService`, `CapturaNotaPendenteService`, `NotaConsistenciaChecker`, `ConversaoCaixaService`, `ProdutoMatchingService` |
| `dto.purchase` | `dto.purchase.combinedscore` | 8 DTOs de agrupamento/troca de cliente |
| `dto.purchase` | `dto.purchase.nota` | 7 DTOs de captura/extração de nota |

Os testes acompanharam as classes (mesmo pacote que o código testado, para preservar o acesso a membros de pacote): 12 em `service.purchase.{client,combinedscore,nota}` por prefixo de nome, +7 manuais (`GeminiTestSupport`, `CapturaNotaPendenteConfirmacaoR2Test`, 5 `CombinedScore*Test`), +`FreightConfigMapperPatchTest`.

**Resultado:** `service.purchase` 27 → 4; `dto.purchase` 26 → 11; `mapper` raiz 9 → 0; `model` raiz 10 → 5; `repository` raiz 6 → 1. Maior pacote folha agora: `model.purchase` (19).

## 3. Avaliado e deliberadamente NÃO movido

| Item | Motivo (evidência) |
|---|---|
| `User`, `Role`, `AuthenticatedUser`, `UserRepository` → `*.user` | **Tentado e revertido.** `DependencyCycleAnalysisTest` falhou: componente `[notification, purchase, realtime, user]` (`realtime → user` via `AuthenticatedUser`; `user → notification` via `LoginProtectionService`). São identidade compartilhada; ficam na raiz como base comum. Registrado em `model/README.md`. |
| `BackupException` → `exception.backup` | **Tentado e revertido.** É usada por `googleauth`, `notification` e `config`; em `exception.backup` ela criava aresta `notification → backup` e violava `GoogleBackupNotificationDependencyRulesTest` (7 violações) e o ciclo. É exceção compartilhada. |
| `FileStatus` | usada por `billet`, `invoice`, `purchase`: compartilhada. |
| `model.purchase` (19) / `repository.purchase` (15) | mesmo contexto JPA, associações entre as entidades; dividir só moveria arquivos. |
| `service.invoice` (18), `service.billet` (16), `service.cielo` (14) | fluxos coesos; já têm subpacotes onde há bloco separável (`tax`, `factory`, `annulment`). |
| `config` raiz (6) | `RequestIdFilter`, `JacksonConfig`, `SwaggerConfig`, `AsyncExecutorConfig`, `Base64File*` não têm relação entre si, mas são 1–2 classes por assunto; criar um subpacote por classe é o oposto de coesão. Segurança já tem `config.auth`. |
| `util` (7) | pacote técnico excluído do grafo; sem acoplamento problemático. |

## 4. Verificações pós-movimentação

- Atualizados: `package`, imports, FQNs em strings (o único JPQL com FQN, `PurchaseRepository` → `SELECT new …repository.purchase.<projeção>`, aponta para classe que **não** foi movida; nenhum `.properties`/`.xml`/recurso referencia pacote), imports que eram implícitos por estarem no mesmo pacote.
- Component scan: o escaneamento é pelo pacote raiz (`HortifrutiSlApplication`); não há `@EntityScan`, `@EnableJpaRepositories` nem `@ComponentScan` explícitos. MapStruct gera a implementação no pacote do mapper (`componentModel = "spring"`).
- Regras ArchUnit ajustadas por **intenção, não afrouxadas**: `PurchaseDomainRulesIndependenceTest` e `IntegrationBoundaryRulesTest` (Gemini) usavam `service.purchase` *exato*; passaram a `service.purchase..`, senão a regra deixaria de cobrir as classes movidas.
- `ApplicationStartupTest` (MySQL real, perfil `prod`): contexto sobe e as **145 rotas** batem com o golden `endpoints.txt` (arquivo não alterado).
- ARCH-02 = 0, ARCH-07 = 11, ARCH-08 = 71 (inalterados).
- READMEs de `service/purchase`, `dto/purchase`, `mapper`, `model`, `repository` receberam a nota de localização. Os demais READMEs não citam os caminhos movidos.

## 5. Estrutura final do que mudou

```text
service/purchase/        PurchaseService, PurchaseProcessingService, InvoiceProductService, ManualPurchaseRules   (4)
  client/                ClientService, ClienteMatchingService, ClientAddressParser, ClientBusinessRules          (4)
  combinedscore/         CombinedScore* (7), GroupedProductService, DueDateCalculator, BrazilianHolidays,
                         PurchasePhotosPdfGenerator, PurchaseClientChangeService                                  (12)
  nota/                  NotaUploadService, GeminiExtractionService, Captura*Service (2), NotaConsistenciaChecker,
                         ConversaoCaixaService, ProdutoMatchingService                                            (7)
  tabelapreco/           (inalterado, 8)
dto/purchase/            11 na raiz + client/ + combinedscore/ (8) + nota/ (7) + tabelapreco/
mapper/                  purchase/ climate/ freight/ finance/ user/
model/                   user/ (3) device/ freight/ + raiz: User, Role, AuthenticatedUser, FileStatus
repository/              user/ (3) device/ freight/ + raiz: UserRepository
```
