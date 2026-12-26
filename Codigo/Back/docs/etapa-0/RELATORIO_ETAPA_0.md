# Relatório da Etapa 0 — Preparação e Diagnóstico do Backend (Hortifruti SL)

| Item | Valor |
|---|---|
| Data de execução | 2026-12-16 |
| Branch / HEAD | `menhaden` / `418142a2` |
| Escopo | `Codigo/Back` (Java 25, Spring Boot 4.1.0, Maven) |
| Código de produção alterado | **Nenhum** (`src/main` intacto) |
| Arquivos alterados | `pom.xml` (+1 dependência de teste). Demais são arquivos novos (seção 8) |

> **Rótulos usados.** *Confirmado* = visto no código atual **e/ou** provado por teste. *Parcialmente confirmado* = parte do achado procede, parte mudou ou não foi verificada. *Não encontrado* = o código atual não tem o problema. *Não verificado* = não reexaminado nesta etapa. "Hipótese" = depende de algo que o repositório não prova.

---

## 1. Estado inicial do projeto

| Item | Observado |
|---|---|
| Build | Maven (`pom.xml`; sem `mvnw` no módulo), `java.version=25` |
| Classes de produção | 517 arquivos `.java` em `src/main` (656 classes no bytecode, contando classes internas) |
| Testes antes da Etapa 0 | 31 classes de teste; **180 testes executados, 0 falhas, 3 ignorados** |
| Dependências de teste | `spring-boot-starter-test`, `spring-security-test`. **Sem** ArchUnit, JaCoCo, Testcontainers, H2 |
| CI | O repositório só tem `sync-to-public.yml` (conforme a auditoria; **não reverificado**) |

### Problema de ambiente encontrado (importante)

A **primeira execução falhou na compilação**, antes de qualquer teste:

```
[ERROR] Failed to execute goal maven-compiler-plugin:3.15.0:compile (default-compile)
        Fatal error compiling: java.lang.ExceptionInInitializerError: com.sun.tools.javac.tree.EndPosTable
```

- Causa **observada**: o Maven do ambiente roda com **JDK 27** (`/usr/libexec/java_home` → OpenJDK 27.0.1) e o projeto usa **Lombok 1.18.46**, que na compilação emitiu avisos de `sun.misc.Unsafe` e quebrou ao acessar `com.sun.tools.javac.tree.EndPosTable`.
- Causa **inferida (hipótese)**: incompatibilidade do Lombok 1.18.46 com o `javac` do JDK 27. Não investiguei a fundo.
- **Contorno aplicado (somente variável de ambiente, nada no projeto):** `JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`. Com o JDK 25 (o mesmo do `Dockerfile`: `eclipse-temurin:25`), compila e passa.
- Todos os números deste relatório foram obtidos com **JDK 25**.

> **Ação recomendada (humana):** fixar o JDK 25 para desenvolvedores/CI (ex.: `maven-enforcer-plugin` com `requireJavaVersion`, ou `.sdkmanrc`/toolchains). Não alterei isso nesta etapa.

---

## 2. Comparação entre a auditoria e o código real

A auditoria (`docs/auditoria-backend.md`, 1.658 linhas, **lida integralmente**) é de **2026-10-09, commit `4b9d735d`, branch `prod`**. O código atual (`418142a2`) tem mais testes (9 → 31 classes) e mudanças posteriores, então cada item foi reverificado no código atual.

### 2.1 Os sete pontos pedidos

| # | Problema | Veredito | Evidência (classe / método / arquivo) |
|---|---|---|---|
| 1 | **Chamada HTTP externa dentro de `@Transactional`** | **Confirmado** (provado por teste) | `IssueInvoice.issueInvoice` (`jakarta.transaction.Transactional`) chama `FocusNfeApiClient.sendRequest` e `sendGetRequest`. `BilletService.generateBillet` (`@Transactional` Spring) chama `BilletIssue.issueBillet`. ArchUnit **ARCH-12** acusa `IssueInvoice.issueInvoice` e `InvoiceCancelService.cancelInvoice(String,String,boolean)` (chamadas diretas). **Teste empírico:** `TransactionBoundaryCharacterizationTest.postDaFocusOcorreComTransacaoAtiva` e `postDoSicoobOcorreComTransacaoAtiva` mostram `isActualTransactionActive() == true` durante o HTTP |
| 2 | **Transações longas na emissão de NF-e e boleto** | **Confirmado** (padrão) / **Hipótese** (impacto sob carga) | Lock `findByIdForUpdate` adquirido **antes** do POST (`IssueInvoiceCharacterizationTest.lockEhAdquiridoAntesDaChamadaExterna`). `FocusNfeRestTemplateConfig`: read timeout **100 000 ms**, mais **1 retry** em `FocusNfeApiClient.executeWithNetworkRetry`. `application.properties`: Hikari `maximum-pool-size=10`. **Não medido**: duração real e uso do pool em produção |
| 3 | **Dependências circulares `purchase` / `invoice` / `billet`** | **Confirmado** no nível de **pacote**; **Não encontrado** no nível de **bean** | ArchUnit **ARCH-01** (3 ciclos): `billet→purchase→billet`; `invoice→purchase→invoice`; `billet→purchase→invoice→billet`. Origem: `CombinedScoreCancellationService` (em `service.purchase`) importa `InvoiceService`, `InvoiceCancelService` e `BilletService`, enquanto `service.invoice.*` e `service.billet.*` importam `CombinedScoreService`/`ClientService`/`ClientBusinessRules`/`ClientAddressParser`. A auditoria diz "0 ciclos por injeção de construtor": **correto** — o ciclo de beans foi evitado, o de pacotes não |
| 4 | **Acoplamento Focus NFe / Sicoob ao domínio** | **Confirmado** | ARCH-08: 71 dependências de `service..` em clientes de `config` (`FocusNfeApiClient`, `config.billet`, `config.bb`, `config.sicoob`). `BilletService.updateCombinedScoreWithBilletData` lê `(String) responseBody.get("nossoNumero")` de um `Map<String,Object>`. `CombinedScore` guarda `ourNumberSicoob`/`yourNumber` (nome do banco na entidade). Nenhuma interface/porta (a única é `EmailSender`) |
| 5 | **Regras comerciais em classes estáticas** | **Confirmado** | `ClientBusinessRules` (mapa estático `RULES_BY_NAME`, chave = primeiro nome do cliente); consumido por `DueDateCalculator.getApplicableRule` e `IssueInvoice.buildInvoiceRequest`. Fragilidade provada em `DueDateCalculatorCharacterizationTest.renomearClienteMudaOVencimento` e `acentoNaoCasaComARegra` |
| 6 | **Ausência de testes em fiscal / financeiro / segurança** | **Confirmado** (antes) → **Mitigado parcialmente** (depois) | Antes: nenhum teste de `IssueInvoice`, `InvoiceService`, `BilletService`, `Billet*`, `*StatementService`, `SecurityConfig`, filtros, controllers. Depois: ver seções 4 e 5. **Continuam sem teste**: extratos BB/Sicoob, pollers de NF, `InvoiceCancelService`, `InvoiceQuery`, `DanfeXmlService`, `BilletCancel`/`BilletQuery`, `SecurityFilter`/JWT/rate limit, `GlobalExceptionHandler` |
| 7 | **`@Async` sem configuração adequada de executores** | **Confirmado** | `HortifrutiSlApplication` tem `@EnableAsync`; **nenhum** bean `Executor`/`TaskExecutor`/`AsyncConfigurer` e **nenhuma** propriedade `spring.task.execution.*` em `src/main/resources` (busca em todos os perfis). Sete `@Async` sem qualificador: `BulkNotificationService`, `CapturaExtracaoAsyncService` (×2), `FiscalNoteIssuancePoller`, `FiscalNoteCancellationPoller`, `AnnulmentPoller`, `IssueInvoiceWithBilletService`. O executor efetivo é o **padrão do Spring Boot** (**Hipótese** a validar: parâmetros exatos — `core=8`, fila ilimitada —, pois dependem da versão do Boot em execução, não foram observados) |

### 2.2 Achados da auditoria reverificados

| ID | Tema | Veredito | Evidência |
|---|---|---|---|
| AUD-001 | Revogação em massa de refresh token desfeita por rollback | **Confirmado (sequência)** | `RefreshTokenService.handleAlreadyRevoked` chama `revokeAllActiveByUserId` e em seguida lança `TokenException` dentro do `@Transactional rotate` (linhas 116–117). Teste: `RefreshTokenServiceCharacterizationTest.reusoForaDaJanelaRevogaTudoMasTransacaoFazRollback` → eventos `BEGIN, ROLLBACK` com `revokeAll` chamado. *Resta como hipótese*: que o UPDATE desaparece do MySQL (precisa banco real) |
| AUD-002 | Falha do R2 desfaz o registro do boleto (rollback-only) | **Confirmado (empírico)** | `TransactionBoundaryCharacterizationTest.falhaDoR2MarcaTransacaoComoRollbackOnly`: `BilletService.generateBillet` captura a `StorageException`, mas o commit lança `UnexpectedRollbackException`; eventos `BEGIN, SET_ROLLBACK_ONLY, ROLLBACK` |
| AUD-003 | Compensação NF+boleto cancela NF com boleto emitido; afirma cancelamento não verificado | **Confirmado** | `IssueInvoiceWithBilletServiceCharacterizationTest.boletoEmitidoMasNaoRegistradoCancelaANota` e `falhaNoCancelamentoDaNotaAindaAfirmaCancelamento` |
| AUD-004 | Cancelamento de boleto altera todos os agrupamentos com o mesmo `yourNumber`, inclusive `PAGO` | **Confirmado** | `CombinedScoreCharacterizationTest.cancelamentoDeBoletoAtingeTodosComMesmoYourNumber`. *Hipótese*: existência real de duplicatas em produção (Q-04) |
| AUD-005 | Macro ignora o período nos relatórios bancários | **Confirmado (leitura)** | `MacroExportService:117` chama `transactionExportService.exportTransactionsAsZip()` sem argumentos; assinatura `TransactionExportService:34` não recebe período. **Sem teste nesta etapa** |
| AUD-007 | Inicialização apaga todo o catálogo climático | **Confirmado (leitura)** | `UserInitializer:48-61` — `repopulateProductsIfNeeded` → `productRepository.deleteAllInBatch()`. **Sem teste** |
| AUD-010 | PDF de fotos "best-effort" captura só `IOException` | **Confirmado (leitura)** | `CombinedScorePhotoService.generatePhotosPdfIfNeeded`: `catch (IOException e)` apenas; `r2StorageService.download/upload` lançam `StorageException`. Chamada dentro de `createCombinedScore` (`@Transactional`) |
| AUD-011 | `REQUIRES_NEW` anulado por auto-invocação | **Confirmado (leitura)** | `FiscalNoteXmlStorageService.reconcileMissingXmls` (privado, linha 104) chama `ensureSaved` (`REQUIRES_NEW`, linha 121) via `this`; `findByPeriod` é `@Transactional`. **Sem teste** |
| AUD-013 | Cancelamento de agrupamento ignora "PROCESSANDO" | **Parcialmente confirmado** | `CombinedScoreCancellationService.cancelInvoiceOrThrow` descarta o retorno de `invoiceService.cancelInvoice(...)` (linha 82). Não reverifiquei `isConfirmedCancelled` |
| AUD-015 | "Boleto cancelado com sucesso" mesmo com 409/ambiente bloqueado | **Confirmado (leitura + teste parcial)** | `BilletController:82` e `:93` fixam o texto. Ambiente bloqueado: `BilletServiceCharacterizationTest.ambienteBloqueadoDevolvePdfVazio` / `cancelamentoBloqueadoDevolveOkVazio` |
| AUD-016 | GET com efeito colateral + `SameSite=None` + CSRF desabilitado | **Confirmado** | `GET /billet/generate/{id}` (`BilletController:27`) emite boleto e é aceito para EMPLOYEE (`AuthorizationMatrixCharacterizationTest`); `application-hml.properties:17` e `application-prod.properties:21` = `SameSite=None`; `SecurityConfig`: `csrf.disable()`. *Hipótese*: exploração real depende da política de cookies do navegador |
| AUD-017 | Callback OAuth sem `state` anti-forgery | **Confirmado (leitura)** | `GoogleOAuthService:29`: `state` só escolhe o redirecionamento (`"notificacoes".equals(state)`); `/backup/oauth2callback` é `permitAll` (provado em `AuthorizationMatrixCharacterizationTest.rotasPublicasNaoSaoBarradasPeloSecurityConfig`) |
| AUD-019 | Senha do admin em `System.out` | **Confirmado (leitura)** | `UserInitializer:354-358` |
| AUD-022 | Perfil `local` por padrão e `ddl-auto=update` em produção | **Parcialmente confirmado** | `application.properties:5` ainda usa `${SPRING_PROFILES_ACTIVE:local}`; **mas** `application-prod.properties:15` agora é `ddl-auto=validate` (a auditoria dizia `update` em todos). `hml` e `local` continuam `update` |
| AUD-023 | Operações fiscais/destrutivas só pelo catch-all | **Confirmado (teste)** | `AuthorizationMatrixCharacterizationTest`: EMPLOYEE **pode** `DELETE /invoices/{ref}/cancel`, `POST /invoices/issue/{id}`, `POST /billet/cancel/{id}`, `DELETE /combined-scores/{id}`. *Decisão de negócio pendente (Q-03)* |
| AUD-044 | Alerta de armazenamento sem agendamento | **Confirmado** | Só dois `@Scheduled`: `RateLimitingFilter` e `RefreshTokenCleanupService` |
| AUD-048 | Cobertura de testes não protege fluxos críticos | **Confirmado** (ver item 6 acima) | — |
| AUD-006, 008, 009, 012 (restante), 014, 018, 020, 021, 024–047 (demais) | — | **Não verificado** nesta etapa | Fora do escopo da preparação |

### 2.3 Divergências entre a auditoria e o código atual

1. **AUD-022:** `prod` já usa `ddl-auto=validate` (corrigido depois da auditoria).
2. **Contagem de testes:** a auditoria cita 51 testes/9 classes; hoje são 180/31 (baseline desta etapa).
3. **"0 ciclos":** a auditoria mede injeção de construtor; o ArchUnit mede dependência de pacote. Não se contradizem (ver item 3 da seção 2.1).
4. Parte dos números da auditoria (linhas de `CombinedScoreService`, nº de `catch (Exception)`) mudou — não reconciliei.

---

## 3. Resultado da execução dos testes

### 3.1 Baseline (antes de qualquer arquivo novo)

| Execução | Resultado |
|---|---|
| `mvn -o test` com **JDK 27** | **Falha de compilação** (`ExceptionInInitializerError: EndPosTable`) — nenhum teste executado |
| `mvn -o test` com **JDK 25** | **BUILD SUCCESS** — **180** executados, **0** falhas, **0** erros, **3** ignorados |

Ignorados (todos por condição, não por defeito):
- `SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest`, `CombinedScoreStatusHistoryIntegrationTest` — habilitados só com `-Dschema.validate.url=...` (precisam de um MySQL; **não rodaram**, logo seu comportamento nunca foi verificado aqui).
- `CieloArquivoRealTest` aparece com 0 testes (`assumeTrue` por falta de `CIELO_CSV_HISTORICO`).

Nenhum erro de configuração ou de dependência além do JDK. Avisos recorrentes: Mockito "self-attaching" (futuro JDK) e `sun.misc.Unsafe` do Lombok.

### 3.2 Depois da Etapa 0 (suíte completa, JDK 25)

| Execução | Resultado |
|---|---|
| `mvn -B test` | **BUILD SUCCESS** — **314** executados (180 + 134 novos), **0** falhas, **0** erros, **3** ignorados (os mesmos) |
| Tempo | não cronometrado com precisão (estimativa ≈ 40 s); **30 s** são `Thread.sleep` reais de `IssueInvoiceWithBilletServiceCharacterizationTest` (ver 4.3) |

Nenhuma falha foi corrigida nem ignorada: **não havia falha**.

---

## 4. Fluxos críticos sem cobertura

Legenda de prioridade: **P0** = dinheiro/documento fiscal; **P1** = segurança/consistência; **P2** = demais.

| Funcionalidade | Testes **antes** | Lacuna (antes) | Coberto agora | Lacuna **remanescente** | Prioridade |
|---|---|---|---|---|:-:|
| **NF-e — emissão OK** | Nenhum | tudo | `IssueInvoiceCharacterizationTest` (ref local, lock, payload, registro) | Sem Focus real/payload completo (`InvoicePayload` sem teste) | P0 |
| NF-e — rejeição Sefaz | Nenhum | tudo | Rejeição síncrona com/sem mensagem; substring de status | Rejeição **assíncrona** (poller) | P0 |
| NF-e — timeout / reconciliação | Nenhum | tudo | Reconciliação positiva, falha, sem status; falha pré-POST | Retry de rede em `FocusNfeApiClient` (HTTP real) | P0 |
| NF-e — repetição / duplicidade | Nenhum | tudo | Bloqueio por `hasInvoice`; mesma `ref` no POST e GET | Concorrência real (duplo clique) — precisa banco | P0 |
| NF-e — consistência de estado | `CombinedScoreDomainTest` (parcial) | falha pós-aceite | Falha ao registrar após aceite; falha do XML ignorada | `InvoiceCancelService`, `InvoiceQuery`, `DanfeXmlService`, pollers | P0 |
| **Boleto — geração OK** | Nenhum | tudo | `BilletServiceCharacterizationTest` | `BilletFactory`/`BilletIssue` internos (`Map`) | P0 |
| Boleto — falha Sicoob / timeout | Nenhum | tudo | Falha, reconciliação, corpo vazio | `BilletHttpClient` (401, retry, mTLS) | P0 |
| Boleto — duplicidade | Nenhum | tudo | Bloqueio por `hasBillet` | Concorrência real | P0 |
| Boleto — consistência | Nenhum | tudo | Registro, vencimento, R2; rollback-only (AUD-002) | Cancelamento (`BilletCancel`), consulta (`BilletQuery`), reconciliador | P0 |
| **Fluxo NF + boleto (saga)** | Nenhum | tudo | Sucesso, compensação, falha de cancelamento (AUD-003) | Cenário "timeout aguardando número" (12×10 s) | P0 |
| **Conciliação bancária / extratos** | Nenhum | tudo | — | `BBStatementService`, `SicoobStatementService`, `Transaction*`, dedupe, falhas | **P0** |
| **Segurança — matriz de papéis** | Nenhum | tudo | `AuthorizationMatrixCharacterizationTest` (13 rotas × 4 perfis + públicas) | JWT (`SecurityFilter`), rate limit, lockout, `DeviceTokenAuthFilter`, Origin/CSRF | P1 |
| Segurança — operações destrutivas | Nenhum | tudo | Cancelar NF/boleto/agrupamento, excluir cliente, anular NF | Demais rotas (≈130 mapeamentos; só 13 cobertos) | P1 |
| Refresh token | Nenhum | tudo | `RefreshTokenServiceCharacterizationTest` (sequência) | Com banco real; `LoginProtectionService` | P1 |
| **`DueDateCalculator`** | Nenhum | tudo | `DueDateCalculatorCharacterizationTest` (19 cenários) | Anos ≠ 2026; feriados móveis em outros anos | P1 |
| **`CombinedScore` — transições** | `CombinedScoreDomainTest` (8) | transições laterais, serviço | `CombinedScoreCharacterizationTest` (25) | Concorrência de `createCombinedScore`; `CombinedScoreService` leituras/consultas | P1 |
| Compras × NF × boleto (consistência) | `PurchaseServiceTest` (3) | guardas de agrupamento | Criação de agrupamento (sucesso, vínculo atômico) | Edição/remoção de compra agrupada (AUD-014) | P1 |
| `GlobalExceptionHandler` | Nenhum | tudo | Só `AccessDenied` (via matriz) | 25+ handlers; erros do MVC (AUD-025) | P2 |
| Backup / purga | Nenhum | tudo | — | `BackupService`, `EntityCleanupService` | P1 |
| Cielo, tabela de preços, conversão de caixa | Bom (≈90 testes) | — | — | — | — |

---

## 5. Testes de caracterização criados

**134 testes novos**, todos sem rede, sem banco e sem chamada real à Focus NFe/Sicoob. Valores esperados foram **derivados do código e do calendário de 2026** (conferidos à mão) e só depois executados; todos passaram na primeira execução, o que também indica que as leituras estavam corretas.

| Arquivo | Testes | O que registra |
|---|---:|---|
| `service/purchase/DueDateCalculatorCharacterizationTest` | 19 | CPF/CNPJ/desconhecido; LLINEA, APTA, INDUSTRIA, ROCA; fim de semana; feriados (Tiradentes, Sexta-feira Santa); fragilidade por nome |
| `service/purchase/CombinedScoreCharacterizationTest` | 25 | Transições da entidade; confirmar/cancelar pagamento; escrita em lote por `yourNumber` (AUD-004); criação de agrupamento |
| `service/invoice/IssueInvoiceCharacterizationTest` | 18 | Sucesso, `ref` local, ordem lock→HTTP, rejeição síncrona, timeout+reconciliação, duplicidade, falha pós-aceite |
| `service/invoice/InvoiceServiceCharacterizationTest` | 10 | Delegação 1:1 e conjunto de métodos `@Transactional` (jakarta) |
| `service/billet/BilletServiceCharacterizationTest` | 17 | Guard de ambiente, sucesso, vencimento, duplicidade, reconciliação, falhas pós-emissão |
| `service/TransactionBoundaryCharacterizationTest` | 7 | **Prova empírica** de ARQ-01 e AUD-002 com proxies `@Transactional` reais |
| `service/invoice/IssueInvoiceWithBilletServiceCharacterizationTest` | 5 | Saga NF+boleto, AUD-003 (a) e (b), `@Async` (3 deles `@Tag("slow")`, ~10 s cada) |
| `config/auth/AuthorizationMatrixCharacterizationTest` | 27 | `SecurityConfig` real + `@PreAuthorize` real; 4 perfis; rotas públicas; catch-all; 403 JSON |
| `config/auth/RefreshTokenServiceCharacterizationTest` | 5 | Rotação, janela de 10 s, reuso → `revokeAll` + `ROLLBACK` (AUD-001) |
| `architecture/ArchitectureDiagnosticTest` | 1 | ArchUnit em modo relatório (seção 6) |
| `support/RecordingTransactionManager` | — | Utilitário de teste (gerenciador de transações falso que registra BEGIN/COMMIT/ROLLBACK) |

**Padrões reaproveitados:** JUnit 5 + Mockito (`@ExtendWith(MockitoExtension.class)`) + AssertJ, como nos testes existentes. Para o comportamento transacional e de segurança foi preciso subir contexto Spring mínimo (`AnnotationConfigApplicationContext` e `MockMvc` + `springSecurity()`); **não** foi adicionada nenhuma dependência para isso (`spring-security-test` já existia).

**Limites honestos desses testes**
- Usam **mocks** dos repositórios; não provam SQL, locks reais nem constraints.
- O `RecordingTransactionManager` reproduz a semântica de propagação/rollback-only do Spring, mas **não** é um banco. A consequência "o UPDATE some do MySQL" (AUD-001) é inferida da sequência, não observada.
- O `SecurityFilter` (JWT, Origin), o `RateLimitingFilter` e o `DeviceTokenAuthFilter` foram **substituídos por filtros transparentes** na matriz de autorização; nada de autenticação real foi exercitado.
- O fluxo NF+boleto custa **30 s** reais porque `waitForInvoiceNumber` dorme 10 s antes de cada consulta e não há `Sleeper`/`Clock` injetável. Isso é um achado de testabilidade para a Etapa 1.

---

## 6. Resultado do ArchUnit (modo diagnóstico)

**Configuração:** `com.tngtech.archunit:archunit-junit5:1.4.2` (escopo `test`), compatível com o bytecode Java 25 (656 classes importadas sem erro). Teste: `architecture/ArchitectureDiagnosticTest`.

- **Não falha o build por violação.** A única asserção é que o relatório foi gerado. Para uso futuro existe `-Darchunit.enforce=true` (**desligado por padrão; não ligar no CI** enquanto houver violações).
- **Relatórios gerados** (a cada execução): `target/archunit-report/ARCHUNIT_REPORT.md` (resumo + amostra) e `ARCHUNIT_REPORT_FULL.txt` (completo). Um **instantâneo** foi salvo em `docs/etapa-0/ARCHUNIT_BASELINE.md`.
- **Unidade de "violação":** uma dependência estática (campo, parâmetro, chamada, herança). Nas regras de ciclo, cada item é **um ciclo**.
- **Limitação:** análise estática de bytecode; não vê reflexão, proxies nem fluxo transitivo (ARCH-12 só enxerga chamadas **diretas**).

| Regra | Achado | Violações | Principais classes envolvidas |
|---|---|---:|---|
| ARCH-01 Sem ciclos entre `service.<domínio>` | ARQ-02 | **3 ciclos** | `billet↔purchase`, `invoice↔purchase`, `billet→purchase→invoice→billet` — via `CombinedScoreCancellationService`, `BilletService`, `BilletQuery`, `BilletCancel`, `BilletFactory`, `IssueInvoice`… |
| ARCH-02 Sem ciclos entre domínios (todas as camadas) | ARQ-02 | **26 ciclos** | Inclui `backup↔googleauth`, `notification↔scheduler`, `purchase↔realtime`, e vários passando por **`storage`** (`storage↔billet/finance/invoice/purchase`) |
| ARCH-03 Controller → `repository` | CTR-01 | 3 | `TabelaPrecoClienteController` (construtor, campo e `listarPorCliente`) |
| ARCH-04 Controller → entidade JPA | CTR-01/02 | 22 | `*Controller` que importam `User`, `Purchase`, `TabelaPrecoCliente`… (parte é só o principal autenticado `User`) |
| ARCH-05 `model` → service/controller/repository/config | — | **0** | Entidades não dependem de infraestrutura (ponto positivo) |
| ARCH-06 `model` → `org.springframework.web/http` | — | **0** | idem |
| ARCH-07 `service` → `org.springframework.http` | AUD-032 | 127 | `BilletService`, `BilletIssue`, `InvoiceService`, `DanfeXmlService`, `PdfCreate`… (`ResponseEntity` em serviço) |
| ARCH-08 `service` → clientes de integração em `config` | ARQ-04 | 71 | `IssueInvoice`, `InvoiceQuery`, `DanfeXmlService`, `Billet*`, `BB*`, `Sicoob*` |
| ARCH-09 `service.purchase` → `invoice`/`billet` | ARQ-02 | 14 | `CombinedScoreCancellationService` |
| ARCH-10 `service.storage` → model/repository de domínio | STO-01 | 61 | `BilletFileStorageService`, `CombinedScorePhotoFileStorageService`, `LegacyStorageMigrationService`… |
| ARCH-11 `config` → `service` | AUD-039 | 16 | `LoginProtectionService`, `DispositivoVinculadoService`, filtros… |
| ARCH-12 `@Transactional` → HTTP externo (direto) | ARQ-01 | **2** | `IssueInvoice.issueInvoice`, `InvoiceCancelService.cancelInvoice(String,String,boolean)` — **subestima**: `BilletService.generateBillet` chama HTTP **transitivamente** (via `BilletIssue`) e só foi pego pelo teste empírico |
| ARCH-13 `jakarta.transaction.Transactional` | TRX-07 | 6 | `IssueInvoice`, `InvoiceService`, `InvoiceQuery`, `DanfeXmlService`, `InvoiceCancelService`, `FiscalNoteXmlStorageService` |

**Leitura:** o ArchUnit **confirma e quantifica** o diagnóstico estrutural (ciclos, `ResponseEntity` em serviço, integrações no domínio) e **acrescenta** achados novos: ciclos que **não** envolvem `purchase` (`backup↔googleauth`, `notification↔scheduler`) e o papel de **`storage`** como nó que fecha a maioria dos ciclos.

---

## 7. Problemas que precisam de validação humana

Comportamentos registrados pelos testes **como estão hoje**, mas que **não sei se são desejados**. Cada um tem um teste marcado "AMBÍGUO" (ou citado) para que a Etapa 1 saiba o que muda.

| # | Pergunta ao responsável pelo negócio | Onde está registrado |
|---|---|---|
| H-01 | Vencimento e texto da NF **devem seguir o nome do cliente** (renomear muda a regra; "INDÚSTRIA" com acento não casa)? Ou devem ser atributos do cliente? | `DueDateCalculatorCharacterizationTest.renomearClienteMudaOVencimento`, `acentoNaoCasaComARegra` |
| H-02 | **EMPLOYEE** pode cancelar NF-e, baixar boleto, cancelar agrupamento e emitir NF/boleto? (hoje pode) | `AuthorizationMatrixCharacterizationTest` (Q-03) |
| H-03 | Se o boleto foi emitido no Sicoob mas **não foi registrado localmente**, a NF deve mesmo ser cancelada automaticamente? E a mensagem deve afirmar "cancelada" mesmo se o cancelamento falhar? | `IssueInvoiceWithBilletServiceCharacterizationTest` (AUD-003) |
| H-04 | Cancelar o boleto de um agrupamento deve poder reverter outro agrupamento **PAGO** com o mesmo `seuNumero`? Existem `seuNumero` duplicados em produção? | `CombinedScoreCharacterizationTest` (AUD-004 / Q-04) |
| H-05 | `confirmarPagamento` de agrupamento **CANCELADO** e `aplicarStatus` com qualquer transição (ex.: PAGO→PENDENTE) são intencionais? | `CombinedScoreCharacterizationTest.confirmarPagamentoDeCanceladoEhPermitido`, `aplicarStatusAceitaQualquerTransicao` |
| H-06 | `GET /billet/generate/{id}` (emite boleto) pode passar a `POST`? Isso exige mudança coordenada no front | AUD-016 |
| H-07 | Rejeição da Sefaz é decidida por **substring** ("erro", "denegado", "cancelado", "rejeitado") no status. Qualquer status novo da Focus que contenha "erro" vira rejeição. É aceitável? | `IssueInvoiceCharacterizationTest.statusDeRejeicaoReconhecidosPorSubstring` |
| H-08 | Data de vencimento inválida em `generateBillet` vira "Erro ao gerar o boleto" **e dispara consulta de reconciliação** ao Sicoob. Falha **antes** do POST de NF também consulta a Focus por uma `ref` que nunca foi enviada. Intencional? | `BilletServiceCharacterizationTest.vencimentoInvalidoViraErroGenerico`, `IssueInvoiceCharacterizationTest.falhaAntesDoPostTambemTentaReconciliar` |
| H-09 | `IssueInvoice` registra no agrupamento a `ref` **devolvida pela Focus**, não a gerada localmente. Se forem diferentes, qual vale? | `IssueInvoiceCharacterizationTest.emissaoBemSucedida` |
| H-10 | Fora de `prod`, emissão/cancelamento devolvem **200 vazio** (sem erro). Isso é desejado para hml/local? | AUD-015 |
| H-11 | Quando o cancelamento da NF-e responde "PROCESSANDO", o fluxo deve esperar, abortar ou prosseguir? | AUD-013 / Q-08 |
| H-12 | A Focus NFe trata `ref` repetida como idempotente? (o retry de rede reenvia o mesmo `ref`) — **depende da documentação/contrato da Focus, não do repositório** | `FocusNfeApiClient.executeWithNetworkRetry` |

---

## 8. Arquivos criados ou modificados

**Modificado (1)**
- `Codigo/Back/pom.xml` — adicionada a dependência `com.tngtech.archunit:archunit-junit5:1.4.2` com `<scope>test</scope>` (único acréscimo; nenhuma alteração de plugin, versão ou propriedade).

**Criados — testes (11 arquivos)**
```
src/test/java/com/hortifruti/sl/hortifruti/
├── architecture/ArchitectureDiagnosticTest.java
├── config/auth/AuthorizationMatrixCharacterizationTest.java
├── config/auth/RefreshTokenServiceCharacterizationTest.java
├── service/TransactionBoundaryCharacterizationTest.java
├── service/billet/BilletServiceCharacterizationTest.java
├── service/invoice/InvoiceServiceCharacterizationTest.java
├── service/invoice/IssueInvoiceCharacterizationTest.java
├── service/invoice/IssueInvoiceWithBilletServiceCharacterizationTest.java
├── service/purchase/CombinedScoreCharacterizationTest.java
├── service/purchase/DueDateCalculatorCharacterizationTest.java
└── support/RecordingTransactionManager.java
```

**Criados — documentação (3 arquivos)**
- `docs/ANALISE_ARQUITETURAL_BACKEND_HORTIFRUTI.md` (do turno anterior; **ver nota abaixo**)
- `docs/etapa-0/RELATORIO_ETAPA_0.md` (este)
- `docs/etapa-0/ARCHUNIT_BASELINE.md` (instantâneo do relatório do ArchUnit)

**Não modificados:** todo `src/main/**`, `application*.properties`, migrations, `Dockerfile`, `docs/auditoria-backend.md`.

> **Nota sobre a análise anterior:** `ANALISE_ARQUITETURAL_BACKEND_HORTIFRUTI.md` citava "183 `@Test`"; a execução real é **180 testes** (a contagem textual incluía classes condicionais/vazias). As conclusões estruturais (ARQ-01 e ARQ-02) foram **confirmadas** por teste e ArchUnit; SEG-01 (SameSite=None + GET que emite boleto) e o `@Async` sem executor também.

---

## 9. Riscos identificados

| Risco | Probabilidade | Impacto | Observação |
|---|:-:|:-:|---|
| **Ambiente de build:** JDK 27 quebra a compilação (Lombok) | **Alta** (já ocorreu) | Médio | Qualquer dev/CI com JDK ≠ 25 falha. Fixar o JDK |
| **Lentidão da suíte:** 30 s de `sleep` real em 3 testes | Certa | Baixo | Sem `Sleeper` injetável; evita-se mexer em `main` nesta etapa |
| **Falsa sensação de cobertura:** testes com mocks não provam SQL/lock/concorrência | Média | Alto | Falta Testcontainers/H2 + os 3 testes condicionais nunca rodam sem `schema.validate.url` |
| **Testes que fixam comportamento duvidoso** (AUD-001/002/003/004) | Certa | Médio | Precisam ser **invertidos** na Etapa 1 ao corrigir, não "consertados" para passar |
| **Acoplamento dos testes à estrutura atual** (`jakarta.transaction.Transactional` por reflexão, nomes de métodos) | Média | Baixo | `InvoiceServiceCharacterizationTest` quebrará de propósito quando `InvoiceService` for refatorado |
| Mover pacotes (`billing`) quebra testes que usam `@InjectMocks` por tipo | Média | Baixo | Mover em PRs pequenos |
| ArchUnit `-Darchunit.enforce=true` ligado cedo | Baixa | Médio | Falharia o build por 26 ciclos preexistentes |
| Cobertura **ainda ausente** em extratos, pollers e `GlobalExceptionHandler` | Alta | Alto | Corrigir antes de tocar nesses fluxos |
| Tamanho do `ARCHUNIT_BASELINE.md` (≈1.470 linhas) | — | Baixo | É saída bruta; pode ser reduzido |

---

## 10. Próximos passos recomendados para iniciar a Etapa 1

**Pré-condições (resolver antes de codificar correções)**
1. **Fixar o JDK 25** no ambiente/CI (enforcer ou toolchain) — hoje o build depende de `JAVA_HOME` manual.
2. **Decidir H-01…H-12** (seção 7), principalmente H-02/H-03/H-04, pois mudam o que os testes devem afirmar após a correção.
3. **Subir infraestrutura de teste com banco real** (Testcontainers MySQL ou MySQL local via `-Dschema.validate.url`) e **executar os 3 testes condicionais** — passam a ser o único meio de provar locks e rollback-only reais.
4. **Cobrir os buracos remanescentes antes de mexer neles:** `BilletCancel`/`BilletQuery`/`SicoobOpenBilletReconciler`, `InvoiceCancelService`/`InvoiceQuery`/`DanfeXmlService`, importadores de extrato, `GlobalExceptionHandler`.

**Ordem sugerida das correções (cada uma com o teste desta etapa invertido)**

| Ordem | Mudança | Teste de caracterização que vira teste de regressão |
|:-:|---|---|
| 1 | Tornar a espera de `IssueInvoiceWithBilletService` injetável (Sleeper/Clock) | os 3 `@Tag("slow")` passam a ser instantâneos |
| 2 | **AUD-002:** salvar PDF do boleto fora da transação / `afterCommit` | `TransactionBoundary…falhaDoR2MarcaTransacaoComoRollbackOnly` passa a afirmar **COMMIT** |
| 3 | **ARQ-01 (leituras):** remover `@Transactional` de `InvoiceService.consult/download*` e de `listAllOpenBillets` | `InvoiceServiceCharacterization…conjuntoDeMetodosTransacionais` |
| 4 | **AUD-001:** persistir a revogação em transação independente | `RefreshToken…reusoForaDaJanela…` passa a afirmar `COMMIT` do `revokeAll` |
| 5 | **AUD-003:** não compensar NF quando o boleto foi emitido; devolver o resultado real do cancelamento | `IssueInvoiceWithBillet…boletoEmitido…` |
| 6 | **AUD-004:** cancelar por `id` do agrupamento | `CombinedScoreCharacterization…cancelamentoDeBoleto…` |
| 7 | **ARQ-01 (emissão):** estado "em emissão" persistido em transação curta + reconciliação (maior risco; só depois de 1–6 e de testes com banco) | `TransactionBoundary…postDaFocusNfe…` passa a afirmar **sem** transação |
| 8 | **ARQ-05:** política de cobrança por `clientId` (golden master com `DueDateCalculatorCharacterizationTest`) | idem |
| 9 | Executor `@Async` dimensionado; `GET /billet/generate` → `POST` | `AuthorizationMatrix…` (método HTTP) |

**Critério de saída da Etapa 1 sugerido:** cada item acima com (a) o teste desta etapa **invertido** de forma explícita no mesmo commit, (b) suíte completa verde, (c) ArchUnit sem **novos** ciclos (comparar com `ARCHUNIT_BASELINE.md`).

---

### Apêndice — como reproduzir

```bash
cd Codigo/Back
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home   # JDK 25 obrigatório
mvn -B test                                          # suíte completa: 314 testes
mvn -B test -Dtest='*CharacterizationTest'           # só caracterização
mvn -B test -Dtest=ArchitectureDiagnosticTest        # só ArchUnit (gera target/archunit-report/)
mvn -B test -DexcludedGroups=slow                    # pula os 3 testes de ~10 s (verificado: 311 executados)
```
