# Etapa 2 — Fase 2.2: separação entre aplicação, domínio e infraestrutura

Data: 2026-12-16 · branch `backend-architecture-review` · HEAD `0a5a177f` (inicial = final; **sem commit nem PR**) · JDK 25 · Docker disponível.

## A. Diagnóstico

### Situação inicial
Medida no início desta fase: 548 testes / 0 falhas / 3 ignorados; ARCH-03/04/07/08/11 = 3/22/127/71/16; ARCH-01/09/10/12/13 = 0; nenhum ciclo entre domínios. O modelo (`model.*`) já não depende de infraestrutura (ARCH-05/06 = 0); as únicas importações de Spring no modelo são legítimas (`User` → `UserDetails`; `CombinedScore` → `AbstractAggregateRoot` para eventos de domínio).

### Serviços analisados e classificação

Critério: separar só onde há responsabilidades **independentes** com benefício concreto; tamanho isolado não conta.

| Serviço | Responsabilidades atuais | Problema identificado | Separação proposta | Risco | Decisão |
|---|---|---|---|---|---|
| `PurchaseService` (394) | casos de uso de compra (manual, duplicar, excluir…), orquestração JPA | **regras de validação e total duplicadas** em `createManualPurchase` e `addInvoiceProduct` (mesma validação de item; soma preço×qtd em 3 lugares) | regras puras `ManualPurchaseRules` | baixo (mensagens/ordem cobertas por teste) | **ALTA — feito** |
| `CombinedScoreService` (543) | criação/consulta/ciclo de vida do agrupamento; fachada usada por invoice/billet | em `createCombinedScore` as regras (período, elegibilidade das compras, total) estão misturadas à consulta/persistência; soma do total duplicada em `recalculateTotal` | regras puras `CombinedScoreGroupingRules`; o service segue orquestrando | baixo (a criação já tinha 7 testes de mensagens/ordem/total) | **ALTA — feito** |
| `CombinedScorePhotoService` | PDF de fotos: geração pós-commit, armazenamento, **e monta o `ResponseEntity`/headers HTTP** do download | camada de aplicação construindo resposta web (ARCH-07) e decidindo `Content-Disposition` | service devolve `StoredPhotosPdf(content, fileName)`; controller monta os headers | baixo (headers fixados byte a byte) | **ALTA — feito** |
| `CombinedScoreCancellationService` / `HardDeleteService` | orquestração NF→boleto→local / exclusão local | já separados na 2.1-c (orquestração × exclusão; limpeza de boleto no domínio `billet`) | — | — | **Não alterar** (resolvido) |
| `BilletService` (543) | orquestra emissão/baixa/consulta de boleto; **T1/HTTP/T2**; devolve `ResponseEntity` | mistura legítima de fluxo crítico; o `ResponseEntity` é parte da API do service (ARCH-07, decisão D-F) | — | **alto** (fluxo financeiro validado na Etapa 1) | **Não alterar** — D-F + fronteira transacional protegida |
| `IssueInvoice`, `InvoiceCancelService`, `InvoiceQuery`, `DanfeXmlService`, `FiscalNoteXml*` | emissão/cancelamento/consulta de NF-e com o cliente Focus | acoplamento ao cliente HTTP/respostas da Focus | isolamento de integração | **alto** | **Não alterar** — pertence à 2.3 |
| `InvoiceService` | fachada por delegação 1:1 | nenhum problema real | — | — | **Não alterar** |
| `CapturaExtracaoAsyncService` | extração assíncrona + notificação realtime | fronteira com realtime já resolvida na 2.1-d | — | — | **Não alterar** |
| `PurchaseService.buscarImagem`, `CapturaNotaPendenteService` | regra + R2 | download do R2 dentro de `@Transactional(readOnly = true)` (rede dentro de transação) | tirar a rede da transação | médio (altera fronteira transacional) | **Não alterar** — pré-existente; fora do que a 2.2 autoriza (§9) — registrado em F |
| `CieloConsultaService` (310, 6 repositórios, 1 método grande) | consulta + cálculo do painel de recebimentos | método único de ~240 linhas misturando consultas e agregações | extrair cálculo | médio (4 testes; sem rede/R2) | **Média — adiado** (folha, sem violação arquitetural; benefício só de legibilidade) |
| `GeminiExtractionService` (737) | prompt + chamada HTTP à API Gemini + parsing | integração externa dentro do service | adaptador de integração | médio | **Não alterar** — pertence à 2.3 |
| `ExternalOperationAdminService` | casos de uso admin | lança `ResponseStatusException` com `HttpStatus` (5 ocorrências ARCH-07) | exceções de domínio + handler | médio (contrato validado por `ExternalOperationControllerWebTest`) | **Média — adiado** (contrato recém-validado) |
| `WhatsAppService`, `BB*/Sicoob*StatementService`, `OpenWeather` | clientes/integrações | ARCH-07/08 | `integration.*` | — | **Não alterar** — 2.3 |
| `LoginProtectionService`, `DispositivoVinculadoService` (em `config`) | serviços em `config` | ARCH-11 | mover | — | **Não alterar** — 2.5 |
| `TabelaPrecoClienteController` | repository no controller | ARCH-03 | service + DTO | — | **Não alterar** — 2.4 |

### Principais achados
1. Havia regra de negócio **duplicada** (validação de item e soma de total) em `PurchaseService` — o problema real mais claro de "regra misturada com persistência".
2. Um service de aplicação montava resposta HTTP (headers de download).
3. O restante do ARCH-07/08 (≈119 + 71) é integração externa (2.3) ou fluxo financeiro protegido.
4. Pré-existente: R2 dentro de transação de leitura em `PurchaseService.buscarImagem`.

## B. Implementação

| Mudança | Antes → Depois | Justificativa |
|---|---|---|
| **Novo** `service/purchase/ManualPurchaseRules` (pacote-privado, `final`, sem Spring) | validação de item, total e total positivo estavam copiadas em `PurchaseService.createManualPurchase`/`addInvoiceProduct`/`recalculateTotal` → 4 métodos estáticos usados pelos 3 pontos | elimina a duplicação; regra testável sem mocks |
| **Novo** `service/purchase/CombinedScoreGroupingRules` (idem) | período válido, ao menos uma compra, nenhuma já agrupada, total → chamadas no mesmo ponto e mesma ordem dentro de `createCombinedScore`; total reutilizado em `recalculateTotal` | o service coordena (consulta, persistência, transação); a regra fica isolada |
| `CombinedScorePhotoService.getStoredPhotosPdf` | `ResponseEntity<byte[]>` → `StoredPhotosPdf(byte[] content, String fileName)` (record aninhado); sem import de `org.springframework.http` | camada de aplicação não monta HTTP |
| `CombinedScoreController.downloadPhotosPdf` | repassava o `ResponseEntity` → monta `HttpHeaders` (`application/pdf`, `Content-Disposition: form-data; name="attachment"; filename="…"`) e o corpo | mesmo resultado HTTP, na camada web |
| **Novo (teste)** `PurchaseDomainRulesIndependenceTest` | — | regra ArchUnit executável: classes `*Rules` de `service.purchase` não dependem de Spring, JPA, repository, controller, config nem storage (`allowEmptyShould(false)`: falha se não houver classe a verificar) |

Dependências antes → depois: `PurchaseService` e `CombinedScoreService` mantêm as mesmas dependências de repositório (orquestração/persistência não mudou); ganham uma dependência estática em classes de regra sem dependências. `CombinedScorePhotoService` perdeu a dependência de `org.springframework.http`.
Não criei interfaces nem serviços "de repasse"; **nenhum arquivo foi movido** de pacote nesta fase.

## C. Testes

**Caracterização escritos e executados ANTES de mudar o código** (20 testes, todos verdes contra o código antigo; depois da refatoração permaneceram verdes sem alterar asserções, exceto o download do PDF, cuja API mudou):
- `PurchaseServiceManualRulesCharacterizationTest` (13): itens obrigatórios (antes de consultar o cliente), cliente inexistente, quantidade/preço (nulo, zero, negativo, preço zero aceito), **ordem** das checagens (item antes do catálogo; quantidade antes do preço), produto fora do catálogo, item inválido no meio não salva nada, total zero, total = Σ preço×qtd, `addInvoiceProduct` (mesmas regras e ordem; persiste com o preço informado; recálculo do total), `recalculateTotal`.
- `CombinedScoreRecalculateTotalCharacterizationTest` (3): soma, vazio→0, inexistente.
- `CombinedScorePhotoServiceDownloadTest` (4): bytes e nome do arquivo (acentos/primeiro nome/fallback por id), geração sob demanda e propagação do erro. Os valores exatos dos **headers** foram capturados antes e passaram a ser verificados em `CombinedScorePhotosPdfEndpointTest` (1) com as mesmas strings.
- A criação de agrupamento já tinha cobertura (`CombinedScoreCharacterizationTest`: período invertido, sem compras, já agrupadas, falha de vínculo, total 42,50, vencimento).
**Novos após a extração:** `ManualPurchaseRulesTest` (5) e `CombinedScoreGroupingRulesTest` (4), puros, sem mocks.

| Execução | Resultado |
|---|---|
| Testes dos componentes alterados (91) | verdes antes e depois |
| **`mvn -B test`** (JDK 25) | **579 testes** (548 + 31), **0 falhas, 0 erros, 3 ignorados** (os mesmos: exigem `-Dschema.validate.url`) |
| Testes de transação/recuperação (MySQL real: `ExternalOperationMysqlIntegrationTest` 7, `FailureRecoveryMysqlIntegrationTest` 9, `TransactionBoundaryCharacterizationTest`, reconciliadores) | verdes |
| `ApplicationStartupTest` | **4 verdes**: MySQL 8.4, esquema de produção V27 + Flyway real V28–V38 (11 migrations), Hibernate `validate`, **145 rotas idênticas** ao contrato congelado, beans fiados |
| Matriz de autorização | 36 verdes |
| **Spotless** | `spotless:apply` **apenas** nos 63 arquivos tocados pela Etapa 2 que já estavam em conformidade em `HEAD` ou são novos; `spotless:check` nesse conjunto: **BUILD SUCCESS**. **19 arquivos tocados** já estavam fora do padrão em `HEAD` (p.ex. `BilletService`, `CombinedScoreService`, `InvoiceService`, `LegacyStorageMigration*`, vários testes); **não foram formatados** para não gerar diff alheio. O `spotless:check` global do repositório **já falhava antes** (ex.: `RefreshTokenServiceCharacterizationTest`, nunca tocado). Observação: o plugin mostra só o 1º arquivo em violação, por isso usei um worktree em `HEAD` para medir |

## D. Arquitetura

| Regra | Antes | Depois |
|---|---:|---:|
| ARCH-01 / 02* / 09 / 10 / 12 / 13 | 0 | 0 |
| ARCH-03 / 04 / 08 / 11 | 3 / 22 / 71 / 16 | iguais |
| **ARCH-07** (service → `org.springframework.http`) | 127 | **119** (−8: `CombinedScorePhotoService`) |

\* ARCH-02 (contagem global) não é prova; ver abaixo.
- Ciclos entre domínios: **nenhum**. Verificação independente (SCC sobre o grafo de imports de 24 domínios), **reexecutada ao fim desta fase: nenhum ciclo**; regras executáveis anteriores todas verdes (`RealtimeIndependenceTest`, `GoogleBackupNotificationDependencyRulesTest`) + a nova `PurchaseDomainRulesIndependenceTest`.
- Dependências legítimas que permanecem: serviços de aplicação dependem de repositórios (padrão atual do projeto, camadas por pacote); `PurchaseService`/`CombinedScoreService` de `R2StorageService`/`GroupedProductService`.
- Pendentes: ARCH-03/04 (2.4), ARCH-07 restante e ARCH-08 (2.3, e D-F para boleto), ARCH-11 (2.5).

## E. Compatibilidade

| Item | Situação |
|---|---|
| Rotas | 145, idênticas (contrato congelado no `ApplicationStartupTest`) |
| JSON / DTOs | inalterados (nenhum DTO tocado; download PDF com os mesmos headers e bytes) |
| Regras comerciais | inalteradas: mensagens, **ordem das checagens** e totais fixados por teste |
| Transações | `@Transactional` não adicionado, removido nem movido; as classes de regra não têm anotações; fronteiras T1/HTTP/T2, `REQUIRES_NEW`, `noRollbackFor`, pós-commit: **não tocados** (nenhuma classe fiscal/financeira/de storage alterada); ARCH-12/13 = 0 |
| Integrações externas | Focus/Sicoob/R2/Gemini: nenhuma linha alterada |
| Persistência | nenhuma query, entidade, relacionamento, migration ou estratégia de carga alterada |
| Arquivos/armazenamento | o PDF de fotos continua sendo lido do mesmo lugar; geração pós-commit e sob demanda inalteradas |
| Recuperação de falhas | `ExternalOperationRecoveryJob` e reconciliadores intactos (testes MySQL verdes) |

## F. Pendências e riscos

| Item | Motivo do adiamento |
|---|---|
| `BilletService`/`BilletIssue`/`BilletCancel`/`BilletQuery` (ARCH-07, fluxo T1/HTTP/T2) | D-F: fluxo financeiro validado; sem benefício que compense o risco |
| `IssueInvoice`, `InvoiceCancelService`, `InvoiceQuery`, `DanfeXmlService`, `FiscalNoteXml*`, `GeminiExtractionService`, `WhatsAppService`, extratos BB/Sicoob | integração/isolamento → **2.3** |
| `TabelaPrecoClienteController` e uso de `User` | **2.4** |
| `LoginProtectionService`, `DispositivoVinculadoService`, WebSocket em `config` | **2.5** |
| Regras ArchUnit consolidadas e substituição da contagem de ciclos | **2.6** |
| **R2 dentro de `@Transactional(readOnly = true)`** em `PurchaseService.buscarImagem` (e `CapturaNotaPendenteService`) — rede durante transação | pré-existente (não é regressão); a 2.2 proíbe mexer em transações sem necessidade comprovada; recomendo tratar junto com a 2.3/2.5 ou fase de transações |
| `CieloConsultaService.consultar` (método de ~240 linhas) | candidato de legibilidade; folha sem violação; adiado por custo/benefício |
| `ExternalOperationAdminService` (`ResponseStatusException`/`HttpStatus`) | exige tocar o contrato de erros recém-validado; reavaliar na 2.3/2.6 |
| `spotless` global já falhava em `HEAD` e 19 arquivos tocados estão fora do padrão em `HEAD` | formatar tudo exige um commit de formatação dedicado, fora do escopo |
| As regras `*Rules` são pacote-privadas: só `service.purchase` as usa | intencional; se outro módulo precisar, tornar públicas conscientemente |

## G. Estado do repositório
- Branch `backend-architecture-review`; HEAD inicial = final = `0a5a177f` (nenhum commit, nenhum PR). Alterações da Etapa 2 inteira na árvore de trabalho (98 entradas em `git status`, entre `src/` e `docs/etapa-2/`).
- Desta fase: **criados** `ManualPurchaseRules`, `CombinedScoreGroupingRules` e 8 arquivos de teste; **alterados** `PurchaseService`, `CombinedScoreService`, `CombinedScorePhotoService`, `CombinedScoreController`; formatação (spotless) aplicada só aos arquivos citados em C. Nenhum arquivo removido ou movido.
- Nenhuma alteração não relacionada foi introduzida; o único efeito colateral foi reformatar (spotless) arquivos que já eram da Etapa 2 e estavam em conformidade em `HEAD`.
- Fase 2.3 **não iniciada**; aguardando aprovação.
