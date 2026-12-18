# Etapa 2 — Fases 2.1-a e 2.1-b: relatório

Data: 2026-12-16 · Branch `backend-architecture-review` · **sem commit** (alterações na árvore de trabalho) · JDK 25.

## O que foi feito

Somente **movimentação de pacote e atualização de imports**. Nenhuma linha de lógica, anotação, transação ou configuração foi alterada.

### 2.1-a — utilitário e DTO que faziam `purchase` depender de `invoice`

| Classe | De | Para | Motivo |
|---|---|---|---|
| `PdfReportSupport` | `service.invoice.tax` | `util` | Desenho genérico de PDF, usado por `purchase` (tabela de preços) e pelos relatórios fiscais |
| `OpenInvoiceResponse` | `dto.invoice` | `dto.purchase` | É montado por `CombinedScoreService` (purchase); `invoice` já depende de `purchase` (direção legítima) |

### 2.1-b — storage deixa de depender dos domínios

| Classe | De | Para | Motivo |
|---|---|---|---|
| `BilletFileStorageService` | `service.storage` | `service.billet` | Só `billet` a usa |
| `CombinedScorePhotoFileStorageService` | `service.storage` | `service.purchase` | Só `CombinedScorePhotoService` a usa |
| `LegacyStorageMigrationService`, `LegacyStorageMigrationRunner` | `service.storage` | `service.migration` (novo) | Job pontual que toca `finance` e `invoice`; nada depende dele, logo não fecha ciclo |
| 3 testes `LegacyStorageMigration*Test` | `…service.storage` | `…service.migration` | Acompanham a classe testada |

`service.storage` ficou só com `R2StorageService` e `StorageKeyGenerator`.

**Arquivos:** 37 itens em `src` (27 em `main`, 10 em `test`, incluindo o novo `service/migration/README.md`); mais `docs/etapa-2/`. READMEs atualizados: `dto/invoice`, `dto/purchase`, `util`, `service/invoice/tax`, `service/storage`, `service/billet`, `service/purchase`. Foram removidos 7 imports redundantes de mesmo pacote nos arquivos afetados. Nenhum teste foi removido ou alterado em asserções; os de teste só tiveram `import`/`package` ajustados.

## Ordem exigida pelo seu roteiro

1. **Caracterização antes de mover:** suíte existente já cobre `BilletService`, `BilletCancel`, `TransactionBoundary…`, `CombinedScorePhoto…AfterCommit`, `InvoiceService…` (verde na linha de base: 468/0/0/3).
2. **Teste de migração legado antes de mover (D-E):** executado com MySQL 8.4 real em Docker — `LegacyStorageMigrationIntegrationTest`, `…ServiceTest`, `…RunnerTest`, `CombinedScoreStatusHistoryIntegrationTest`, `SchemaValidationTest`: **11 testes, 0 falhas**. Repetido **depois** da movimentação: **11 testes, 0 falhas**.
   - *Limitação:* o esquema foi criado pelo **Hibernate** (`schema.validate.mode=create`, 37 tabelas), **não** pela cadeia Flyway, porque a V23 não roda em banco vazio (não foi contornada nem alterada). O teste prova a migração contra tabelas representativas das entidades, não contra o esquema de produção.
3. Movimentação → 4. imports → 5. testes específicos → 6. `mvn -B test` completo → 7. ArchUnit (abaixo).

## Resultados

**Suíte completa:** `mvn -B test` → **468 testes, 0 falhas, 0 erros, 3 ignorados, BUILD SUCCESS** (idêntico à linha de base; os 3 ignorados são os mesmos e exigem `-Dschema.validate.url`, rodados à parte acima). Testes MySQL via Testcontainers (`ExternalOperationMysqlIntegrationTest`, `FailureRecoveryMysqlIntegrationTest`) rodaram e passaram.

**ArchUnit (687 classes):**

| Regra | Antes | Depois |
|---|---:|---:|
| ARCH-01 ciclos entre `service.<domínio>` | 3 | **3** |
| **ARCH-02 ciclos entre domínios** | 26 | **8** |
| ARCH-03 / 04 | 3 / 22 | 3 / 22 |
| ARCH-05 / 06 | 0 / 0 | 0 / 0 |
| ARCH-07 / 08 | 127 / 71 | 127 / 71 |
| **ARCH-09 purchase → invoice/billet** | 14 | **6** |
| **ARCH-10 storage → domínios** | 61 | **0** |
| ARCH-11 | 16 | 16 |
| ARCH-12 / 13 | 0 / 0 | 0 / 0 |

Nenhuma regra piorou. **Os 18 ciclos que passavam por `storage` foram eliminados**, como previsto no diagnóstico. Os 8 restantes são exatamente os previstos:

- `billet>purchase>billet`, `billet>purchase>invoice>billet`, `invoice>purchase>invoice` (ARCH-01/09) → causa: `CombinedScoreCancellationService` e `CombinedScoreHardDeleteService` → **fase 2.1-c** (aguardando sua aprovação);
- `purchase>realtime>purchase` → 2.1-d;
- `backup>googleauth`, `backup>scheduler>notification` (×2), `notification>scheduler` → 2.1-e.

ARCH-01 (3) e as 6 violações restantes de ARCH-09 só se resolvem com a 2.1-c, por isso não mudaram.

## O que **não** foi validado

- **A aplicação não foi iniciada.** Movi classes `@Service`/`@Component` (incluindo o `ApplicationRunner` da migração); a descoberta é por component scan a partir do pacote-base, que não mudou, e `ExternalOperationWiringTest` cobre a fiação dos beans de billet com o novo nome, mas **isso não prova a inicialização completa**. A estratégia de teste de contexto completo que você aprovou (Q-2) ainda **não foi implementada**; faço antes ou junto da 2.1-c, se aprovar.
- Flyway: não exercitado nesta fase (nenhuma migration foi tocada).
- Formatação (`spotless`) não executada; os imports novos foram ordenados à mão.
- Nenhuma mudança de contrato de API, de comportamento, de transação ou de integração externa.

## Riscos e pendências

| Item | Observação |
|---|---|
| `BilletFileStorageService` continua `@Transactional` com upload ao R2 dentro (comportamento pré-existente, fora do escopo) | Só mudou de pacote; sinalizado para quando houver trabalho de transações |
| `service.migration` é um pacote novo com 2 classes | Criado por ter responsabilidade única e nenhuma dependência de volta; a regra ArchUnit da 2.6 deve proibir dependências *para* ele |
| Esquema do teste de migração vem do Hibernate, não do Flyway | Ver limitação acima |
| `CombinedScoreHardDeleteService` ainda usa `BilletFile`/`BilletFileRepository` | Tratar na 2.1-c |

## Próximo passo sugerido

**2.1-c**: mover `CombinedScoreCancellationService` para `service.billing` e o endpoint de cancelamento para `controller.billing` (rota, método, resposta e autorização preservados, conforme D-C), com `CombinedScoreHardDeleteService`. Antes, se aprovar, implemento o teste de inicialização do contexto completo (Q-2). Aguardo sua aprovação.
