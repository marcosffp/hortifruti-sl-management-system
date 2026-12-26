# Etapa 2 — Fase 2.0: Diagnóstico atualizado e planejamento

| Item | Valor |
|---|---|
| Data | 2026-12-16 |
| Branch / HEAD | `backend-architecture-review` / `0a5a177f` (árvore limpa) |
| Escopo | `Codigo/Back` (Java 25, Spring Boot 4.1.0, Maven) |
| Código de produção alterado | **Nenhum.** Este documento é o único arquivo criado |
| JDK usado | 25 (`/opt/homebrew/opt/openjdk@25`); com JDK 27 a compilação continua quebrando (Lombok) |

> **Rótulos.** *Medido* = executado agora. *Lido* = visto no código, não executado. *Hipótese* = inferência a validar.
> A análise de dependências por `import` (seção 4) é um **script próprio de leitura**, complementar ao ArchUnit; as contagens de ciclos vêm do ArchUnit.

---

## 1. Resumo executivo

1. **A linha de base se confirma.** `mvn -B test`: **468 testes, 0 falhas, 0 erros, 3 ignorados, BUILD SUCCESS** (inclui os 2 testes com MySQL real, que rodaram porque há Docker). ArchUnit: **todas as 13 regras com exatamente os mesmos números da Etapa 1** (687 classes). Nada foi resolvido sozinho e nada piorou desde o fim da Etapa 1.
2. **ARCH-12 e ARCH-13 estão em 0** e são regressões a proteger, não a corrigir.
3. **O número 26 de ARCH-02 é enganoso: ele vem de poucas arestas.** Enumerei os 26 ciclos: **18 passam por `storage`**, 3 só por `purchase↔invoice/billet`, 1 por `purchase↔realtime` e 4 por `backup/googleauth/notification/scheduler`. Cortar **cerca de 8 arestas de dependência** em ~12 classes elimina os 26 (seção 5). Isto muda a prioridade em relação ao roteiro original: o maior retorno está em `storage` (ARCH-10), não em `purchase↔invoice`.
4. **ARCH-04 (22) é quase todo ruído legítimo.** 21 das 22 ocorrências são `model.User` (o principal autenticado, usado para `getId()`/`getUsername()`). Há **uma** violação real: `TabelaPrecoClienteController` expõe a entidade `TabelaPrecoCliente` na resposta JSON e chama o repository direto (é também a totalidade de ARCH-03).
5. **O código não está organizado por módulo, e sim por camada** (`controller/ service/ repository/ model/ dto/ config/`, com sub-pacote de domínio dentro de cada). A estrutura-alvo do prompt (`purchase/{application,domain,infrastructure,web}`) exigiria mover **~540 arquivos**. **Recomendo não fazer isso** (seção 7, decisão D-A): o ganho vem de cortar arestas e proteger com ArchUnit; mover pacotes em massa é a refatoração "grande e difícil de revisar" que o próprio prompt proíbe.
6. **ARCH-07/08 são os itens mais caros e de menor valor imediato.** Os clientes externos devolvem `String`/`JsonNode`/`ResponseEntity` crus e os services interpretam o JSON e os status HTTP. Criar portas com resultados tipados significaria mexer na lógica de interpretação das respostas da Focus/Sicoob — exatamente o código fiscal/financeiro que o prompt manda preservar. Proponho resolver ARCH-08 **movendo** os clientes para um pacote `integration` e só avaliar portas depois (seção 7, D-B).

**O que eu não verifiquei:** não subi a aplicação inteira (não há teste `@SpringBootTest`; ver seção 9) e o Flyway só foi exercitado pelo teste MySQL da V38, não pela cadeia completa de migrations.

---

## 2. Estado de testes e ArchUnit (medido)

### 2.1 Suíte

| Métrica | Etapa 0 | Etapa 1 (fim) | **Agora** |
|---|---:|---:|---:|
| Testes executados | 314 | 468 | **468** |
| Falhas / erros | 0 / 0 | 0 / 0 | **0 / 0** |
| Ignorados | 3 | 3 | **3** |
| Testes MySQL real (Docker) | — | rodaram | **rodaram** (`ExternalOperationMysqlIntegrationTest` 7 testes, `FailureRecoveryMysqlIntegrationTest` 9) |
| Arquivos `.java` main / test | 517 / 31 | — | **538 / 62** |

Os 3 ignorados continuam sendo `SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest` e `CombinedScoreStatusHistoryIntegrationTest` (exigem `-Dschema.validate.url`). **Ou seja: o teste de migração do storage legado nunca roda na suíte padrão** — relevante porque `LegacyStorageMigrationService` é candidato a movimentação (seção 5).

### 2.2 ArchUnit (687 classes)

| Regra | Etapa 0 | Etapa 1 | **Agora** | Situação |
|---|---:|---:|---:|---|
| ARCH-01 ciclos entre `service.<domínio>` | 3 | 3 | **3** | Permanece |
| ARCH-02 ciclos entre domínios (todas as camadas) | 26 | 26 | **26** | Permanece |
| ARCH-03 controller → repository | 3 | 3 | **3** | Permanece (1 classe, 3 pontos de acesso) |
| ARCH-04 controller → `@Entity` | 22 | 22 | **22** | Permanece (21 são `User`) |
| ARCH-05 model → infra | 0 | 0 | **0** | OK |
| ARCH-06 model → web/http | 0 | 0 | **0** | OK |
| ARCH-07 service → `org.springframework.http` | 127 | 127 | **127** | Permanece (20 arquivos) |
| ARCH-08 service → clientes em `config` | 71 | 71 | **71** | Permanece |
| ARCH-09 purchase → invoice/billet | 14 | 14 | **14** | Permanece |
| ARCH-10 storage → model/repository de domínio | 61 | 61 | **61** | Permanece (3 classes) |
| ARCH-11 config → service | 16 | 16 | **16** | Permanece (4 classes) |
| ARCH-12 `@Transactional` → HTTP direto | 2 | 0 | **0** | Resolvido na Etapa 1 |
| ARCH-13 jakarta × Spring | 6 | 0 | **0** | Resolvido na Etapa 1 |

**Resolvido desde a Etapa 0:** ARCH-12 e ARCH-13. **Todo o resto permanece idêntico.** O ArchUnit continua em modo diagnóstico (`-Darchunit.enforce` desligado) — nada impede hoje a introdução de novas violações.

---

## 3. Estrutura atual

| Camada | Arquivos | Observação |
|---|---:|---|
| `service` | 194 | 18 subpacotes de domínio |
| `dto` | 117 | |
| `model` | 62 | entidades + enums |
| `exception` | 40 | + `GlobalExceptionHandler` (273 linhas) |
| `config` | 43 | **mistura configuração com clientes HTTP, filtros de segurança e serviços** |
| `repository` | 39 | |
| `controller` | 27 | |
| `mapper`/`util`/`tools` | 9/5/1 | |

Tamanho dos domínios em `service`: purchase 28, invoice 22, cielo 15, billet 14, finance 8, googleauth 8, backup 7, notification 7, storage 7, operation 6, climate 4, freight 4, scheduler 3, dashboard 2, product 2, realtime 2, user 2, chatbot 1.

### Classes que concentram responsabilidade (por tamanho; **não** é, por si só, defeito de arquitetura)

`GeminiExtractionService` 737, `CombinedScoreService` 543, `BilletService` 543, `CieloProcessador` 526, `CieloArquivoParser` 513, `UserInitializer` (em `config`!) 416, `PurchaseService` 394, `IssueInvoice` 349, `InvoiceQuery` 344, `FiscalNoteXmlStorageStore` 313. Destaques para esta etapa:

- **`CombinedScoreService` (543)** é o nó central: 17 de seus usos vêm de `invoice`/`billet`. Não será dividido na Etapa 2 (seria refatoração funcional).
- **`BilletService` (543)** e `BilletIssue/Cancel/Query` devolvem `ResponseEntity` como parte da API do service (ARCH-07).
- **`UserInitializer` (416)** está em `config` e apaga/repopula catálogo (AUD-007); não é ARCH-11, mas é "config com responsabilidade de negócio" (fase 2.5).

---

## 4. Dependências entre domínios (medido por `import`)

Arestas **entre os pacotes de domínio em `service`** (n = classes de origem; só direções ≠ mesma pasta):

| Origem → Destino | Classes | Natureza |
|---|---:|---|
| `invoice → purchase` | 18 | **Legítima** (NF depende de `CombinedScore`/`Client`) |
| `billet → purchase` | 8 | **Legítima** |
| `invoice/billet → operation` | 5 / 6 | **Legítima** (registro de operações externas) |
| `invoice → billet` | 1 | `IssueInvoiceWithBilletService` (saga NF+boleto). Orquestração, direção única |
| **`purchase → invoice`** | 4 | **Indevida** (fecha ciclo) |
| **`purchase → billet`** | 1 | **Indevida** (fecha ciclo) |
| **`purchase → realtime`** / `realtime → purchase` | 1 / 1 | **Indevida** (ciclo de 2) |
| `purchase/invoice/billet/finance → storage` | 7/2/3/5 | Legítima (uso de R2) |
| **`storage → billet/purchase/finance/invoice`** | 1+1+1+1 | **Indevida** (storage é infra; fecha 18 ciclos) |
| `finance → invoice` | 1 | `MacroExportService → ReportTaxService` (ver 2.5) |
| `scheduler → notification` / `notification(controller) → scheduler` | 1 / 1 | **Indevida** (ciclo de 2) |
| `backup → scheduler`, `backup → googleauth` | 1, 3 | `backup→googleauth` legítima |
| **`googleauth → backup`** | 4 | **Indevida**: só por `BackupException` |
| `notification → backup` | 1 | `GmailApiEmailSender` usa `BackupException` |

Domínios **sem** dependência indevida (folhas): `cielo`, `climate`, `freight`, `product`, `chatbot`, `dashboard`, `user`. Não serão tocados.

---

## 5. Ciclos: origem real e custo de eliminação

### 5.1 Os 26 ciclos de ARCH-02, agrupados pela aresta que os sustenta

| Grupo | Ciclos | Aresta(s) a cortar |
|---|---:|---|
| **A. passam por `storage`** | **18** | `storage →` `billet`, `purchase`, `finance`, `invoice` (3 classes) |
| B. `purchase↔billet`/`invoice` direto | 3 | `purchase →` `invoice`/`billet` (4 classes) |
| C. `purchase↔realtime` | 1 | `RealtimeNotificationRegistry → model.purchase.StatusCaptura` |
| D. `backup/googleauth/notification/scheduler` | 4 | `googleauth→backup` e `notification→backup` (`BackupException`); `NotificationController→service.scheduler` |
| **Total** | **26** | |

(Os ciclos de ARCH-01 — 3 — são exatamente o grupo B no nível de `service`.)

### 5.2 Grupo A — `storage` (o item de maior retorno)

`service.storage` mistura **infraestrutura genérica** (`R2StorageService`, `StorageKeyGenerator`, `LegacyStorageMigrationRunner`) com **classes de domínio** que só usam o R2 como destino:

| Classe | O que realmente é | Dependências de domínio (violações ARCH-10) | Onde deveria viver |
|---|---|---:|---|
| `BilletFileStorageService` | persiste `BilletFile` (model/repo `billet`) + bytes no R2 | 19 | `service.billet` (usado só por `billet`: `BilletService`, `BilletCancel`, `SicoobOpenBilletReconciler`) |
| `CombinedScorePhotoFileStorageService` | persiste `CombinedScorePhotoFile` (model/repo `purchase`) | 21 | `service.purchase` (usado só por `CombinedScorePhotoService`) |
| `LegacyStorageMigrationService` | migração **pontual** de dados legados (`Statement`, `FiscalNoteXmlStorage`) | 21 | Não é domínio; ver risco R-3 |

**Risco/ressalva:** `LegacyStorageMigrationService` toca `finance` **e** `invoice`; mover para um dos dois só troca o ciclo de lugar. Opções: (i) manter em `storage` e **documentar como exceção** (é um job de migração legado que não tem regra de negócio), com regra ArchUnit que excetua só essa classe; (ii) mover para um pacote `migration` sem ser importado por ninguém (nenhuma aresta de volta ⇒ nenhum ciclo). **Recomendo (ii)**, se o teste de integração (hoje ignorado) for executado antes e depois da mudança com `-Dschema.validate.url`.

### 5.3 Grupo B — `purchase → invoice/billet` (ARCH-01/09)

As 14 violações de ARCH-09 vêm de **4 classes**, de naturezas diferentes (ao contrário do que a Etapa 1 supunha — "só `CombinedScoreCancellationService`"):

| Classe (em `service.purchase`) | Depende de | Natureza | Correção mínima |
|---|---|---|---|
| `CombinedScoreCancellationService` | `InvoiceService`, `InvoiceCancelService`, `BilletService` | **Orquestração** de cancelamento (NF + boleto + agrupamento) | Mover para um pacote de orquestração (ex.: `service.billing`) |
| `CombinedScoreHardDeleteService` | `model.billet.BilletFile`, `BilletFileRepository` | apaga arquivos de boleto ao excluir agrupamento | Hipótese: obter pelo `BilletFileStorageService` (que já será do `billet`) — mas isso cria `purchase→billet`. Alternativa: o orquestrador (`billing`) chama a limpeza de boleto e o `purchase` só apaga o que é seu |
| `CombinedScoreService.listOpenInvoiceOnlyScores` | `dto.invoice.OpenInvoiceResponse` | método de consulta de NF dentro do serviço de `purchase` | Mover o DTO para `dto.purchase` (usado por `InvoiceService`, `InvoiceController`, `CombinedScoreService`, 1 teste) ou o método para `invoice` |
| `TabelaPrecoClienteExportService`, `TabelaPrecoClientePdfGenerator` | `service.invoice.tax.PdfReportSupport` | **utilitário genérico de PDF** morando em `invoice.tax` e usado também por `purchase` | Mover `PdfReportSupport` para um pacote neutro (ex.: `util`/`service.report`); 9 arquivos de `main` o referenciam, **nenhum teste** |

**Armadilha de medição (importante).** O ArchUnit de ARCH-02 trata `controller.purchase`, `service.purchase`, `model.purchase`… como **o mesmo "domínio" `purchase`**. Se `CombinedScoreCancellationService` for para `service.billing` mas `CombinedScoreController` (em `controller.purchase`) continuar chamando-o, surge a aresta `purchase(controller) → billing` e `billing → purchase(model/service)` ⇒ **novo ciclo** (a Etapa 1 viu isso: o primeiro desenho do alerta subiu ARCH-02 de 26 para 87). Duas saídas:
  (a) mover também o endpoint de cancelamento para um controller em `controller.billing`, **mantendo rota e método HTTP** (sem mudança de contrato; sem tocar o front); ou
  (b) redefinir as fatias da regra ARCH-02 para o nível `service` apenas (perde-se proteção sobre controller↔domínio).
  **Recomendo (a)**, mas é a única mudança de arquivo de controller da 2.1 e exige o teste de matriz de autorização (já cobre `DELETE /combined-scores/{id}`).

### 5.4 Grupos C e D — arestas pequenas

| Item | Causa | Correção mínima | Risco |
|---|---|---|---|
| C. `purchase↔realtime` | `RealtimeNotificationRegistry` (realtime) importa o enum `model.purchase.StatusCaptura` | Mover/duplicar o enum para `realtime` ou trocar por `String`. 7 arquivos de `main` o usam, 0 testes | Baixo (enum serializado? **Hipótese:** verificar se é persistido/JSON) |
| D1. `googleauth→backup`, `notification→backup` | só `exception.backup.BackupException` (19 usos em `main`, 0 testes) | Criar exceção própria de `googleauth`, **ou** mover `BackupException` para um local compartilhado. **Atenção:** `GlobalExceptionHandler` mapeia `BackupException` para um status/mensagem — qualquer troca precisa preservar esse mapeamento | **Médio**: muda tipo de exceção lançada em fluxo OAuth/Gmail; sem testes hoje (escrever teste de caracterização primeiro) |
| D2. `notification↔scheduler` | `NotificationController` (em `controller.notification`) chama `DatabaseStorageAlertService`/`MonitorService` de `service.scheduler`, que por sua vez usa `NotificationCoordinator` | Mover os endpoints de alerta de armazenamento para `controller.scheduler` (mesma rota) ou mover o alerta para `notification` | Médio-baixo (rotas); 0 testes |
| `finance → invoice` | `MacroExportService → ReportTaxService` | **Não gera ciclo isolado** (só entra nos ciclos via `storage`); aceitável. Reavaliar depois do grupo A | — |

---

## 6. Demais violações

### ARCH-03/04 — controllers (Fase 2.4)

| Achado | Real? | Detalhe |
|---|---|---|
| `TabelaPrecoClienteController.listarPorCliente` usa `TabelaPrecoClienteRepository` e retorna `List<TabelaPrecoCliente>` (entidade JPA) | **Sim** (único caso) | Corrigir exige criar service/DTO de resposta. **Cuidado de contrato:** hoje a resposta JSON é a serialização da entidade; um DTO precisa reproduzir **exatamente** os mesmos campos que o front consome (ver seção 9, pergunta Q-1) |
| `model.User` em `AuthController`, `CombinedScoreController`, `PurchaseController`, `NotaController`, `DispositivoController`, `RealtimeTicketController`, `CieloRecebimentoController` (21 ocorrências) | **Não, na prática** | É o principal autenticado (`@AuthenticationPrincipal`), usado só para `getId()`/`getUsername()`. Proposta: tratar como **exceção documentada** na regra ArchUnit (ou extrair um tipo de principal), não criar DTO |
| `PurchaseController → model.purchase.Purchase` | A verificar | Aparece só como import; confirmar uso na 2.4 |

### ARCH-07 — `org.springframework.http` em services (127 ocorrências, 20 arquivos)

`billet` (6 arquivos, 57 ocorrências): `BilletService`, `BilletIssue`, `BilletCancel`, `BilletQuery`, `BilletValidation`, `package-info`; `invoice` (7 arquivos, 36): `InvoiceService`, `DanfeXmlService`, `IssueInvoiceWithBilletService`, `PdfCreate`… ; `purchase` (5, 15): `CombinedScoreCancellationService`, `CombinedScorePhotoService`…; `notification.whatsapp` (1, 14); `operation` (1, 5).

**Risco alto, valor médio.** O `ResponseEntity` faz parte do contrato entre `BilletController` e `BilletService`, e `BilletControllerCancelTest`/`BilletCancelTest`/`BilletServiceCharacterizationTest` afirmam sobre ele (inclui o comportamento "corpo real em não-2xx" da AUD-015). Mudança proposta: services devolvem `byte[]`/resultado de domínio e o controller monta o `ResponseEntity`. **Precisa ser feito classe a classe**, nunca em lote. Candidatos de **menor risco** primeiro: `CombinedScorePhotoService.getStoredPhotosPdf`, `WhatsAppService`, `ExternalOperation*`; os de **maior risco** (`BilletService/BilletIssue/BilletCancel`) por último — ou, se o risco não for aceitável, documentados como exceção.

### ARCH-08 — clientes em `config` (71 ocorrências)

Clientes de integração e seus consumidores:

| Cliente (hoje) | Retorna | Consumidores |
|---|---|---|
| `config.FocusNfeApiClient` | `String` (JSON cru), `byte[]` | `IssueInvoice`, `InvoiceCancelService`, `InvoiceQuery`, `DanfeXmlService`, `FiscalNoteFocusNfeClient`, `InvoiceAnnulmentService`, `AnnulmentStatusUpdater` |
| `config.billet.BilletHttpClient` | `JsonNode`, `ResponseEntity<String/JsonNode>` | `BilletIssue`, `BilletQuery`, `BilletCancel` |
| `config.bb.BBExtratoClient`, `config.sicoob.SicoobExtratoClient` | `JsonNode`, DTOs | `BBStatementService`, `BBSaldoService`, `SicoobStatementService` |
| `config.climate.OpenWeatherClient` | `Map<String,Object>` | `WeatherForecastService` |

**Estado real:** já existe um embrião de isolamento — `FiscalNoteFocusNfeClient` (`service.invoice`) encapsula consulta/download da Focus para o storage de XML. Mas `IssueInvoice` e `InvoiceCancelService` interpretam JSON/status HTTP diretamente.

### ARCH-10 — ver 5.2. ARCH-11 — `config → service`

| Classe em `config` | Depende de | Avaliação |
|---|---|---|
| `LoginProtectionService` (254 linhas) | `NotificationCoordinator`, `EmailTemplateService` | **É um serviço de aplicação** (proteção de login + envio de alerta) que está em `config.auth`. Mover para `service.user`/`service.auth` resolve 6 violações sem lógica nova |
| `DispositivoVinculadoService` | `RealtimeNotificationRegistry` | Idem: é serviço, não configuração |
| `AuthHandshakeInterceptor`, `RealtimeWebSocketHandler` | `RealtimeTicketService`, `RealtimeNotificationRegistry` | **Componentes de infraestrutura WebSocket**, não config. Dependência `infra → service` é aceitável; mover para `…realtime` e documentar |

Atenção: `SecurityConfig`/filtros (`SecurityFilter`, `RateLimitingFilter`, `DeviceTokenAuthFilter`) **não** aparecem em ARCH-11; a "dependência de segurança em services" que o prompt cita (Fase 2.5) é pequena. `LoginProtectionService`/`DispositivoVinculadoService` não têm teste unitário (0 em `test`) — **escrever teste de caracterização antes de mover**, embora a movimentação seja só de pacote.

---

## 7. Decisões que dependem de você

| ID | Pergunta | Recomendação | Por quê |
|---|---|---|---|
| **D-A** | Adotar a estrutura-alvo `purchase/{application,domain,infrastructure,web}` (~540 arquivos movidos) ou **manter a organização por camada** e proteger as fronteiras com regras ArchUnit sobre os sub-pacotes de domínio? | **Manter por camada**; considerar mover pacote só dos domínios que ficarem com fronteira estável, em PRs próprios, depois | Mover 540 arquivos é incompatível com "pequenas alterações revisáveis"; todos os ciclos acima se resolvem cortando ~8 arestas sem renomear pacotes |
| **D-B** | Para ARCH-08: (1) **mover** clientes para `integration.<fornecedor>` sem interfaces; (2) criar **portas** (interfaces + resultados tipados) para Focus e Sicoob | **(1) agora**; (2) só se você quiser testar services sem `RestTemplate` ou trocar de fornecedor | (2) exige reescrever como `IssueInvoice`/`BilletIssue` interpretam respostas — o código fiscal/financeiro que o prompt diz para preservar. Posso fazer (2) apenas para `FiscalNoteFocusNfeClient` (já é um embrião de adaptador) |
| **D-C** | Cancelamento de agrupamento: aceitar mover o **endpoint** `DELETE /combined-scores/{id}` (e correlatas) para `controller.billing` mantendo rota/método/resposta? (ver 5.3-a) | Sim | Única forma de eliminar o ciclo sem reduzir a regra ARCH-02 |
| **D-D** | `User` como principal nos controllers: aceitar como **exceção permanente** na regra ARCH-04? | Sim | 21/22 do ARCH-04; criar DTO para isso seria abstração desnecessária |
| **D-E** | Executar o `LegacyStorageMigrationIntegrationTest` (ignorado) com MySQL antes de mover `LegacyStorageMigrationService`? | Sim (Docker disponível) | É o único teste que prova a migração; hoje nunca roda |
| **D-F** | Tratar ARCH-07 nos services de **boleto** (`BilletService/Issue/Cancel/Query`)? | **Adiar** para o fim ou documentar como exceção | Maior risco de regressão (AUD-015); valor arquitetural médio |

---

## 8. Ordem de execução proposta

A ordem difere da do prompt em um ponto: **o corte de `storage` entra antes**, porque sozinho elimina 18 dos 26 ciclos.

| Fase | Conteúdo | Elimina | Arquivos principais afetados | Risco | Testes de apoio (existem?) |
|---|---|---|---|---|---|
| **2.1-a** | Mover `PdfReportSupport` para pacote neutro; mover `OpenInvoiceResponse` | parte de ARCH-09 | `PdfReportSupport` (+8 referências), `TabelaPrecoCliente*` (2), `OpenInvoiceResponse` (+4 + 1 teste) | **Baixo** (só pacote) | `InvoiceServiceCharacterizationTest` |
| **2.1-b** | Mover classes específicas de storage para seus domínios (`BilletFileStorageService`→billet; `CombinedScorePhotoFileStorageService`→purchase); `LegacyStorageMigrationService` conforme D-E | **18 ciclos** (ARCH-02), ARCH-10 | 3 classes + ~8 de `main`; testes: `BilletCancelTest`, `BilletServiceCharacterizationTest`, `TransactionBoundaryCharacterizationTest`, `ExternalOperationWiringTest`, `FailureRecoveryMysqlIntegrationTest`, `CombinedScorePhotoServiceAfterCommitTest`, 3 de migração | **Médio-baixo** (só pacote, mas toca fluxo do boleto; imports de ~8 testes) | Sim, boa cobertura + MySQL |
| **2.1-c** | `CombinedScoreCancellationService` → `service.billing` (+ endpoint, D-C) e `CombinedScoreHardDeleteService`/boleto | ARCH-01 (3), ARCH-09, 3 ciclos de ARCH-02 | `CombinedScoreCancellationService`, `CombinedScoreHardDeleteService`, `CombinedScoreController`, `CombinedScoreService`; testes `CombinedScoreCancellationServiceTest`, `AuthorizationMatrixCharacterizationTest` | **Médio** (fluxo de cancelamento NF+boleto; cada etapa já tem transação própria — **não** adicionar `@Transactional` ao mover) | Sim |
| **2.1-d** | `realtime↔purchase` (enum) | 1 ciclo | `RealtimeNotificationRegistry`, `StatusCaptura` + 5 | Baixo | **Não** (escrever caracterização se o enum for serializado) |
| **2.1-e** | `googleauth/notification → BackupException`; `notification↔scheduler` | 4 ciclos | `BackupException` (19 usos), `GlobalExceptionHandler`, `NotificationController`, `DatabaseStorage*` | **Médio** (mapeamento de erros HTTP) | **Não** — **escrever testes antes** |
| *Meta 2.1* | ARCH-02: 26 → **0** (estimado); ARCH-01: 3 → 0; ARCH-09: 14 → 0 | | | | |
| **2.2/2.3** | `integration.*` (mover clientes; D-B); `FiscalNoteFocusNfeClient` como adaptador; ARCH-07 nos services de baixo risco (D-F) | ARCH-08 (71 → 0 com a mudança de pacote), ARCH-07 parcial | `FocusNfeApiClient` (11 refs em main, 9 em teste), `BilletHttpClient`, `BB*`, `Sicoob*`, `OpenWeatherClient` | Médio (muitos imports de teste; **cuidado com Spring**: `@Component`/`@Bean` em `FocusNfeRestTemplateConfig`) | Sim (`FocusNfeApiClientHttpTest`, `ExternalOperationWiringTest`) |
| **2.4** | `TabelaPrecoClienteController` (service + DTO), `User` como exceção | ARCH-03 → 0, ARCH-04 22 → 0 (com exceção) | 1 controller + service + DTO novo | **Médio** (contrato JSON) — depende de Q-1 | **Não** — escrever caracterização do JSON atual primeiro |
| **2.5** | `LoginProtectionService`/`DispositivoVinculadoService` → services; WebSocket → pacote de infra | ARCH-11 16 → 0/documentado | 4 classes + `SecurityConfig` (injeção) | Médio (autenticação; 0 testes) | Matriz de autorização existe, mas **não** cobre login |
| **2.6** | ArchUnit: regras ativas (`enforce`) + lista de exceções documentadas | — | `ArchitectureDiagnosticTest` → novo `ArchitectureRulesTest` | Baixo | — |

**Regra de fase:** cada sub-fase termina com `mvn -B test` completo, ArchUnit e, quando mexer em fluxo de boleto/NF, os testes MySQL; sem commit automático; paro e reporto antes da seguinte.

---

## 9. Riscos transversais e lacunas

| # | Risco / lacuna | Natureza |
|---|---|---|
| R-1 | **Spring pode falhar em tempo de execução por causa de um movimento de pacote** (ex.: `@ComponentScan`, `@ConfigurationProperties`, `@Qualifier` por nome de bean) e **nenhum teste sobe o contexto completo** (não há `@SpringBootTest`; só `AnnotationConfigApplicationContext` mínimos e MockMvc fatiado). Compilar e passar nos testes **não prova** que a aplicação inicia | **Alto.** Mitigação: antes da 2.1, criar um teste de fumaça de contexto completo com MySQL (Testcontainers) — mas a **V23 falha em banco vazio** (Etapa 1, seção 10), então hoje o app não sobe em banco limpo. Alternativa: subir contra um dump do esquema real, ou só validar a fiação (`ExternalOperationWiringTest` é o modelo). **Pergunta Q-2** |
| R-2 | Mover classes quebra `import`s em testes (`@InjectMocks` por tipo): ~8 arquivos de teste só na 2.1-b | Baixo, mecânico |
| R-3 | `LegacyStorageMigrationIntegrationTest` ignorado: movê-lo sem rodá-lo é às cegas | Médio (D-E) |
| R-4 | Sem testes: `BackupException`/OAuth/Gmail, `NotificationController` de alerta, `LoginProtectionService`, `DispositivoVinculadoService`, `TabelaPrecoClienteController`, realtime | Médio: escrever caracterização **antes** de 2.1-d/e, 2.4, 2.5 |
| R-5 | Contrato com o front: o repositório `Codigo/Front` existe, mas **não analisei** como o front usa `GET /tabela-preco-cliente/clientes/{id}` nem os endpoints a mover | **Pergunta Q-1**. Posso fazer essa análise na 2.4 |
| R-6 | A medição do ArchUnit depende da **definição de fatia** (`controller.X` = `service.X` = `model.X`). Mudar a definição altera os números sem mudar o código | Documentar e não alterar a definição ao longo da etapa |
| R-7 | Pacote `shared`/`integration`/`billing` novo pode virar depósito | Só criar com responsabilidade nomeada e regra ArchUnit própria |
| R-8 | Ambiente: JDK 27 continua quebrando o build; V23 não roda em banco vazio | Pré-existentes (Etapa 1) |

---

## 10. Perguntas para liberar a Fase 2.1

1. **D-A…D-F** (seção 7). As recomendações em negrito são o que farei se você responder "siga a recomendação".
2. **Q-1:** o front consome `GET /api/compras/tabelas-preco-cliente/clientes/{clienteId}` (resposta = entidade `TabelaPrecoCliente` serializada)? Se sim, preciso que o DTO reproduza o JSON atual campo a campo (inclusive relações lazy/`@JsonIgnore`).
3. **Q-2:** aceita que, antes de mexer em pacotes, eu crie um teste de fumaça que **sobe o contexto Spring completo** (Testcontainers MySQL + esquema real/dump), ou prefere validar só a fiação por testes de contexto fatiados? Sem isso **não poderei declarar que "o projeto inicia"** ao final.
4. Posso começar pela **2.1-a + 2.1-b** (menor risco, maior retorno: ~18 de 26 ciclos) e parar para sua revisão antes da 2.1-c?

*Aguardando aprovação. Nenhum código de produção foi alterado.*
