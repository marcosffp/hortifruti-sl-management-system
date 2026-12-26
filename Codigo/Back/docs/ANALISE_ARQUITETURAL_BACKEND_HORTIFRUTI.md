# Análise Arquitetural Independente — Backend Hortifruti SL

> Branch analisada: `menhaden` (HEAD `418142a2`). Escopo: `Codigo/Back` (Java 25, Spring Boot 4.1.0, JPA/Hibernate, MySQL, Flyway, MapStruct, Lombok).
> Nenhum arquivo de código, banco ou configuração foi alterado. Este documento é o único artefato produzido.

---

## 1. Resumo executivo

O backend é um **monólito em camadas técnicas** (`controller / service / repository / model / dto / config / exception`), com **517 classes** (~38 mil linhas) e **31 classes de teste** (183 `@Test`). Ele sustenta um domínio de complexidade real: agrupamento de compras, NF-e (Focus NFe), boleto (Sicoob, mTLS), extratos (BB/Sicoob), recebimentos Cielo, extração de notas por IA (Gemini), backup no Google Drive, notificações por e-mail/WhatsApp e tempo real via WebSocket.

**Veredicto geral:** a base é *melhor do que a média* de sistemas desse porte e tem sinais claros de maturidade (travas pessimistas, reconciliação após timeout, eventos de domínio no agregado principal, handler único de exceções, `open-in-view=false`, Flyway). **Os problemas não estão nas camadas básicas; estão nas fronteiras entre domínios e na integração com sistemas externos.** O backend não precisa de reescrita, de Clean Architecture completa nem de microsserviços. Precisa de **quatro correções estruturais pontuais** e de **fronteiras de módulo explícitas**.

### Os 6 achados mais relevantes

| # | Achado | Classe |
|---|---|---|
| ARQ-01 | Chamada HTTP externa (NF-e, timeout de leitura 100 s, com retry) executada **dentro** de `@Transactional` que segura `SELECT … FOR UPDATE` e uma das 10 conexões do pool | Problema comprovado |
| ARQ-02 | Ciclos entre pacotes: `purchase ↔ invoice` e `purchase ↔ billet`; `CombinedScore` (em `purchase`) é o centro de gravidade que todos os demais precisam importar | Problema comprovado |
| ARQ-03 | `CombinedScore` acumula três ciclos de vida (pagamento, boleto, NF-e) como flags booleanas + `String`s no mesmo agregado; 22 métodos em `CombinedScoreService` replicam “busca por id ou lança exceção” | Risco arquitetural |
| ARQ-04 | Integrações externas sem fronteira: serviços de negócio conhecem `Map<String,Object>` do Sicoob, `JsonNode` da Focus e `RestTemplate`; **nenhuma** interface/porta, nenhum circuit breaker, retry só em um cliente | Risco arquitetural |
| ARQ-05 | Regras comerciais por cliente codificadas em `static` (`ClientBusinessRules`, chaveadas pelo **primeiro nome** do cliente) | Problema comprovado |
| ARQ-06 | Cobertura de testes inversa ao risco: **zero** testes para emissão de NF-e, boleto, extratos, segurança e controllers | Problema comprovado |

### Recomendação central

Evoluir para um **monólito modular** *sem trocar de stack e sem mover tudo de uma vez*: (1) tirar I/O externo das transações; (2) extrair de `purchase` o núcleo `CombinedScore` num módulo próprio (`billing`/`faturamento`) que `invoice` e `billet` consomem e que **não** os conhece; (3) introduzir **portas** apenas para as integrações que têm risco real de troca ou de teste (Focus NFe, Sicoob/BB); (4) padronizar o contrato de erro e a estratégia de testes nesses fluxos. O restante (controllers, mappers, handler de erros) deve ser **preservado**.

---

## 2. Escopo e metodologia

### 2.1 O que foi examinado

- **Mapeamento quantitativo** (contagem de classes/linhas por camada, fan-out por construtor, imports cruzados entre pacotes, uso de `@Transactional`, `catch (Exception)`, `@Async`, `@Scheduled`, `@EventListener`, timeouts).
- **Leitura integral** dos fluxos críticos: `IssueInvoice`, `IssueInvoiceWithBilletService`, `InvoiceService`, `FocusNfeApiClient`, `BilletService`, `BilletIssue`, `BilletHttpClient`, `CombinedScoreService`, `CombinedScoreCancellationService`, `CombinedScore`, `ClientBusinessRules`, `PurchaseService`, `PurchaseProcessingService`, `GeminiExtractionService` (trecho de retry), `SecurityConfig`, `GlobalExceptionHandler`, `BBStatementService`, `MtlsRestTemplateFactory`, `InvoiceController`, `TabelaPrecoClienteController`.
- **Leitura parcial** (assinaturas e cabeçalhos): `CieloProcessador`, `UserInitializer`, `NotificationCoordinator`, `InvoiceQuery`, `DanfeXmlService`, mappers, repositórios de `CombinedScore`.
- **Configuração:** `application.properties`, `lombok.config`, `pom.xml`.

### 2.2 Fluxos seguidos de ponta a ponta

1. **Emissão de NF-e:** `InvoiceController` → `InvoiceService` → `IssueInvoice` → `CombinedScoreService`/`ClientService` → `FocusNfeApiClient` → Focus NFe → `CombinedScore.registrarNota`.
2. **NF-e + boleto:** `IssueInvoiceWithBilletService` → `InvoiceService` + `BilletService` → `BilletIssue` → `BilletHttpClient` → Sicoob.
3. **Criação de agrupamento:** `CombinedScoreService.createCombinedScore` → repositórios → `GroupedProductService` → `CombinedScorePhotoService`.
4. **Cancelamento em cascata:** `CombinedScoreCancellationService`.
5. **Importação de extrato BB:** `BBStatementService`.
6. **Upload de compra por PDF / extração por IA:** `PurchaseService` → `PurchaseProcessingService`; `GeminiExtractionService`.

### 2.3 Limitações (honestidade metodológica)

- Não executei a aplicação, o banco nem os testes; **nenhuma afirmação sobre comportamento em produção** (latência real, frequência de timeouts, tamanho do pool sob carga) foi verificada — onde há inferência, ela está marcada como **Hipótese**.
- Não li todas as 517 classes. Cielo, backup/Google Drive, WhatsApp, clima/frete e `tabelapreco` foram inspecionados apenas por estrutura. Achados nessas áreas devem ser validados.
- Existe um relatório prévio em `docs/auditoria-backend.md` (1.658 linhas). **Foi propositalmente não usado como fonte** para manter a avaliação independente; o cruzamento entre os dois documentos é recomendado como Fase 0.
- Métricas de acoplamento foram obtidas por análise textual de `import`/campos `final`, não por ferramenta de análise estática (ArchUnit/jdeps); servem como indicadores, não como medida exata.

---

## 3. Caracterização do backend atual

| Aspecto | Observado |
|---|---|
| Estilo | Monólito, API REST, stateless (JWT em cookie), 1 processo |
| Linguagem/Framework | Java 25, Spring Boot 4.1.0 (Jackson 2 e 3 coexistindo — ver §10) |
| Persistência | JPA + MySQL; Flyway (37 migrações); `open-in-view=false`; Hikari com `maximum-pool-size=10` |
| Segurança | Spring Security, JWT (`java-jwt`), refresh token com hash, lockout, rate limit (Bucket4j), `DeviceTokenAuthFilter`, `@EnableMethodSecurity` (102 `@PreAuthorize` em controllers) |
| Integrações | Focus NFe, Sicoob (boleto/extrato, mTLS), Banco do Brasil (extrato, mTLS), Cielo (arquivos), Gemini, OpenWeather, Google Maps/Drive/Gmail, SendGrid/SMTP, UltraMsg (WhatsApp), Cloudflare R2 (S3) |
| Assíncrono | `@EnableAsync` + `@Async` em 7 pontos (pollers de NF, notificações em massa, extração de nota); `@Scheduled` em 2 pontos (`RateLimitingFilter`, `RefreshTokenCleanupService`); **sem** fila/mensageria |
| Mapeamento | MapStruct (9 mappers) + DTOs como `record`; ~43 pontos com `new XResponse(...)` manual em services |
| Erros | `DomainException` abstrata (status, título, severidade) + `GlobalExceptionHandler` |

### Distribuição por camada

| Camada | Arquivos | Linhas | Observação |
|---|---:|---:|---|
| `service` | 183 | 23.820 | 63 % do código — onde mora o domínio |
| `config` | 42 | 4.040 | contém clientes HTTP, `UserInitializer` (416 linhas), `FocusNfeApiClient` |
| `model` | 59 | 3.177 | entidades |
| `controller` | 26 | 2.624 | finos (média ~100 linhas) |
| `dto` | 115 | 1.647 | `record`s |
| `exception` | 38 | 1.127 | |
| `repository` | 38 | 833 | |

**Leitura:** a distribuição é saudável para uma aplicação orientada a serviços. A anomalia não é o tamanho, é **o que está em `config`**: clientes de API externa (`FocusNfeApiClient`, `BilletHttpClient`, `BBExtratoClient`, `SicoobExtratoClient`, `OpenWeatherClient`) vivem ao lado de `@Configuration` — ver ARQ-04.

---

## 4. Arquitetura e organização dos pacotes

### 4.1 Estrutura real

```
com.hortifruti.sl.hortifruti
├── controller/<domínio>/   ← por camada técnica, subdividido por domínio
├── service/<domínio>/      ← idem
├── repository/<domínio>/
├── model/<domínio>/
├── dto/<domínio>/
├── exception/<domínio>/
├── config/<integração|segurança>/
├── mapper/ util/ tools/
```

É uma **organização “camada primeiro, domínio depois”** (package-by-layer com sub-pacotes por domínio). Domínios: `purchase`, `invoice`, `billet`, `finance` (`bb`, `sicoob`, `transaction`), `cielo`, `notification`, `storage`, `backup`, `product`, `climate`, `freight`, `user`, `device`, `dashboard`, `realtime`, `googleauth`, `scheduler`.

### 4.2 Avaliação

**Pontos positivos (verificados)**
- Cada camada tem sub-pacotes por domínio — a navegação é razoável.
- `CombinedScore` referencia o cliente por **`Long clientId`**, não por `@ManyToOne` — decisão que reduz acoplamento de entidades (vale replicar).
- Há `README.md` por pacote (documentação local).

**Pontos problemáticos**
- Package-by-layer **não impede** acessos cruzados: qualquer `service/X` pode importar qualquer `repository/Y` ou `model/Z`. Não há nada (módulo, visibilidade, teste de arquitetura) que proíba isso — as dependências são hoje “o que o desenvolvedor lembrou”.
- Domínios muito desiguais convivem no mesmo nível: `purchase` tem 28 classes de service diretas + `tabelapreco`, e concentra o núcleo financeiro (`CombinedScore`) *e* fluxos periféricos (captura por celular, Gemini, tabela de preços, conversão de caixas, PDF de fotos).
- `service/storage` (infra genérica R2) importa **entidades e repositórios de 4 domínios** (`finance`, `invoice`, `purchase`, `billet`): a “infraestrutura” depende do domínio, invertendo o sentido esperado.

### 4.3 Comparação crítica de estilos de organização

| Alternativa | Ajuste ao projeto | Comentário |
|---|---|---|
| **Package-by-layer (atual)** | Funciona hoje | Sem barreiras; cresce com acoplamento invisível |
| **Package-by-feature/domínio (módulos)** | **Melhor encaixe** | Mantém Spring/JPA/MapStruct; permite visibilidade package-private e testes de arquitetura |
| **Modular Monolith (Spring Modulith ou convenção + ArchUnit)** | **Recomendado** | Mesmo deploy, fronteiras verificáveis |
| **Hexagonal em todo o sistema** | Excessivo | A maior parte é CRUD/relatório; custo > benefício |
| **Hexagonal só nas integrações voláteis** | **Recomendado** | Portas para Focus NFe, Sicoob, BB, armazenamento |
| **Clean Architecture completa** | Não recomendado | Camada de entidades de domínio separadas das JPA dobraria o código sem dor equivalente |

---

## 5. Análise de acoplamento e coesão

### 5.1 Dependências por construtor (fan-out)

Medido pela contagem de campos `private final` injetados:

| Classe | Dependências | Avaliação |
|---|---:|---|
| `IssueInvoice` | 10 (incl. campos não-injetados) | Moderado; ver ARQ-01 |
| `BilletService` | 10 | **Alto**: faz facade + orquestração + resposta HTTP |
| `PurchaseService` | 9 | Alto; mistura 4 casos de uso |
| `CapturaNotaPendenteService`, `SicoobStatementService`, `BBStatementService`, `CieloPersistenciaService` | 8 | Aceitável para orquestradores |
| restantes | ≤ 7 | Saudável |

**Conclusão:** o fan-out *absoluto* é baixo para um sistema desse porte — ninguém tem 20+ dependências. **O acoplamento problemático não é quantitativo; é direcional.**

### 5.2 Dependências entre domínios (service → service)

Contagem de imports entre sub-pacotes de `service` (direção A → B):

| Origem → Destino | Imports | Leitura |
|---|---:|---|
| `invoice → purchase` | 17 | `invoice` depende do núcleo (`CombinedScoreService`, `ClientService`, `ClientBusinessRules`) |
| `purchase → storage` | 7 | esperado |
| `billet → purchase` | 7 | idem |
| **`purchase → invoice`** | **4** | **inversão: o núcleo conhece NF-e** |
| **`purchase → billet`** | **1** | **inversão** |
| `finance → storage` | 5 | esperado |
| `backup → googleauth/finance/purchase/scheduler` | 8 | backup lê todo mundo (aceitável) |

Os dois pares `purchase ↔ invoice` e `purchase ↔ billet` formam **ciclos entre pacotes**. O código admite isso explicitamente:

> `CombinedScoreCancellationService` — *“Vive fora de CombinedScoreService para evitar dependência circular, já que InvoiceService/BilletService já dependem dele.”*

O ciclo foi **contornado no nível de classe** (criando um serviço extra), mas continua existindo no nível de pacote: `service/purchase/CombinedScoreCancellationService` importa `service/invoice.*` e `service/billet.*`, enquanto `invoice` e `billet` importam `service/purchase.*`. Isso confirma o diagnóstico do §5.3.

### 5.3 Baixa coesão: o pacote `purchase`

`service/purchase` contém, lado a lado, responsabilidades com razões de mudança distintas:

| Grupo | Classes | Razão de mudar |
|---|---|---|
| Compras e itens | `PurchaseService`, `PurchaseProcessingService`, `InvoiceProductService` | Regras de compra |
| **Faturamento/agrupamento** | `CombinedScore*` (9 classes), `GroupedProductService`, `DueDateCalculator`, `ClientBusinessRules` | Regras financeiras e comerciais |
| Cliente | `ClientService`, `ClienteMatchingService`, `ClientAddressParser` | Cadastro |
| IA/captura | `GeminiExtractionService`, `CapturaNotaPendenteService`, `CapturaExtracaoAsyncService`, `NotaUploadService` | Fornecedor de IA, UX de captura |
| Preços | `tabelapreco/*`, `ProdutoMatchingService` | Back-office de preços |
| Utilidades | `BrazilianHolidays`, `PurchasePhotosPdfGenerator` | — |

Os **domínios que mais mudam por motivos fiscais/financeiros (faturamento)** estão misturados com cadastro de clientes e extração por IA. Isso é a principal **baixa coesão** do backend, e é a causa do ciclo.

### 5.4 `CombinedScore` como agregado multi-ciclo (ARQ-03)

Em `model/purchase/CombinedScore.java`, o mesmo agregado rastreia:
- **Pagamento:** `status`, `confirmedAt`, `dueDate`
- **Boleto:** `hasBillet`, `ourNumberSicoob`, `yourNumber`
- **Nota fiscal:** `hasInvoice`, `invoiceRef`
- **Composição:** `groupedProducts`, `periodStart/End`, `totalValue`

Pontos a favor (verificados): o agregado **já tem comportamento** — `abrir()`, `registrarBoleto()`, `registrarNota()`, `registrarCancelamentoDoBoleto()`, `registrarCancelamentoDaNota()`, `aplicarStatus()`, `mudarStatus()` — com `@Setter(AccessLevel.NONE)` nos campos de estado e publicação de `CombinedScoreStatusChanged` via `AbstractAggregateRoot`. Isso **é** modelagem de domínio de verdade e está acima do que a maioria dos projetos Spring faz.

Pontos de atenção:
- `status` (enum com `CANCELADO_BOLETO`, `CANCELADO_NOTA_FISCAL`, …) e as flags `hasBillet`/`hasInvoice` **codificam a mesma informação duas vezes**; as invariantes entre eles vivem em `registrarCancelamentoDoBoleto/Nota` e em `aplicarStatus` (que zera `hasBillet` só para um dos status). Qualquer novo meio de cobrança (PIX, cartão) multiplica os estados do enum: o modelo **não escala por adição**.
- `totalValue` e `setConfirmedAt/setDueDate/setTotalValue` ainda têm setters públicos; `recalculateTotal` em `CombinedScoreService` altera `totalValue` por fora do agregado.

### 5.5 `CombinedScoreService` — coesão

22 métodos públicos (≈515 linhas). Olhando o *propósito* dos métodos, não o tamanho:

- **Casos de uso de agrupamento:** `createCombinedScore`, `createWildcardCombinedScore`, `confirmPayment`, `cancelPayment`, `recalculateTotal`
- **Reações a eventos externos:** `updateStatusAfterBilletCancellation`, `updateStatusAfterInvoiceCancellation`, `clearInvoiceAfterRejection`, `updateStatusFromBilletReconciliation`
- **Consultas para outros módulos:** 9 métodos `find*` / `list*` / `getCombinedScoresWithInvoice` / `findAllConfirmedBetween` / `findAllOpenBillets`…
- **Passagem pura (passthrough):** `save`, `findById`, `updateStatus`

Isto **não** é uma “God class” por tamanho, mas é um **ponto de acoplamento por conveniência**: `invoice`, `billet`, `dashboard` e `backup` chamam `combinedScoreService.*` para operações que são, na prática, “o que o repositório já faz” (o próprio comentário de `updateStatus` diz: *“Ponto único de escrita de status usado por outros domínios … para não precisarem acessar CombinedScoreRepository diretamente”*). O service virou um **repositório com um nome diferente**.

**Veredito sobre classe grande:** dividir `CombinedScoreService` por tamanho **não** é a solução. A solução é separar (a) comandos do agrupamento, (b) consultas usadas por outros módulos (ver §18), (c) reações a eventos externos (candidatas a *application events*).

---

## 6. Análise de Controllers

**Veredito: a camada está boa. Não mexer, salvo duas exceções.**

Evidências (leitura de `InvoiceController`, `PurchaseController`, `TabelaPrecoClienteController` e métricas globais: 26 controllers, 2.624 linhas):

- Controllers delegam a um service e retornam `ResponseEntity<DTO>`; a maior parte tem 1–5 linhas por endpoint.
- Autorização por método com `@PreAuthorize` (102 ocorrências) e regra central em `SecurityConfig`, com o catch-all deliberadamente restritivo (`anyRequest().hasAnyRole("EMPLOYEE","MANAGER")`) para impedir que `ROLE_DEVICE_CAPTURE` alcance endpoints novos.
- Tratamento de exceção centralizado em `GlobalExceptionHandler`.

**Desvios encontrados**

| ID | Problema | Local | Classe |
|---|---|---|---|
| CTR-01 | Controller retorna **entidade JPA** `TabelaPrecoCliente` em `listarPorCliente`, consultando o **repositório diretamente** | `controller/purchase/TabelaPrecoClienteController.java` (`listarPorCliente`, campo `tabelaPrecoClienteRepository`) | Problema comprovado |
| CTR-02 | 10 controllers importam `model.*`; metade apenas por `User` (principal autenticado) — aceitável; `PurchaseController` recebe `Purchase` (entidade) do service e a converte em DTO | `PurchaseController.createManualPurchase`, `updatePurchaseDate` | Oportunidade |
| CTR-03 | Javadoc órfão: o comentário de “Cancela a NF-e pela referência” está colado em cima de `annulInvoice` (aparentemente resíduo de refatoração) | `InvoiceController` ~linha 99 | Oportunidade (documentação enganosa) |
| CTR-04 | `CieloRecebimentoController` e `BackupController` montam corpos de erro manualmente com `e.getMessage()`, fora do `GlobalExceptionHandler` | `controller/cielo/CieloRecebimentoController.java:75,88,96`; `controller/backup/BackupController.java:35` | Problema comprovado |

**Impacto de CTR-01:** a resposta acompanha qualquer alteração do schema da entidade e, dependendo do relacionamento, pode disparar lazy loading fora de transação (com `open-in-view=false` isso gera `LazyInitializationException`, não vazamento — o que é um bom *fail-safe*, mas confirma a fragilidade).

**Alternativa considerada:** criar uma camada “facade/application service” entre controller e service — **rejeitada**: os controllers já são finos, a camada seria passthrough.

---

## 7. Análise de Services

### 7.1 Camadas semânticas

Há cinco *naturezas* de classe misturadas sob o rótulo `@Service`/`@Component`, sem distinção de pacote:

| Natureza | Exemplos | Observação |
|---|---|---|
| Casos de uso (aplicação) | `IssueInvoice`, `BilletService.generateBillet`, `CombinedScoreService.createCombinedScore`, `CombinedScoreCancellationService` | Orquestram, controlam transação |
| Serviços de domínio / regra pura | `DueDateCalculator`, `ClientBusinessRules`, `CieloProcessador`, `TransactionCategoryClassifier`, `NotaConsistenciaChecker` | Sem I/O — **bem testáveis** |
| Gateways de integração | `FiscalNoteFocusNfeClient`, `BilletIssue`, `BilletQuery`, `BilletCancel`, `TransactionBBApiService` | Falam HTTP/JSON |
| Geradores de documento | `BBExtratoPdfGenerator`, `IcmsPdfGenerator`, `*ExcelGenerator`, `CsvGeneratorService` | Infra de saída |
| Repositórios disfarçados | `InvoiceQuery`, `BilletQuery`, `BilletInfoCombinedAndClient`, parte de `CombinedScoreService` | Passthrough |

Não crio camadas novas por causa disso: a **separação de naturezas já existe de fato** em várias partes (`Cielo*` e `DueDateCalculator` são puros; `FiscalNote*` isolam a Focus). O que falta é **nomear e proteger** isso, não inventar `DomainService`/`ApplicationService` formais.

### 7.2 Services que são apenas intermediários

| Classe | Evidência |
|---|---|
| `InvoiceService` | 100 % delegação: cada método chama uma única linha em `IssueInvoice`/`InvoiceQuery`/`DanfeXmlService`/`InvoiceCancelService`/`FiscalNoteXmlStorageService`/`CombinedScoreService`, cada um envolvido em `@Transactional` |
| `BilletService.findAllPendingWithBilletByClient` / `findAllPendingByClient` | Repassa para `CombinedScoreService` sem lógica |
| `BilletService.issueCopy/cancelBillet/cancelBilletByNumber/…` | Embrulha cada chamada em `withSicoobGuard` — esta é a única lógica agregada |

Há, portanto, **três níveis** para emitir uma NF: `InvoiceController → InvoiceService → IssueInvoice → FocusNfeApiClient`. Os dois do meio têm razão de existir apenas parcialmente (ver ARQ-01 — `InvoiceService` impõe uma transação que *não deveria existir*).

### 7.3 Chamadas em cascata e fluxos longos

`IssueInvoiceWithBilletService.issueInvoiceAndBillet`:
1. emite NF (`invoiceService.issueInvoice`, transação própria);
2. **bloqueia a thread** em `Thread.sleep(10_000)` × até 12 tentativas aguardando o número da NF;
3. baixa DANFE e XML (2 chamadas Focus);
4. gera boleto (`billetService.generateBillet`, outra transação com `FOR UPDATE`);
5. em qualquer falha, cancela a NF (compensação).

Tem boa intenção (compensação, reconciliação, mensagens que dizem ao operador *não* reemitir), mas é uma **saga implícita escrita como código imperativo com `sleep`**, executada numa thread do executor `@Async` por até ~2 min. Funciona para o volume atual; é o ponto menos escalável do sistema (ver §13/§14).

### 7.4 Duplicação

- `BBStatementService` (242 linhas) e `SicoobStatementService` (194 linhas) são **estruturalmente paralelos** (guarda de ambiente, validação de período, consulta de último extrato, geração de PDF/Excel, persistência R2, import). Após normalizar os nomes (`BB`/`Sicoob`), restam ~237 linhas de diff num arquivo de ~240 — ou seja, a similaridade textual não é literal, mas o *esqueleto* é igual (Template Method em potencial).
- `BBStatementService` importa `SicoobExtratoFormatUtil` (e 6 classes de geração/relatório do BB também): **um banco depende de utilitário nomeado com outro banco** — coesão/nomenclatura incorreta (o util é, na prática, “formatador comum de extratos”).
- Construção de `Response` manual repetida: ~43 ocorrências de `new XResponse(...)` em services, em paralelo a 9 mappers MapStruct (ex.: `CombinedScoreService.getGroupedProductsByCombinedScoreId` e `listOpenInvoiceOnlyScores` montam DTOs à mão).

### 7.5 Métodos com mais de uma responsabilidade

`BilletService.generateBillet` (≈85 linhas dentro de um lambda de `withSicoobGuard`): trava, valida duplicidade, resolve cliente, altera vencimento, monta requisição, emite, reconcilia em falha, registra localmente, armazena PDF e monta resposta HTTP. É o método mais denso do sistema. **Não é mau código** (os comentários explicam cada decisão com precisão), mas **mistura** regra de negócio, orquestração de integração e formatação de resposta HTTP (`ResponseEntity<byte[]>` retornado por **service**). Retornar `ResponseEntity` de service é um vazamento de camada web.

---

## 8. Análise das entidades e regras de domínio

### 8.1 O que está bem

- `CombinedScore` é um **agregado de verdade**: estado protegido por `@Setter(AccessLevel.NONE)`, transições nomeadas em português do negócio, histórico por evento de domínio (`CombinedScoreStatusChanged` → `CombinedScoreStatusHistoryRecorder`, na mesma transação, o que garante auditoria atômica). Existe `CombinedScoreDomainTest`.
- Referência por id (`clientId`) em vez de navegação reduz a superfície de lazy loading.

### 8.2 O que não está

- **35 de 59** entidades/models têm `@Setter`/`@Data` (verificado por contagem de arquivos). O padrão “bom” de `CombinedScore` é a exceção, não a regra.
- `Client` é um **bean de configuração fiscal e comercial** (campos `variablePrice`, `onlyBillet`, `requiresPurchaseProof`, `stateIndicator`, `cideCode`, `document`, `stateRegistration`) com `@OneToMany List<Purchase> purchases` — navegação bidirecional para a coleção potencialmente maior do sistema.
- Regras de negócio **por cliente** estão em **código estático**, não no modelo (ARQ-05):
  ```java
  // service/purchase/ClientBusinessRules.java
  private static final Map<String, ClientRule> RULES_BY_NAME = new HashMap<>();
  static {
    RULES_BY_NAME.put("LLINEA", new ClientRule(20, WeekendAdjustment.PREVIOUS_THURSDAY, false,
            "Numerações AF: {dadosAdicionais}"));
    RULES_BY_NAME.put("APTA",      new ClientRule(15, WeekendAdjustment.PREVIOUS_FRIDAY, false, null));
    RULES_BY_NAME.put("INDUSTRIA", new ClientRule(20, WeekendAdjustment.NEXT_FRIDAY,     false, null));
    RULES_BY_NAME.put("ROCA",      new ClientRule(15, WeekendAdjustment.NONE,            true,  null));
  }
  ```
  e é consumida assim em `IssueInvoice.buildInvoiceRequest`:
  ```java
  String firstName = client.getClientName().split("\\s+")[0].toUpperCase().trim();
  ClientBusinessRules.ClientRule clientRule = ClientBusinessRules.getRuleForCnpjClient(firstName);
  ```
  O identificador de negócio é **o primeiro nome do cliente** (o próprio comentário diz *“EXATAMENTE como está no banco”*). Renomear um cliente no cadastro **muda silenciosamente** a data de vencimento e o texto da nota. Um novo cliente com regra exige **deploy**. Isto é a fonte mais provável de bug de negócio silencioso do sistema.

### 8.3 Quando comportamento na entidade e quando serviço

| Regra | Onde deveria estar | Justificativa |
|---|---|---|
| Transições de status do agrupamento | **Entidade** (já está) | Invariante sobre o próprio estado |
| `recalculateTotal` (soma dos itens) | **Entidade** (`CombinedScore.recalcularTotal()`) | Depende só de `groupedProducts` |
| Vencimento por cliente e regra de nota | **Entidade/Value Object do cliente** (`PoliticaDeCobranca`), persistido | Hoje depende do nome |
| Reconciliação com Sicoob/Focus | **Serviço** | Depende de I/O externo |
| Criação com checagem de duplicidade entre compras | **Serviço** | Depende de repositórios |

Não recomendo DDD tático para as demais entidades: `Transaction`, `Statement`, `Cielo*`, `ClimateProduct` são dados/relatórios, e o setter é aceitável nesses casos.

---

## 9. DTOs, contratos e mapeamento

### 9.1 Evidências

- **115 DTOs como `record`** (imutáveis, sem lógica) — padrão correto.
- 9 mappers MapStruct, com `unmappedTargetPolicy = IGNORE` (verificado em `CombinedScoreMapper`).
- **18 DTOs importam `model.*`** — nos casos verificados são **enums** (`Role`, `Status`, `Bank`, `Category`, `StatusCaptura`…), exceto:
  - `dto/finance/NewTransactionData` importa a entidade `Statement` (documentado como uso interno).
- **`TabelaPrecoClienteController` expõe a entidade** (CTR-01).

### 9.2 Problemas

| ID | Problema | Evidência | Classe |
|---|---|---|---|
| DTO-01 | **Enums de domínio no contrato público** (`Status` do agrupamento, `Category`, `Role`) — renomear um enum interno quebra clientes. `Status` tem valores como `CANCELADO_NOTA_FISCAL`, que são detalhe interno | `dto/purchase/CombinedScoreResponse`, `PurchaseResponse` | Risco arquitetural |
| DTO-02 | `unmappedTargetPolicy = IGNORE` silencia campos novos: adicionar um campo à entidade ou ao DTO **não gera erro de compilação** | `mapper/*` | Risco arquitetural |
| DTO-03 | **Contratos externos sem modelo próprio:** o fluxo Sicoob passa por `Map<String,Object>` (`BilletService.issueBilletAndExtractResponse`, `updateCombinedScoreWithBilletData` faz `(String) responseBody.get("nossoNumero")`), a Focus por `JsonNode` + `objectMapper.treeToValue(..., InvoiceResponse.class)` com o mesmo `InvoiceResponse` devolvido ao front | `service/billet/BilletService.java`, `service/billet/BilletIssue.java:115–128`, `service/invoice/IssueInvoice.java:80–81` | Problema comprovado |
| DTO-04 | `InvoiceResponse` é **ao mesmo tempo** payload de entrada da Focus e resposta da API do Hortifruti: uma mudança no JSON da Focus vira mudança na API pública | `IssueInvoice` → `InvoiceController` | Risco arquitetural |
| DTO-05 | `Map<String,String>` como corpo de erro, construído em `GlobalExceptionHandler.errorResponse` — contrato informal (`error`, `message`, às vezes `retryAfter`, `mensagem`) | `exception/GlobalExceptionHandler.java`; `CieloRecebimentoController` usa `mensagem` | Problema comprovado |
| DTO-06 | Dois `ObjectMapper` locais não gerenciados pelo Spring (`new ObjectMapper()` em `IssueInvoice`, `FocusNfeApiClient`, `BilletIssue.createBilletJson`) — configurações do Jackson do Boot (módulos, `FAIL_ON_UNKNOWN_PROPERTIES`) **não se aplicam**; `FocusNfeApiClient` só funciona porque lê campos soltos | `IssueInvoice:34`, `FocusNfeApiClient:32`, `BilletIssue:93` | Problema comprovado |

> Observação sobre Jackson: o comentário em `GeminiExtractionService` documenta que o Spring Boot 4 usa Jackson 3 (`tools.jackson`) no `RestTemplate`, mas o código do projeto usa Jackson 2. O sistema contorna o problema trafegando `String`. É uma solução correta e consciente, mas é uma **dívida de migração** que contamina cada cliente HTTP.

---

## 10. Integrações externas

### 10.1 Panorama

| Integração | Cliente | Transporte | Timeout | Retry | Isolamento |
|---|---|---|---|---|---|
| Focus NFe | `config/FocusNfeApiClient` | `RestTemplate` (JSON como `String`) | connect 10 s / **read 100 s** | 1 tentativa extra em `ResourceAccessException` | Parcial: `FiscalNoteFocusNfeClient` existe, mas `IssueInvoice`/`InvoiceQuery`/`DanfeXmlService` usam `FocusNfeApiClient` direto |
| Sicoob boleto | `config/billet/BilletHttpClient` (mTLS) | `RestTemplate` | response 30 s (compartilhado em `MtlsRestTemplateFactory`) | refresh de token e 1 retry em 401 | `BilletIssue/Query/Cancel` → `Map<String,Object>` |
| Sicoob extrato | `config/sicoob/SicoobExtratoClient` | idem | idem | — | `TransactionSicoobApiService` |
| BB extrato | `config/bb/BBExtratoClient` | idem (cert **compartilhado** com Sicoob) | idem | — | `TransactionBBApiService` |
| Gemini | `GeminiExtractionService` (em `service/purchase`) | `RestTemplate` | `timeoutMs` configurável | backoff exponencial **só em 503** | **Cliente HTTP, regras de negócio e construção de schema no mesmo arquivo de 737 linhas** |
| WhatsApp | `service/notification/whatsapp/WhatsAppService` | `RestTemplate` | (herdado) | — | — |
| E-mail | `EmailSender` (**única interface** do projeto) | SendGrid/SMTP | configurável | — | **Bom exemplo de porta** |
| R2 | `R2StorageService` | AWS SDK v2 | SDK | SDK | Concreto, injetado em ~10 classes |

### 10.2 Achados

**INT-01 — Ausência de resiliência estrutural** *(Risco arquitetural)*
Não há `Resilience4j`, `@Retryable`, `@CircuitBreaker` nem `@TimeLimiter` (busca textual no código). O que há são retries artesanais, cada um com regra diferente:
- Focus: **retry cego para qualquer `ResourceAccessException`**, inclusive no `POST` de emissão. O comentário justifica (*“não são retentados erros HTTP 4xx/5xx … repetir poderia duplicar o efeito”*), mas um **timeout de leitura** também é `ResourceAccessException`: a Focus pode ter recebido a emissão e o retry reenvia o mesmo `ref` — o que é **seguro porque a `ref` é gerada pelo chamador** (idempotência por chave, boa decisão) e porque `IssueInvoice` reconcilia depois. O desenho é correto; o problema é que a correção depende de um comentário e de a Focus tratar `ref` repetido como idempotente (**Hipótese: validar com a documentação da Focus**).
- Sicoob: retry apenas em 401 (renovação de token).
- Gemini: retry apenas em `503`.

**INT-02 — Contratos externos misturados à regra de negócio** *(Problema comprovado)*
Ver DTO-03/DTO-04. O serviço de negócio sabe que o Sicoob devolve `resultado.pdfBoleto`, `nossoNumero`, `seuNumero`; que a Focus devolve `status` com strings como `"erro_autorizacao"`, `"denegado"`, `"cancelado"` (`IssueInvoice.isRejectedStatus` faz `normalized.contains("erro") || …`).

**INT-03 — Controle de fluxo por texto de mensagem** *(Problema comprovado)*
```java
// service/notification/NotificationService.java:123
if (e.getMessage() != null && e.getMessage().contains("Autorização")) { ... }
// service/invoice/DanfeXmlService.java:130
if (e.getMessage().contains("processando") || e.getMessage().contains("não disponível")) { ... }
```
Decisões de fluxo dependem de **texto de erro em português** produzido em outro ponto do código ou na API externa. Qualquer ajuste de redação quebra o comportamento sem erro de compilação.

**INT-04 — Cliente HTTP e regra de negócio no mesmo componente (Gemini)** *(Oportunidade de melhoria)*
`GeminiExtractionService` tem 737 linhas misturando: montagem do request/schema JSON do Gemini (`buildRequestBody`, `buildResponseSchema`, `buildNotaSchema`), retry/backoff, parsing, **sanitização**, **enriquecimento com catálogo de produtos** (`enriquecer*`), **aplicação de preço oficial** (`aplicarPrecoOficial`) e **heurística de qualidade** (`extracaoSuspeita`, `pontuacaoDaExtracao`). Trocar o fornecedor de IA exigiria desmontar o arquivo. O corte natural é: `GeminiClient` (HTTP/schema) ↔ `NotaExtractor` (porta) ↔ `NotaEnricher` (domínio).

**INT-05 — Certificado mTLS compartilhado entre bancos** *(Risco arquitetural)*
O próprio código documenta: *“rotacionar esse certificado para uma integração (ex.: BB) afeta a outra (Sicoob/Billet) também”* (`MtlsRestTemplateFactory`). É um acoplamento **operacional** deliberado e documentado — não é bug; é uma dependência a monitorar.

**INT-06 — Clientes externos em `config/`** *(Oportunidade de melhoria)*
`config` mistura `@Configuration` (beans) com clientes de integração (`FocusNfeApiClient`, `BilletHttpClient`, `BBExtratoClient`, `OpenWeatherClient`, `SicoobToken`, `BBToken`) e até inicializadores de dados (`UserInitializer` 416 linhas, `FiscalProductInitializer`). “Config” virou “infra”.

### 10.3 Testabilidade e troca de fornecedor

**Cenário: trocar a Focus NFe por outro provedor fiscal.**
Classes tocadas (verificadas): `FocusNfeApiClient`, `FiscalNoteFocusNfeClient`, `IssueInvoice`, `InvoiceQuery`, `DanfeXmlService`, `FiscalNoteXmlStorageService/Store`, `FiscalNoteIssuancePoller`, `FiscalNoteCancellationPoller`, `InvoiceCancelService`, `InvoiceAnnulmentService`, `InvoicePayload`/`AnnulmentInvoicePayload` (payload em formato Focus), `ReportTaxService`, e todos os DTOs `dto/invoice/**`. **~15–20 classes**, incluindo regras (`isRejectedStatus`) e DTOs expostos ao front. Hoje a troca **não** é isolada.

**Cenário: adicionar um segundo banco emissor de boletos.** `BilletFactory`, `BilletIssue`, `BilletQuery`, `BilletCancel`, `BilletHttpClient`, `SicoobToken`, `BilletConstants` e **os campos `ourNumberSicoob`/`yourNumber` do `CombinedScore`** — o nome do banco está **na entidade**.

**Avaliação de Adapter/Port:** compensa para (1) fiscal e (2) cobrança, onde a mudança é plausível *e* o fluxo é crítico. **Não compensa** para OpenWeather, Distance Matrix, WhatsApp e SendGrid/SMTP (este já tem porta).

---

## 11. Modularização e dependências

### 11.1 Grafo atual (resumido)

Ver §18.1 (diagrama). Resumo dos problemas verificados:

1. **Ciclos:** `purchase ⇄ invoice`, `purchase ⇄ billet`.
2. **Infraestrutura dependendo de domínio:** `storage → {finance, invoice, purchase, billet}` (repositórios e entidades de cada um).
3. **Domínio dependendo de infraestrutura concreta:** `purchase`, `finance`, `invoice` e `billet` injetam `R2StorageService` (classe concreta) diretamente.
4. **Dependência de `config` por `service`:** `IssueInvoice` importa `config.FocusNfeApiClient`; `BilletService` importa `config.sicoob.SicoobEnvironmentGuard`.
5. **Utilitário com nome de domínio errado:** `finance.SicoobExtratoFormatUtil` usado por BB.
6. **“Guard” de ambiente replicado por integração:** `BBEnvironmentGuard`, `SicoobEnvironmentGuard`, `NotificationEnvironmentGuard` — três classes com o mesmo papel (no-op fora de produção).

### 11.2 Fronteiras que fazem sentido (descobertas, não presumidas)

| Módulo candidato | Conteúdo | Fundamentação |
|---|---|---|
| **Cadastro** (`client`) | `Client`, `ClientService`, matching, endereço | Consumido por todos; não depende de ninguém |
| **Compras** (`purchase`) | `Purchase`, `InvoiceProduct`, captura, PDF de fotos | Origem dos dados |
| **Faturamento** (`billing`) | `CombinedScore`, `GroupedProduct`, vencimento, regras de cobrança, cancelamento | Núcleo; todos os documentos se penduram nele |
| **Fiscal** (`invoice`) | Focus NFe, XML/DANFE, anulação, relatório ICMS | Depende de *Faturamento* |
| **Cobrança** (`billet`) | Sicoob, reconciliação | Depende de *Faturamento* |
| **Financeiro** (`finance`) | Extratos BB/Sicoob, transações, relatórios, macro | Independente de faturamento |
| **Recebíveis de cartão** (`cielo`) | Parser, processador, persistência | **Já** é razoavelmente autocontido |
| **Plataforma** | storage, notificação, backup, googleauth, realtime, segurança | Infra transversal |
| **Auxiliares** | clima, frete, produtos fiscais, dashboard | Periféricos |

Esses nove blocos **existem de fato** nos pacotes atuais; o trabalho é **mover `CombinedScore*` para fora de `purchase`** e **inverter** as duas setas problemáticas.

---

## 12. Tratamento de erros

### 12.1 O que está bem

- **`DomainException` abstrata + `GlobalExceptionHandler`**: o próprio Javadoc registra a unificação de ~25 handlers em um (`handleDomainException`). O nível de log decorre de `isSevere()`/`logStackTrace()` na exceção. Padrão bem executado.
- `AccountLockedException` mantém resposta indistinguível de senha errada (boa prática anti-enumeração).
- Tratamento específico para `AccessDeniedException` lançada por `@PreAuthorize` (que não passa pela cadeia de filtros) e para `DateTimeException` (entrada inválida → 400).

### 12.2 Achados

| ID | Problema | Evidência | Classe |
|---|---|---|---|
| ERR-01 | **133** `catch (Exception …)` no código; concentrados nos fluxos de integração (`InvoiceAnnulmentService` 6, `InvoiceQuery` 5, `FiscalNoteFocusNfeClient` 5, `FocusNfeApiClient` 5, `PurchaseProcessingService` 4, `IssueInvoice` 4) | busca textual | Risco arquitetural |
| ERR-02 | **Todas** as falhas de um fornecedor viram **a mesma** exceção de domínio com status fixo: `BilletException` → `400 BAD_REQUEST` com título “Erro na Integração com Sicoob” para **qualquer** causa (timeout, 401, 500 do banco, JSON inválido). Falha de **terceiro** reportada como erro de **cliente** | `exception/billet/BilletException.java` | Problema comprovado |
| ERR-03 | Dupla/tripla embalagem de exceção que perde contexto: `BilletHttpClient` → `BilletException` → `BilletIssue` (`catch (Exception e)` → `new BilletException("Erro inesperado…")`) → `BilletService` (`catch (Exception issueError)` → `CombinedScoreException("Erro ao gerar o boleto: " + msg)`) | `BilletIssue:40-47`, `BilletService:246-257` | Problema comprovado |
| ERR-04 | Controle de fluxo por `getMessage().contains(...)` (ver INT-03) | `NotificationService:123`, `DanfeXmlService:130` | Problema comprovado |
| ERR-05 | `GlobalExceptionHandler.errorResponse` usa `Map<String,String>`; sem `code` estável legível por máquina (só `error` = título em português) | handler | Oportunidade |
| ERR-06 | `System.out.println` com **senha temporária** do usuário `admin` em log de stdout | `config/UserInitializer.java:354–358` | Problema comprovado (segurança/observabilidade) |
| ERR-07 | `new RuntimeException/IllegalStateException/IllegalArgumentException` genéricos: 29 ocorrências; `IllegalArgumentException` tem handler que devolve **400** com a mensagem — **qualquer** `IllegalArgumentException` vinda de biblioteca (ex.: de uma lib de PDF) vira 400 | handler + busca | Risco arquitetural |

### 12.3 Estratégia proposta

Três famílias de exceção, **sem criar dezenas de classes**:

```
DomainException (já existe)
 ├── RegraDeNegocioException     → 409/422   (agrupamento já tem boleto, cliente inativo…)
 ├── RecursoNaoEncontradoException → 404
 └── IntegracaoExternaException   → 502/503/504 + campo `fornecedor`, `retryable`, `causaOriginal`
         ├── FornecedorIndisponivel (timeout/5xx)
         └── FornecedorRejeitou     (4xx com código do fornecedor)
```
`BilletException`/`InvoiceException`/`GeminiExtractionException`/… passam a **estender `IntegracaoExternaException`** (mantendo nomes e pacotes). O handler continua único; só muda o mapeamento de status. Isso corrige ERR-02 e dá a INT-03 um campo estruturado (`retryable`) no lugar do texto.

---

## 13. Transações e consistência

### 13.1 Panorama

- `@Transactional`: Spring (`org.springframework.transaction.annotation`) na maioria; **`jakarta.transaction.Transactional` em 6 arquivos do pacote `invoice`** (`IssueInvoice`, `InvoiceService`, `InvoiceQuery`, `DanfeXmlService`, `InvoiceCancelService`, `FiscalNoteXmlStorageService`). O Spring aceita ambas, mas a versão Jakarta **não tem `readOnly` nem `timeout`** e o mesmo pacote já mistura as duas anotações sem critério — inconsistência acidental que impede, por exemplo, marcar consultas como `readOnly`.
- `spring.jpa.open-in-view=false` — correto.
- Hikari: `maximum-pool-size=10`, `leak-detection-threshold=60000`.
- Concorrência: `CombinedScoreRepository.findByIdForUpdate` (`PESSIMISTIC_WRITE`) é usado para impedir NF/boleto duplicados por duplo clique; `purchaseRepository.linkToCombinedScoreIfFree` é um `UPDATE … WHERE combined_score_id IS NULL` com checagem de linhas afetadas. **Ambos são técnicas corretas e não triviais** — denotam que o time entende o problema.

### 13.2 ARQ-01 — Chamada externa dentro de transação com trava de linha *(Problema comprovado, prioridade alta)*

Encadeamento verificado em `IssueInvoice.issueInvoice` (anotado `@Transactional`, chamado através de `InvoiceService.issueInvoice`, também `@Transactional`):

1. `combinedScoreService.findByIdForUpdate(id)` → **abre conexão e adquire lock de linha**.
2. Chamadas locais (cliente, destinatário, itens).
3. `focusNfeApiClient.sendRequest(...)` → HTTP; **read timeout 100 s**, com **uma nova tentativa** em falha de rede ⇒ até ~200 s com a conexão e o lock retidos.
4. Em falha: `tryReconcileAfterIssueFailure` faz **outra** chamada HTTP (`sendGetRequest`) **ainda dentro da transação**.
5. `updateCombinedScoreStatus` grava no mesmo contexto.

O mesmo desenho aparece em `BilletService.generateBillet` (`@Transactional` + `FOR UPDATE` + chamada Sicoob + reconciliação + upload R2).

Consequências práticas:
- Com `maximum-pool-size=10`, **10 emissões lentas simultâneas** (ou 5 NF + boleto) consomem todo o pool e **bloqueiam o resto da API** (inclusive login). A `leak-detection-threshold=60000` já é menor que o timeout de leitura da Focus: **sob lentidão da Focus, o próprio Hikari começa a registrar “leaks”**.
- A linha do agrupamento fica travada pelo tempo da chamada externa; qualquer outra operação sobre aquele agrupamento (inclusive leitura com `FOR UPDATE`) espera.
- Em falha *após* a emissão (rede cai na resposta), a transação faz rollback do `registrarNota`, mas a NF **existe na Focus**. O código **sabe disso** e trata (ver mensagens “NÃO gere uma nova nota”), mas a **janela de inconsistência é criada pela própria fronteira transacional**.
- `InvoiceService` ainda envolve em `@Transactional` métodos como `downloadDanfe`, `downloadXml` e `consultInvoice`, que fazem **somente** chamada HTTP — abrem uma transação (e provavelmente adquirem conexão ao primeiro acesso JPA) sem necessidade.

**Alternativa de correção (a mais simples, sem mensageria):** separar em três passos com transações curtas e um *registro de intenção*:

```
T1 (curta):  lock → valida → gera `ref` → grava "NF_EM_EMISSAO(ref)" → commit (libera lock)
   HTTP:     Focus.POST(ref)                      ← sem transação
T2 (curta):  lock → registrarNota(ref) | descartar → commit
```
A `ref` já é gerada pelo chamador, então o passo T1 só **persiste** o que hoje existe apenas em memória. Isso também elimina a “reconciliação manual” descrita nos comentários: uma NF “em emissão” sem confirmação é encontrada por um job (`FiscalNoteIssuancePoller` já existe) que consulta a Focus pela `ref`. **O repositório já contém 80 % da infraestrutura** (poller, `ref` idempotente, reconciliação).

### 13.3 Outros achados

| ID | Problema | Local | Classe |
|---|---|---|---|
| TRX-01 | `PurchaseService.processPurchaseFile` (`@Transactional`) chama `PurchaseProcessingService.processPurchaseFile` (também `@Transactional`) — transação redundante; ambos fazem extração de PDF (CPU/IO) dentro da transação | `service/purchase/PurchaseService.java:56`, `PurchaseProcessingService.java:28` | Oportunidade |
| TRX-02 | `CombinedScoreService.createCombinedScore` chama `combinedScorePhotoService.generatePhotosPdfIfNeeded` (gera PDF e grava no R2 — ver nome de classe `CombinedScorePhotoFileStorageService`) **dentro** da transação de criação; falha de R2 desfaz o agrupamento | `CombinedScoreService:151` | Risco arquitetural (**validar** — não li `CombinedScorePhotoService`) → Hipótese |
| TRX-03 | `BilletService.listAllOpenBillets` (`@Transactional`) chama `sicoobOpenBilletReconciler.reconcileOpenScores` (HTTP em lote ao Sicoob) dentro de transação | `BilletService:102` | Problema comprovado (mesma natureza que ARQ-01; consulta, sem lock) |
| TRX-04 | Não há **eventos pós-commit**: o `CombinedScoreStatusChanged` usa `@EventListener` (síncrono, mesma transação — **intencional e documentado** para a auditoria). Mas nenhum evento usa `@TransactionalEventListener(AFTER_COMMIT)` para efeitos externos (notificar, subir PDF) | `CombinedScoreStatusHistoryRecorder` | Oportunidade |
| TRX-05 | Cancelamento em cascata (`CombinedScoreCancellationService`) **conscientemente** não usa transação global (justificado no Javadoc: passos externos são irreversíveis) — correto, mas depende de “releitura” manual do agregado após cada passo; sem *estado intermediário persistido*, uma queda do processo no meio deixa NF cancelada e boleto ativo | `CombinedScoreCancellationService.cancelGrouping` | Risco arquitetural |

**Não recomendo** transações distribuídas, Outbox ou Kafka. O volume e o perfil (back-office, operador clicando) não justificam. **Um estado persistido de “em andamento” + job de reconciliação** resolve.

---

## 14. Extensibilidade e evolução

Avaliação por cenário (classes realmente tocadas, apurado pelos imports):

| Cenário | Classes afetadas | Isolável? | Solução mais simples |
|---|---|---|---|
| **Novo banco de cobrança** (ex.: outro emissor de boleto) | `Billet*` (7), `CombinedScore` (campos `ourNumberSicoob`, `yourNumber`), `BilletController`, DTOs `dto/billet`, `SicoobOpenBilletReconciler` | **Não** — nome do banco está no modelo | Porta `EmissorDeCobranca` + tabela `cobranca(combined_score_id, provedor, nosso_numero, seu_numero, status)` |
| **Novo provedor fiscal** | ~15–20 (ver §10.3) | **Não** | Porta `ProvedorFiscal` com 4 operações (emitir, consultar, cancelar, baixar documento) |
| **Novo meio de pagamento (PIX/cartão)** | `CombinedScore` (+flag + status no enum), `CombinedScoreService`, `BilletService.markBilletAsPaid`, listas de “pendentes” (`findAllOpenBillets`, `findAllOpenInvoiceOnly`…), dashboard | **Não** — modelo `hasBillet/hasInvoice` não é extensível por adição (cada meio multiplica estados) | Extrair `Cobranca`/`DocumentoFiscal` como entidades filhas do agrupamento |
| **Nova regra comercial por cliente** | `ClientBusinessRules.java` + **deploy** | Parcial | Persistir política no `Client` (ou tabela `politica_cobranca`) |
| **Novo banco de extratos** | Seguir o padrão `XStatementService` + `TransactionXApiService` + 3 geradores | **Sim, por cópia** — a duplicação BB/Sicoob é o preço | `ExtratoBancarioProvider` + `Template Method` |
| **Novo relatório** | 1 service + 1 controller | **Sim** | — |
| **Novo canal de notificação** | `NotificationChannel` (enum), `NotificationCoordinator` (branches por canal) | Parcial | Strategy por canal só quando o 3º canal aparecer |
| **Novo processo de conciliação** (ex.: conciliar Cielo × extrato) | `cielo`, `finance` independentes entre si | **Sim** | Novo serviço de domínio consumindo ambos |

**Aderência ao OCP:** onde o sistema estende por adição — `finance`, `cielo`, relatórios — está bom. Onde estende por modificação — **faturamento, fiscal, cobrança** — está acoplado ao `CombinedScore`.

---

## 15. Testabilidade

### 15.1 Dados

| Item | Valor |
|---|---|
| Classes de teste | 31 |
| `@Test` | 183 |
| Testes com contexto Spring/BD (`@SpringBootTest`/`@DataJpaTest`) | **0 encontrados** por busca textual (existem `*IntegrationTest` de nome, ver abaixo) |
| Suítes mais fortes | `Cielo*` (≈1.400 linhas), `CombinedScore*Service`, `TabelaPrecoCliente*`, `InvoiceAnnulmentService`, `CombinedScoreDomainTest`, `LegacyStorageMigration*` |

### 15.2 Cobertura inversa ao risco (ARQ-06)

**Sem nenhuma classe de teste correspondente** (verificado por listagem dos testes):
- `IssueInvoice` / `InvoiceService` / `InvoiceQuery` / `FiscalNote*Poller` / `InvoiceCancelService`
- `BilletService` / `BilletIssue` / `BilletCancel` / `SicoobOpenBilletReconciler` / `BilletHttpClient`
- `CombinedScoreService` (há testes dos serviços *satélites*, não do principal)
- `BBStatementService` / `SicoobStatementService` / `Transaction*`
- Segurança: `SecurityConfig`, `SecurityFilter`, `LoginProtectionService`, `RefreshTokenService`
- Todos os controllers (nenhum `@WebMvcTest`) — **incluindo a matriz de autorização** (quem pode chamar o quê)
- `GlobalExceptionHandler`

**Os fluxos mais caros de errar (fiscal, boleto, autorização) são exatamente os que não têm testes.** Em contrapartida, Cielo (puro e determinístico) tem cobertura densa — o esforço foi onde era mais fácil, o que é compreensível, mas deixa o risco real descoberto.

### 15.3 Por que é difícil testar hoje

- `IssueInvoice` depende da classe concreta `FocusNfeApiClient` e instancia `new ObjectMapper()` em campo — para testar é preciso `@Mock` da classe concreta; o fluxo de reconciliação (a lógica mais valiosa) só é exercitável com várias chamadas encadeadas ao mock.
- `BilletService.generateBillet` é um *lambda dentro de `withSicoobGuard`*, com `Map<String,Object>` tipado por cast — testes ficam acoplados à implementação.
- O `@Transactional` + `FOR UPDATE` só é verificável com banco real; não há infraestrutura (Testcontainers) no `pom.xml`.
- A regra “como o agrupamento reage a NF/boleto/cancelamentos” está espalhada em `CombinedScoreService` (9 métodos de reação) + entidade.

### 15.4 Estratégia recomendada (pragmática)

1. **Teste de unidade de comportamento** nos fluxos de reconciliação (`IssueInvoice` e `BilletService.generateBillet`) com fakes das portas (após ARQ-04).
2. **Testcontainers MySQL** para 3 cenários: duplo clique concorrente (lock), `linkToCombinedScoreIfFree` concorrente, rollback de `createCombinedScore`.
3. **`@WebMvcTest` + Spring Security Test** para uma **matriz de autorização** gerada a partir dos endpoints (`EMPLOYEE`/`MANAGER`/`DEVICE_CAPTURE`/anônimo × cada rota).
4. **ArchUnit** (ver §18.5) para impedir regressão de ciclos.
5. Preservar os testes de `Cielo*` como **modelo** — são determinísticos e rápidos.

---

## 16. Segurança e responsabilidades transversais

### 16.1 Pontos fortes verificados

- Política central **deny-by-default por role** (`anyRequest().hasAnyRole(...)`), com justificativa explícita para **não** usar `authenticated()` (porque `ROLE_DEVICE_CAPTURE` também autentica). Raciocínio de segurança acima da média.
- `@EnableMethodSecurity` e 102 `@PreAuthorize`.
- Filtros separados por responsabilidade: `RateLimitingFilter`, `SecurityFilter` (JWT), `DeviceTokenAuthFilter`; `LoginProtectionService` (lockout progressivo), `RefreshTokenService` + `TokenHasher`, `TokenBlocklist`.
- Tokens OAuth do Google criptografados (`TokenEncryptionService`).
- WebSocket com ticket de uso único (`RealtimeTicketService`).
- Segredos vêm de variáveis de ambiente (`application.properties` usa `${…}`), `.env.example` presente.
- CORS restrito a `frontend.url` e `backend.url`.

### 16.2 Achados

| ID | Problema | Evidência | Classe |
|---|---|---|---|
| SEG-01 | `csrf.disable()` + autenticação por **cookie** + **`auth.cookie.samesite=None`** em produção (`application-prod.properties:21`; o padrão é `Lax`). Com `SameSite=None` o navegador envia o cookie em requisições entre sites; a defesa passa a depender só de CORS. Agrava: há **`GET` com efeito colateral** — `GET /billet/generate/{id}` **emite um boleto** (`BilletController:27`). Um link/`<img>` em outro site, aberto por usuário logado, pode disparar a emissão (CORS não impede o *envio* de um GET simples). Não há token anti-CSRF | `SecurityConfig`, `application-prod.properties`, `BilletController` | Problema comprovado (P1; mitigação mínima: `POST` + checagem de `Origin`/`Sec-Fetch-Site`) |
| SEG-02 | Autorização **dupla e dispersa**: parte em `SecurityConfig` (matchers por prefixo) e parte em 102 `@PreAuthorize`; endpoints fiscais/financeiros destrutivos (`DELETE /invoices/{ref}/cancel`, `POST /invoices/{ref}/annul` é MANAGER mas o cancelamento não) dependem do catch-all (`EMPLOYEE` **ou** `MANAGER`). O comentário do `SecurityConfig` reconhece que *“boletos, NF-e, financeiro … contam só com esta regra central”* | `InvoiceController.cancelInvoice` (sem `@PreAuthorize`), `SecurityConfig` | Problema comprovado (decisão consciente, mas sem teste que a fixe — ver ARQ-06) |
| SEG-03 | **Auditoria só no agrupamento** (`CombinedScoreStatusHistory`). Cancelamento de NF-e, anulação, confirmação de pagamento manual e exclusão de usuário não registram *quem* executou (exceto via log) | busca por tabelas de histórico | Hipótese (não li todos os services) |
| SEG-04 | `UserInitializer` imprime a senha do admin inicial em `System.out` (ERR-06) e cria dados de exemplo (≈250 linhas de `createSampleProducts`) **dentro de `config`** | `config/UserInitializer.java:98–345, 354–358` | Problema comprovado |
| SEG-05 | `@EnableAsync` sem executor próprio e **sem** `spring.task.execution.*` em nenhum perfil (verificado em `src/main/resources`). Vale o executor padrão do Spring Boot (`applicationTaskExecutor`: core 8, fila ilimitada — comportamento padrão, não configuração do projeto). Os pollers de NF, o fluxo NF+boleto (`Thread.sleep` até ~2 min), notificações em massa e extração de notas por IA **dividem as mesmas threads** | `HortifrutiSlApplication`, `IssueInvoiceWithBilletService`, `*Poller` | Risco arquitetural |
| SEG-06 | Logs: mensagens de `RestClientException` do `RestTemplate` carregam a URL completa; para chamadas com segredo em query (se houver) isso vaza em log — **não verifiquei** uso de segredo em URL | — | Hipótese |

> **SEG-05:** oito fluxos `NF + boleto` simultâneos ocupam todo o executor padrão e atrasam qualquer outro trabalho assíncrono. O número exato (8) vem do padrão do Spring Boot; confirmar no ambiente real (Fase 0.2).

---

## 17. Problemas e oportunidades identificados

Legenda — **Prioridade:** P0 crítica, P1 alta, P2 média, P3 baixa · **Complexidade:** B/M/A · **Risco de regressão:** B/M/A.

| ID | Título | Prioridade | Tipo | Complexidade | Regressão |
|---|---|:-:|---|:-:|:-:|
| **ARQ-01** | Chamada externa dentro de transação com `FOR UPDATE` (NF-e, boleto, conciliação) | P0 | Problema comprovado | M | M |
| **ARQ-02** | Ciclos `purchase ⇄ invoice/billet`; faturamento dentro de `purchase` | P1 | Problema comprovado | M–A | M |
| **ARQ-03** | `CombinedScore` multi-ciclo (flags + enum) não extensível por adição | P2 | Risco arquitetural | A | A |
| **ARQ-04** | Integrações sem porta; contratos externos soltos (`Map`, `JsonNode`) | P1 | Risco arquitetural | M | M |
| **ARQ-05** | Regras comerciais por *primeiro nome* do cliente em `static` | P1 | Problema comprovado | B | B |
| **ARQ-06** | Sem testes em NF-e, boleto, extratos, segurança, controllers | P0 | Problema comprovado | M | — |
| **INT-01** | Sem resiliência estruturada (retry/CB/timeouts divergentes) | P2 | Risco arquitetural | M | B |
| **INT-03/ERR-04** | Controle de fluxo por texto de exceção | P2 | Problema comprovado | B | B |
| **ERR-02/03** | `BilletException` = 400 para falha de terceiro; re-embrulho perde contexto | P2 | Problema comprovado | B | B |
| **TRX-03** | Conciliação em lote Sicoob dentro de `@Transactional` | P1 | Problema comprovado | B | B |
| **TRX-05** | Cancelamento em cascata sem estado intermediário persistido | P2 | Risco arquitetural | M | M |
| **SEG-05** | `@Async` sem executor dimensionado; `sleep` ocupa o pool | P1 | Risco arquitetural | B | B |
| **SEG-01** | `SameSite=None` + CSRF off + `GET /billet/generate` com efeito colateral | P1 | Problema comprovado | B | B |
| **CTR-01** | Controller devolve entidade e usa repositório | P2 | Problema comprovado | B | B |
| **CTR-04** | Respostas de erro fora do handler (`Cielo`, `Backup`) | P3 | Problema comprovado | B | B |
| **DTO-04** | `InvoiceResponse` serve a Focus e ao front | P2 | Risco arquitetural | M | M |
| **DTO-02** | `unmappedTargetPolicy = IGNORE` | P3 | Risco arquitetural | B | B |
| **INT-04** | `GeminiExtractionService` (737 linhas, 5 responsabilidades) | P3 | Oportunidade | M | M |
| **DUP-01** | `BB/SicoobStatementService` e geradores paralelos; util com nome do outro banco | P3 | Oportunidade | M | M |
| **SEG-02** | Autorização de operações destrutivas só pelo catch-all, sem teste | P1 | Problema comprovado | B | B |
| **ERR-06/SEG-04** | Senha do admin em `System.out`; seed de dados em `config` | P1 | Problema comprovado | B | B |
| **TRX-07** | `jakarta.transaction.Transactional` misturado com o do Spring | P3 | Problema comprovado | B | B |
| **STO-01** | `service/storage` (infra) depende de entidades de 4 domínios; `R2StorageService` concreto injetado em ~10 classes | P3 | Oportunidade | M | B |

### Fichas detalhadas dos achados de prioridade P0/P1

#### ARQ-01 — Chamada externa dentro de transação com trava de linha
1. **Prioridade:** P0 · **Tipo:** Problema comprovado
3–4. **Local:** `service/invoice/IssueInvoice.java` (`issueInvoice`), `service/invoice/InvoiceService.java` (todos os métodos), `service/billet/BilletService.java` (`generateBillet`, `listAllOpenBillets`)
5. **Métodos:** `IssueInvoice.issueInvoice`, `tryReconcileAfterIssueFailure`; `BilletService.generateBillet`, `tryReconcileAfterIssueFailure`
6. **Evidência:** `@Transactional` + `combinedScoreService.findByIdForUpdate` seguido de `focusNfeApiClient.sendRequest` (read timeout 100 s + retry) e `sendGetRequest`; `hikari.maximum-pool-size=10`.
7. **Problema:** a transação é desenhada para proteger contra duplo clique, mas segura conexão e lock durante I/O externo.
8. **Consequência:** esgotamento do pool de conexões sob lentidão do fornecedor; janela de inconsistência NF-existe/registro-não-existe.
9. **Proposta:** transações curtas (§13.2): `T1` reserva + `ref` persistida; chamada sem transação; `T2` confirma. Reutilizar `FiscalNoteIssuancePoller` para estados “em emissão”. Idem boleto com `seuNumero`.
10. **Alternativas:** (a) apenas reduzir timeouts — melhora mas não remove; (b) lock otimista com `@Version` + estado “emitindo” sem lock pessimista — **escolha preferida** (a coluna de estado já cumpre o papel); (c) lock distribuído — desnecessário.
11. **Complexidade:** Média · 12. **Regressão:** Média (é o fluxo fiscal; cobrir com testes de ARQ-06 **antes**).

#### ARQ-02 — Ciclos de pacote e faturamento dentro de `purchase`
**Local:** `service/purchase/CombinedScoreCancellationService.java` (importa `service.invoice.*`, `service.billet.*`) ↔ `service/invoice/*`, `service/billet/*` (importam `service.purchase.CombinedScoreService`, `ClientService`, `ClientBusinessRules`, `ClientAddressParser`).
**Proposta:** mover `CombinedScore*`, `GroupedProduct*`, `DueDateCalculator`, `ClientBusinessRules` para um módulo `billing` (**sem** dependência para `invoice`/`billet`). `CombinedScoreCancellationService` (orquestra os três) vai para uma **camada de orquestração** acima de ambos (ou para `billing` usando **portas**: `CancelarNota`, `CancelarBoleto`, implementadas por `invoice`/`billet`).
**Alternativas:** (a) manter como está e apenas documentar — aceitável a curto prazo, mas o custo é crescente; (b) eventos de aplicação (`AgrupamentoCancelado`) — mais desacoplado, mas perde o controle sequencial exigido pelo cancelamento irreversível (**rejeitada** para este caso).
**Complexidade:** Média–Alta (mudança de pacotes: 15–30 arquivos + imports; **baixo risco funcional** se for só *move*) · **Regressão:** Média.

#### ARQ-04 — Integrações sem porta
**Proposta enxuta:** duas portas e só:
```java
// billing ou fiscal
public interface ProvedorFiscal {
  EmissaoResultado emitir(String ref, NotaFiscalDraft nota);
  StatusNota consultar(String ref);
  CancelamentoResultado cancelar(String ref, String justificativa);
  byte[] baixarDocumento(String caminho, TipoDocumento tipo);
}
public interface EmissorDeCobranca {
  BoletoEmitido emitir(BoletoDraft b);
  Optional<BoletoEmitido> buscarPorSeuNumero(Long clienteId, String seuNumero);
  byte[] segundaVia(String nossoNumero);
  void cancelar(String nossoNumero);
}
```
Implementações `FocusNfeProvedorFiscal` e `SicoobEmissorDeCobranca` encapsulam `JsonNode`/`Map`, traduzem status (`"erro_autorizacao"` → `StatusNota.REJEITADA`) e erros (→ `IntegracaoExternaException`).
**Quando não vale:** OpenWeather, Distance Matrix, UltraMsg (substituição improvável, impacto baixo).
**Custo:** ~1 semana por porta incluindo testes; **benefício** principal imediato é testabilidade da reconciliação, não troca de fornecedor.

#### ARQ-05 — Regras comerciais por primeiro nome
**Proposta:** nova tabela/colunas em `Client` (`dias_vencimento`, `ajuste_fim_de_semana`, `dias_uteis`, `texto_nota_template`) migradas via Flyway a partir dos 4 casos hoje no código; `ClientBusinessRules` vira leitura do cliente. Mantém `DueDateCalculator` (que já é puro e testável).
**Alternativa:** substituir a chave por `clientId` mantendo o mapa estático — corrige a fragilidade sem migração, mas mantém “mudança de regra = deploy” (**solução intermediária aceitável**).
**Complexidade:** Baixa · **Regressão:** Baixa **(se houver teste de caracterização do cálculo de vencimento antes — o `DueDateCalculator` não tem teste dedicado no inventário)**.

#### ARQ-06 — Cobertura inversa ao risco
**Proposta:** ver §15.4. Ordem: matriz de autorização (barato, alto retorno) → caracterização de `IssueInvoice`/`generateBillet` com mocks → Testcontainers para concorrência.
**Complexidade:** Média · **Regressão:** n/a (não altera produção).

#### SEG-02 / ERR-06
Ver tabela; ambos de **baixa complexidade**. `SEG-02`: adicionar `@PreAuthorize("hasRole('MANAGER')")` a `cancelInvoice` e outras operações destrutivas **após decisão de negócio** (o autor afirma, no próprio Javadoc, que o cancelamento é disparado por operadores); **não alterar sem confirmar com o negócio** — hoje pode ser o comportamento desejado.

---

## 18. Arquitetura proposta

### 18.1 Arquitetura atual (conforme evidências)

```mermaid
flowchart LR
  subgraph WEB[controller/*]
    C1[InvoiceController]
    C2[BilletController]
    C3[CombinedScoreController]
    C4[PurchaseController]
    C5[TabelaPrecoClienteController]
  end

  subgraph SVC_PURCHASE[service/purchase]
    CS[CombinedScoreService]
    CCS[CombinedScoreCancellationService]
    CL[ClientService]
    CBR[ClientBusinessRules<br/>static por primeiro nome]
    PS[PurchaseService]
    GEM[GeminiExtractionService<br/>737 linhas]
  end

  subgraph SVC_INVOICE[service/invoice]
    IS[InvoiceService<br/>passthrough + @Transactional]
    II[IssueInvoice<br/>@Transactional + FOR UPDATE]
    IWB[IssueInvoiceWithBilletService<br/>sleep até 2min]
  end

  subgraph SVC_BILLET[service/billet]
    BS[BilletService<br/>@Transactional + FOR UPDATE]
    BI[BilletIssue/Query/Cancel]
  end

  subgraph CFG[config/ - clientes HTTP]
    FN[FocusNfeApiClient]
    BH[BilletHttpClient]
  end

  ST[service/storage<br/>R2 + entidades de 4 domínios]
  DB[(MySQL)]
  FOCUS((Focus NFe))
  SIC((Sicoob))

  C1 --> IS --> II
  C1 --> IWB
  C2 --> BS
  C3 --> CS & CCS
  C4 --> PS
  C5 -. entidade + repositório .-> DB

  II --> CS & CL
  II --> CBR
  II --> FN --> FOCUS
  IWB --> IS & BS
  BS --> CS & CL & BI
  BI --> BH --> SIC
  CCS --> IS & BS
  CCS --> CS

  CS --> DB
  PS --> ST
  BS --> ST
  II -. "HTTP dentro da transação" .-> FOCUS
  BS -. "HTTP dentro da transação" .-> SIC

  classDef bad stroke:#c00,stroke-width:2px;
  class II,BS,CCS bad;
```

### 18.2 Principais dependências e ciclos

```mermaid
flowchart TD
  purchase -->|17 / 7| X1(( ))
  invoice -->|17| purchase
  billet -->|7| purchase
  purchase -->|4| invoice
  purchase -->|1| billet
  storage -->|importa entidades| finance
  storage --> invoice
  storage --> purchase
  storage --> billet
  finance --> storage
  billet --> storage
  invoice --> storage
  backup --> googleauth
  backup --> finance
  backup --> purchase
  dashboard --> finance
  dashboard --> purchase
  notification --> googleauth
  notification --> purchase
  style purchase fill:#fde,stroke:#c00
  style storage fill:#ffd,stroke:#c90
```
Ciclos reais (vermelho): `purchase ⇄ invoice`, `purchase ⇄ billet`. Inversão (amarelo): `storage` conhece o domínio.

### 18.3 Arquitetura proposta (monólito modular, evolutivo)

```mermaid
flowchart TB
  subgraph API[Camada web — mantida]
    CTRL[Controllers + @PreAuthorize + GlobalExceptionHandler]
  end

  subgraph CORE[Núcleo]
    CLI[client<br/>cadastro + política de cobrança persistida]
    BIL[billing<br/>CombinedScore, GroupedProduct, vencimento, cancelamento]
  end

  subgraph SAT[Satélites que consomem o núcleo]
    INV[fiscal / invoice]
    BLT[cobranca / billet]
  end

  subgraph IND[Independentes]
    PUR[purchase<br/>captura, IA, tabela de preços]
    FIN[finance<br/>extratos, transações]
    CIE[cielo]
  end

  subgraph PORTS[Portas só onde há valor]
    PF[[ProvedorFiscal]]
    EC[[EmissorDeCobranca]]
    AR[[ArmazenamentoDeArquivos]]
    EM[[EmailSender - já existe]]
  end

  subgraph ADPT[Adaptadores — infra]
    FOCUSA[FocusNfeAdapter]
    SICA[SicoobAdapter]
    R2A[R2Adapter]
  end

  CTRL --> BIL & INV & BLT & PUR & FIN & CIE
  INV --> BIL
  BLT --> BIL
  BIL --> CLI
  PUR --> CLI
  INV --> PF
  BLT --> EC
  PUR & FIN & INV & BLT --> AR
  PF -.-> FOCUSA
  EC -.-> SICA
  AR -.-> R2A

  BIL -. "AgrupamentoCancelado (evento de app, AFTER_COMMIT)" .-> INV
  BIL -. idem .-> BLT
```

**Regras de dependência** (verificáveis por ArchUnit):
1. `billing` e `client` **não importam** `invoice`, `billet`, `purchase`, `finance`.
2. `invoice` e `billet` importam `billing` (via **interface de consulta** `AgrupamentoQuery` + comandos `registrarNota/registrarBoleto`), nunca `CombinedScoreRepository`.
3. Domínios não importam **classes concretas de infra** (`R2StorageService`, `FocusNfeApiClient`); importam portas.
4. Controllers não importam `repository` nem retornam `model`.
5. Entidades só são acessadas fora do módulo dono por meio de **DTO/Query**.

### 18.4 Organização de pacotes proposta (migração incremental)

```
com.hortifruti.sl.hortifruti
├── client/        (api · domain · infra)         ← novo núcleo de cadastro
├── billing/       (api · domain · infra)         ← CombinedScore*, GroupedProduct*, DueDate, política
├── invoice/       (api · domain · infra [focus]) ← portas + adaptador Focus
├── billet/        (api · domain · infra [sicoob])
├── purchase/      (…)
├── finance/       (bb · sicoob · transaction)    ← sem alteração estrutural grande
├── cielo/ notification/ backup/ climate/ freight/ product/ dashboard/ user/
├── platform/      storage · security · googleauth · realtime · errors · http
└── shared/        util (apenas utilitários genéricos de verdade)
```
Dentro de cada módulo, *sub-pacotes por camada* (`api` = controller+DTO, `domain` = entidade+serviço+repositório, `infra` = adaptadores). **Não é Clean Architecture**: a entidade JPA continua sendo a entidade de domínio; só ganhamos *visibilidade* e *direção*.

**Alternativas de execução:**
- **Spring Modulith** (verificação de módulos e eventos): reduz custo de testes de arquitetura; é uma dependência nova. Compatibilidade com Spring Boot 4.1 **deve ser validada** antes da adoção.
- **ArchUnit + convenção** (mais simples; zero mudança de runtime): **recomendado como primeira etapa**.

### 18.5 Fluxo representativo — emissão de NF-e (proposto)

```mermaid
sequenceDiagram
  autonumber
  participant UI as Front
  participant C as InvoiceController
  participant UC as EmitirNotaUseCase (invoice)
  participant B as billing.AgrupamentoCommands
  participant P as ProvedorFiscal (porta)
  participant F as Focus NFe
  participant J as Job de reconciliação

  UI->>C: POST /invoices/issue/{id}
  C->>UC: emitir(id, dadosAdicionais)
  rect rgb(235,245,255)
    Note over UC,B: T1 — transação curta
    UC->>B: reservarEmissao(id)  (lock, valida, grava EM_EMISSAO + ref)
    B-->>UC: ref
  end
  UC->>P: emitir(ref, nota)        %% sem transação
  P->>F: POST /v2/nfe?ref=...
  alt resposta
    F-->>P: status
    P-->>UC: EmissaoResultado (domínio)
    rect rgb(235,245,255)
      Note over UC,B: T2 — transação curta
      UC->>B: confirmarNota(id, ref) | liberarAposRejeicao(id)
    end
    UC-->>C: InvoiceResponse
  else timeout / erro
    UC-->>C: 202 EM_EMISSAO (ou erro IntegracaoExterna retryable)
    J->>P: consultar(ref)  (periódico)
    J->>B: confirmarNota | liberar
  end
```
A **reconciliação** deixa de ser um bloco `catch` dentro do caso de uso e vira um estado de negócio **persistido e observável**.

### 18.6 Responsabilidades-alvo

| Elemento | Responsabilidade | Não deve |
|---|---|---|
| **Controller** | HTTP, `@PreAuthorize`, validação de entrada, DTO | Importar repository/entidade; montar erro |
| **Application service (caso de uso)** | Orquestra, define fronteira transacional **curta**, chama portas | Conter regra comercial; fazer I/O dentro de `@Transactional` |
| **Entidade/domínio** | Invariantes e transições (já há bom exemplo) | Conhecer fornecedor |
| **Porta + adaptador** | Traduz protocolo e erro do fornecedor para o domínio | Vazar `JsonNode`/`Map`/`HttpStatusCodeException` |
| **Mapper** | Conversão DTO↔entidade | `unmappedTargetPolicy = IGNORE` (usar `ERROR` nos mappers críticos) |
| **Handler de erros** | Único ponto de tradução exceção→HTTP | Receber `Map<String,String>`; usar `getMessage().contains` |

### 18.7 Estratégia de DTOs

- Manter `record`s e MapStruct.
- Enums públicos **no pacote `dto`** (ex.: `StatusAgrupamentoApi`) com *mapper explícito* do enum de domínio — isola o contrato; **só** para o `Status` do agrupamento (o enum cuja evolução é esperada).
- DTO de integração **separado** do DTO de API (`FocusNfeResponse` ≠ `InvoiceResponse`).
- `unmappedTargetPolicy = ERROR` nos mappers de `CombinedScore`, `Purchase`, `Client`.

### 18.8 Decisões que a proposta **não** toma (deliberadamente)

- Não separa entidade de domínio e entidade JPA.
- Não adota CQRS, Event Sourcing, Outbox ou mensageria.
- Não migra para microsserviços.
- Não cria `Repository` abstrato por entidade.
- Não reescreve controllers, mappers nem o `GlobalExceptionHandler`.

---

## 19. Roadmap de evolução

### Fase 0 — Diagnóstico e validação *(1–2 semanas, sem alterar produção)*

| Item | Ação | Critério de conclusão |
|---|---|---|
| 0.1 | Cruzar este documento com `docs/auditoria-backend.md` e classificar sobreposições | Tabela de correspondência |
| 0.2 | Validar hipóteses: perfil `hml`/`prod` (`spring.task.execution.*` — ausente nos perfis lidos), idempotência de `ref` na Focus, `CombinedScorePhotoService` dentro de transação (TRX-02) | Cada hipótese confirmada/refutada |
| 0.3 | Medir: duração p95/p99 de `issueInvoice` e `generateBillet`, uso do pool Hikari | Métricas Micrometer/Actuator coletadas |
| 0.4 | **Testes de caracterização** (ARQ-06 passo 1–3) | Matriz de autorização + `IssueInvoice` + `generateBillet` + `DueDateCalculator` com ≥ 1 teste por ramo de decisão |
| 0.5 | Adicionar **ArchUnit** em modo *report* (não falha ainda) | Relatório de violações versionado |

### Fase 1 — Correções estruturais prioritárias *(2–4 semanas)*

| # | Mudança | Benefício | Afeta | Cplx | Risco | Testes | Conclusão |
|---|---|---|---|:-:|:-:|---|---|
| 1.1 | **Tirar HTTP de `@Transactional`** (ARQ-01, TRX-03): `IssueInvoice`, `generateBillet`, `listAllOpenBillets`, `InvoiceService.*`; unificar em `@Transactional` do Spring | Pool protegido; menos lock | `invoice/*`, `billet/*`, `CombinedScoreService` | M | M | Concorrência (Testcontainers); falha de rede simulada | Nenhuma chamada a `FocusNfeApiClient`/`BilletHttpClient` dentro de método transacional (ArchUnit) |
| 1.2 | **Dimensionar executor `@Async`** (SEG-05) e **tornar `/billet/generate` um `POST`** (SEG-01): `ThreadPoolTaskExecutor` nomeado, separado para “fluxos longos” | Sem inanição | 1 config + `@Async("…")` | B | B | Teste de integração com `sleep` | Executores distintos para pollers e notificações |
| 1.3 | **Política de cobrança por `clientId`** (ARQ-05, passo mínimo): substituir chave de `ClientBusinessRules` | Fim da quebra por renomear | `ClientBusinessRules`, `IssueInvoice`, `DueDateCalculator` | B | B | Caracterização do vencimento | Renomear cliente não altera regra |
| 1.4 | Remover senha de `System.out` (ERR-06) e mover seed para `@Profile("local")`/Flyway | Segurança | `UserInitializer` | B | B | — | Nenhum segredo em stdout |
| 1.5 | **Mapeamento de status e hierarquia de erro de integração** (ERR-02/03/04): `IntegracaoExternaException` com `retryable`, status 502/503/504 | Erro correto ao cliente; fim de `getMessage().contains` | `exception/*`, `BilletIssue`, `FocusNfeApiClient`, `NotificationService`, `DanfeXmlService` | B–M | B | `@WebMvcTest` do handler | Zero `getMessage().contains` em fluxo |
| 1.6 | Decidir e testar autorização de operações destrutivas (SEG-02) | Segurança com evidência | `InvoiceController`, `BilletController` | B | B | Matriz de autorização | Decisão registrada (ADR) |

### Fase 2 — Melhorias de organização *(1–2 meses)*

| # | Mudança | Benefício | Cplx | Risco |
|---|---|---|:-:|:-:|
| 2.1 | **Extrair `billing` de `purchase`** (ARQ-02): mover `CombinedScore*`, `GroupedProduct*`, `DueDateCalculator`, `ClientBusinessRules`; manter nomes de classe (só *move*) | Fim dos ciclos | M–A | M |
| 2.2 | `CombinedScoreService` dividido por **papel** (comandos / consultas / reações), `recalculateTotal` → método do agregado | Coesão | M | B |
| 2.3 | `storage` com porta `ArmazenamentoDeArquivos`; repositórios de arquivo no módulo dono | Infra deixa de depender de domínio | M | B |
| 2.4 | Controller de `TabelaPrecoCliente`: DTO + service (CTR-01); `CieloRecebimento`/`Backup` → handler (CTR-04) | Contrato estável | B | B |
| 2.5 | `unmappedTargetPolicy = ERROR` nos 3 mappers centrais (DTO-02) | Falha em compilação | B | B |
| 2.6 | ArchUnit passa a **falhar o build** (ciclos, controller→repository, domínio→cliente HTTP) | Regressão impedida | B | B |

### Fase 3 — Evolução arquitetural *(2–3 meses, só após Fase 2)*

| # | Mudança | Benefício | Cplx | Risco |
|---|---|---|:-:|:-:|
| 3.1 | **Porta `ProvedorFiscal`** + adaptador Focus (ARQ-04, DTO-03/04) | Testabilidade; troca isolada | M | M |
| 3.2 | **Porta `EmissorDeCobranca`** + adaptador Sicoob; `Map<String,Object>` → tipos | idem | M | M |
| 3.3 | **Estado persistido “em emissão”** + job de reconciliação (§13.2, §18.5, TRX-05) | Elimina “reconciliação manual” | M–A | M |
| 3.4 | Eventos de aplicação `AFTER_COMMIT` para efeitos periféricos (notificação, PDF de fotos) | Falha periférica não desfaz negócio | M | B |
| 3.5 | Extrair `GeminiClient`/`NotaEnricher` (INT-04) | Separa fornecedor de regra | M | B |
| 3.6 | Resiliência padronizada (Resilience4j ou `RestClient` + interceptors): timeouts por integração, circuit breaker **apenas** em Focus/Sicoob/BB | Isolamento de falha | M | B |

### Fase 4 — Melhorias futuras *(condicionais)*

| Gatilho | Mudança |
|---|---|
| 3º meio de pagamento (PIX/cartão) | `Cobranca`/`DocumentoFiscal` como entidades filhas do agrupamento; substituir `hasBillet/hasInvoice` e os status “CANCELADO_*” compostos por estado por documento (ARQ-03) |
| 2º banco de extrato | `ExtratoBancarioProvider` + Template Method (DUP-01) |
| 2º canal de notificação além de e-mail/WhatsApp | Strategy por canal |
| Equipe > ~6 devs ou deploy independente de `cielo`/`finance` | Avaliar Spring Modulith e, só então, extração física |
| Volume de emissão que exija vazão | Fila durável (SQS/RabbitMQ) para o passo de emissão — **não antes** |

---

## 20. Riscos e impactos

| Risco | Probabilidade | Impacto | Mitigação |
|---|:-:|:-:|---|
| Refatorar emissão fiscal sem testes (Fase 1.1 antes de 0.4) | Alta se ignorar a ordem | **Alto** (NF duplicada/perdida) | **Fase 0.4 é pré-requisito**; manter `ref` idempotente; *feature flag* |
| Mover pacotes quebra *package-private*/Mockito/reflexo | Média | Baixo | Mover em PRs pequenos, um domínio por vez; `@MockitoBean` por tipo, não por nome |
| Mudança de contrato do `Status` quebra o front | Média | Médio | DTO com enum de API e mapeamento explícito; versionar |
| Migrar política por cliente muda vencimentos | Baixa | **Alto** (financeiro) | Teste de caracterização comparando saída do mapa estático e da nova fonte para todos os clientes ativos |
| Executores dedicados mudam ordem/latência de fluxos | Baixa | Baixo | Dimensionar com métricas da Fase 0.3 |
| Over-engineering (portas por reflexo) | Média | Médio (custo/complexidade) | Regra: porta só com **≥1** de: troca provável, I/O crítico, necessidade de fake em teste |
| Spring Boot 4 / Jackson 3 coexistindo | Média | Médio | Planejar migração do `ObjectMapper` local para `JsonMapper`/Jackson 3 junto com a Fase 3.1 (um cliente por vez) |
| Dependência de dois bancos no **mesmo certificado** | Baixa | Alto (indisponibilidade simultânea) | Alerta de expiração; documentar rotação (já descrito em `MtlsRestTemplateFactory`) |

---

## 21. Conclusão técnica

O backend do Hortifruti SL **não é um sistema mal arquitetado**. Ele demonstra decisões que muitos projetos equivalentes não tomam: agregado com transições nomeadas e auditoria atômica; pessimistic lock contra duplo clique; referência por `ref`/`seuNumero` gerados pelo cliente para tornar emissões reconciliáveis; estratégia de erro centralizada; política de segurança *deny-by-default* com raciocínio explícito; `open-in-view=false`; migrações versionadas; `README.md` por pacote.

Os problemas reais são **três**, e são de **fronteira**, não de camada:

1. **A fronteira transacional atravessa I/O externo** (ARQ-01) — única questão com potencial de impacto operacional imediato.
2. **A fronteira entre domínios é circular** (ARQ-02), porque o núcleo de faturamento está “hospedado” em `purchase`.
3. **A fronteira com fornecedores é difusa** (ARQ-04): contratos externos penetram regras de negócio e entidades (`ourNumberSicoob`).

Somam-se **uma fragilidade de negócio** (ARQ-05: regra por primeiro nome) e **uma lacuna de garantia** (ARQ-06: o que mais custa errar não tem testes).

**O que não fazer:** reescrever, migrar para Clean Architecture integral, criar interface para tudo, adotar microsserviços ou mensageria. Nenhuma evidência no código justifica esses custos. As intervenções recomendadas são **cirúrgicas**, **incrementais** e, em sua maioria, de **baixa complexidade** — a primeira (`1.1`) concentra o maior retorno e o maior risco e, por isso, deve ser precedida de testes (Fase 0.4).

**Resposta às perguntas orientadoras (§2 do pedido):**

| Pergunta | Resposta |
|---|---|
| Responsabilidades bem distribuídas? | Em geral sim; exceções: `purchase` (coesão baixa), `BilletService`, `GeminiExtractionService` |
| Services representam casos de uso? | Parcialmente: `IssueInvoice`, `CombinedScoreCancellationService` sim; `InvoiceService` e `CombinedScoreService` (parte) são passthrough |
| Classes que fazem coisas demais? | `GeminiExtractionService` (737 l.), `UserInitializer` (416 l., seed em `config`), `BilletService.generateBillet` |
| Classes dependem de detalhes de outras? | Sim: serviços de negócio conhecem `Map<String,Object>` do Sicoob e `JsonNode` da Focus |
| Nova funcionalidade exige mudar o que não deveria? | Em faturamento/fiscal/cobrança, sim (§14) |
| Regras de negócio concentradas? | Sim no agregado `CombinedScore` e em `Cielo*`; **não** nas regras por cliente |
| Fácil de testar? | `cielo`, `DueDateCalculator`: sim. NF-e, boleto, segurança: **não**, e sem testes |
| Trocar integração sem afetar regras? | Não para fiscal/cobrança |
| Cresce sem aumentar acoplamento? | Não enquanto `CombinedScore` for o centro obrigatório |
| Abstrações sem benefício? | Poucas; o projeto é antes **sub-abstraído** (1 interface) do que super-abstraído |

---

## 22. Referências técnicas

- Martin, R. C. — *Clean Architecture* (2017); *Clean Code* (2008); princípios SOLID e Stable Dependencies/Acyclic Dependencies Principles (cap. 14).
- Cockburn, A. — *Hexagonal Architecture (Ports & Adapters)*, 2005. <https://alistair.cockburn.us/hexagonal-architecture/>
- Evans, E. — *Domain-Driven Design* (2003); Vernon, V. — *Implementing Domain-Driven Design* (2013) — agregados, bounded contexts.
- Fowler, M. — *Patterns of Enterprise Application Architecture* (2002); *AnemicDomainModel* (bliki); *MonolithFirst* (bliki).
- Newman, S. — *Building Microservices*, 2ª ed. (2021) — quando **não** extrair serviços.
- Richardson, C. — *Microservices Patterns* (2018) — Saga (aplicada aqui como máquina de estados simples, sem orquestrador externo).
- Nygard, M. — *Release It!*, 2ª ed. (2018) — timeouts, circuit breaker, bulkhead.
- Spring Framework Reference — *Transaction Management*; `@Transactional` (Spring) vs `jakarta.transaction.Transactional`.
- Spring Boot Reference — *Task Execution and Scheduling* (`spring.task.execution.*`).
- Spring Data JPA Reference — *Locking*, *Publishing Events from Aggregate Roots* (`AbstractAggregateRoot`).
- Spring Modulith Reference — <https://docs.spring.io/spring-modulith/reference/>
- ArchUnit — <https://www.archunit.org/>
- HikariCP — *About Pool Sizing*; `leakDetectionThreshold`.
- Hibernate ORM User Guide — *Locking*, *Open Session in View*.
- MapStruct Reference — `unmappedTargetPolicy`.
- OWASP ASVS (V4 Access Control, V7 Logging) e OWASP Cheat Sheet — *CSRF Prevention*.

---

### Apêndice A — Checklist do que **não** foi verificado

- Perfis `application-prod.properties` / `application-hml.properties` (cookie, executor, JPA `ddl-auto`).
- `CombinedScorePhotoService`, `GroupedProductService`, `ClientService`, `FiscalNote*Poller`, `InvoiceCancelService` (interior).
- `service/backup/**`, `service/googleauth/**`, `WhatsAppService`, `NotificationCoordinator` (apenas assinaturas).
- `repository/**` (consultas nativas, N+1).
- Esquema do banco e índices (`db/migration`, 37 arquivos).
- Comportamento sob carga e métricas reais.

### Apêndice B — Métricas coletadas (reprodutíveis)

```
find src/main -name '*.java' | wc -l                    → 517
find src/test -name '*.java' | wc -l                    → 31
grep -c '@Test' (soma)                                  → 183
grep -rn 'catch (Exception' …                           → 133
grep -rn 'new RuntimeException|IllegalState|IllegalArg' → 29
grep -rl '@Transactional' …                             → (arquivos)  ·  jakarta.transaction.Transactional → 6
grep -rn '@PreAuthorize' controller                     → 102
grep -rl 'hortifruti.model' controller / dto            → 10 / 18
```
