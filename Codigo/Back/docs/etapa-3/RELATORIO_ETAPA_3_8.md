# Etapa 3.8 — Hardening e fechamento das pendências da Etapa 3

Sem commit, push, merge ou PR. Nenhuma chamada a Focus, Sicoob, BB, R2, Gemini, WhatsApp, Maps, OpenWeather ou Cielo (só mocks, MockMvc e `SecurityFilterChain` real com dependências de dados simuladas).

## A. Estado inicial

| Item | Valor |
|---|---|
| Branch / HEAD | `prod` / `30ae2a207de69779900b6b8c2a8d9d88dc93b38c` |
| Git | working tree com as alterações **não commitadas da Etapa 3** (11 modificados + novos), todas preservadas |
| JDK | 25 (`openjdk@25` via `JAVA_HOME`; o `mvn` padrão usa o JDK 27) |
| Testes iniciais | 841, 0 falhas, 0 erros, 3 ignorados |
| Spotless inicial | reprovado (arquivos de teste preexistentes fora do padrão; o `check` lista só alguns por vez) |
| Etapa 2.6 presente? | **Sim.** `HEAD` é o commit `30ae2a20` ("etapa 2 fases 2.5/2.6"). Existem e passam `DependencyCycleAnalysisTest`, `TransactionBoundaryRulesTest`, `IntegrationBoundaryRulesTest`, `LoginProtectionServiceMysqlIntegrationTest`, `BilletFileStorageMysqlIntegrationTest`, `ApplicationStartupTest` (MySQL real, 145 rotas); ARCH-07 = 11 e ARCH-08 = 71 inalterados. Nada foi trocado de branch nem integrado. |

Correção ao relatório da Etapa 3: o encerramento manual com nota curta responde **400** (não 422); a tabela de pendências estava errada nesse ponto.

## B. Implementações

### 3.8.1 `@Valid` nos três endpoints
Causa: validação só no service. Diagnóstico: o front não usa `external-operations`; `tabelaPrecoClienteService.ts` lê `body.message || body.error`.
- `ResolveOperationRequest`: `@NotNull` com a mesma mensagem; o mínimo de 10 caracteres (com trim) **continua no service** (regra de auditoria). 400 e texto idênticos aos de antes.
- `ConfirmarItemTabelaPrecoRequest`: `@NotBlank("Informe o código do produto fiscal."). Antes, código ausente/branco dava **404** "Produto fiscal null não encontrado" — agora 400. Código inexistente continua 404 com a mesma mensagem.
- `DuplicarTabelaPrecoRequest`: `Integer` + `@NotNull/@Min(1)/@Max(12)` com a mensagem existente "Competência de destino inválida." (mesmo 400). Mudança real: **ano ausente** era aceito como `0`; agora é 400. Efeito colateral: com mês inválido e tabela inexistente, responde 400 antes do 404.
- `@Valid` nos três controllers; `ControllerContractRulesTest` agora exige **zero** exceções.
Testes: `RequestValidationContractTest` (7).

### 3.8.2 Frete (sem inventar regra comercial)
| Campo | Regra atual | Regra identificada | Validação | Evidência |
|---|---|---|---|---|
| `kmPerLiterConsumption` | nenhuma | **divisor** em `FreightService` (`fuelPrice.divide(km/l)`); 0 → `ArithmeticException` em todo `/distance` | `> 0` | código do cálculo |
| `monthlyHoursWorked` | nenhuma | **divisor** (`salário/horas`) | `> 0` | idem |
| todos os 12 | `NOT NULL decimal(12,4)` | máx. `99999999.9999`; acima falha na gravação | `@DecimalMax` | `schema-producao-2026-12-15.sql` |
| custos, salário, combustível | — | **sinal negativo: sem evidência** | nenhuma | — |
| percentuais (encargos, adm., margem) | — | teto de 100 ou margem negativa: **sem evidência** | nenhuma | — |
| `fixedFee` | — | idem | nenhuma | — |
Decisão pendente do negócio: se negativos/zero são válidos (ex.: margem negativa, taxa fixa 0) e se percentuais têm teto. Os testes registram que **não** foram restringidos. Atenção de UX: o front envia `0` quando um campo vira NaN; um campo vazio em km/l ou horas agora é recusado (400), em vez de gravar um divisor zero que derrubaria o cálculo; a tela mostra a mensagem genérica de falha. Testes: `FreightConfigDtoValidationTest` (5) + 1 em `DistanceControllerContractTest`.

### 3.8.3 `BackupController`
Causa: `catch (Exception)` devolvia `"Erro: " + e.getMessage()` com 500, e o service concatenava `e.getMessage()` arbitrário.
- Controller sem try/catch; falhas vão ao `GlobalExceptionHandler`.
- `BackupService`: data ilegível → `InvalidRequestException` (400) com mensagem fixa; qualquer outra falha → `BackupException("Erro ao processar a solicitação de backup.")`, causa preservada e logada com stack (`BackupException.logStackTrace`).
- `FileUploader`: o caminho do arquivo saiu das mensagens ao cliente (vai só para o log).
- Sucesso e o sentinela de autorização (resposta 200 com a URL do Google) **inalterados**.
- Front: `backupService.startBackup` passou a ler `message` do JSON de erro (antes repassava o corpo bruto); `useBackup` já exibia `error.message`.
Testes: `BackupControllerCharacterizationTest` (6; o teste do prefixo `"Erro:"` foi substituído por falha conhecida, inesperada sem vazamento, período inválido e sentinela), `BackupServiceCharacterizationTest` (+1, 1 reescrito).

### 3.8.4 Erros da Cielo
Os três handlers locais foram movidos para o `GlobalExceptionHandler`. O corpo agora é `{error, message, timestamp, requestId}` **mais** os campos funcionais (`erros[]` no 422, `precisaConfirmar` nos 409) e o alias legado **`mensagem`** (= `message`), porque `cieloService.ts` ainda lê `mensagem`. Status inalterados (422/409/409); o front **não foi alterado**. Remover `mensagem` fica para quando o front passar a ler `message`. Testes: `CieloRecebimentoControllerContractTest` (5), 3 em `GlobalExceptionHandlerClassificationTest`.

### 3.8.5 `IllegalArgumentException`
Varredura: os únicos pontos em que a entrada do cliente virava `IllegalArgumentException` não capturada eram `NotificationController` (valor monetário e canal) e a validação de página/tamanho; `Role.fromString` não tem uso; os demais (`MtlsRestTemplateFactory`, `FileUploader`, `WhatsAppService`, `CieloDinheiro`, parsers, `PdfCreate`, `FocusNfeApiClient`) são estado interno/integração e já eram capturados ou são bugs.
- Criada `InvalidRequestException` (400, "Erro de validação": mesmo corpo de antes). Migrados `NotificationController` (2) e `PageRequests` (mensagens em português).
- **Removido** o `@ExceptionHandler(IllegalArgumentException)`: agora cai no 500 genérico, sem expor a mensagem. Risco residual: uma `IllegalArgumentException` de biblioteca causada por entrada do cliente que eu não tenha achado passará a ser 500 em vez de 400 (visível no log com `requestId`).
Testes: 4 em `GlobalExceptionHandlerClassificationTest`, `PageRequestsTest`.

### 3.8.6 `timestamp` e `requestId` — **implementado**
Não havia filtro nem MDC. `RequestIdFilter` (UUID por requisição, **nunca** aceita `X-Request-Id` do cliente, MDC limpo em `finally`, também como atributo da requisição para o redispatch assíncrono, header `X-Request-Id`). Corpo de erro: `{error, message, timestamp, requestId}`; `logging.pattern.level=%5p [%X{requestId:-}]`. O front só lê `error`/`message` (verificado em `tabelaPrecoClienteService.ts`, `cieloService.ts`, `backupService.ts`, `sanitizeErrorMessage.ts`), então os campos extras são aditivos. Limite: erros produzidos dentro da cadeia de segurança têm o header mas o corpo próprio (`{"erro": ...}`). Testes: `RequestIdFilterTest` (4), `GlobalExceptionHandlerClassificationTest`, e `requestIdNaCadeiaReal` na cadeia real.

### 3.8.7 Segurança com `SecurityFilterChain` real
Ver D.

### 3.8.8 `testDatabaseStorageAlert`
Sem consumo no front; rota só `MANAGER` (`/api/notifications/test/**` + `SecurityConfig`). **Mantido** (a matriz e a auditoria o listam; remover é decisão de produto). O cálculo saiu do controller para `DatabaseStorageAlertService#sendTestStorageAlert` e a resposta virou o record `StorageAlertTestResponse` (mesmas chaves). Achado: o endpoint comparava com **5120 MB fixos**, enquanto o alerta real usa **1024 MB** (`DatabaseStorageMonitorService`); a resposta de teste estava incoerente com o alerta. Agora usa o limite do monitor. Limites tornaram-se configuráveis (`database.storage.max-mb`, `database.storage.threshold-percent`, padrões 1024/80 = valores anteriores). **Muda no JSON:** `maxSize` `"5120 MB"` → `"1024 MB"` e o percentual. O agendamento de `checkDatabaseStorage()` **não** foi criado.

### 3.8.9 Spotless
`spotless:check` global passou (`apply` global; só formatação, imports e quebras de linha). Isso reformatou arquivos preexistentes fora do padrão: o diff tem ~90 arquivos só de formatação (a lista é `git status` menos os funcionais acima). Confirmação funcional: suíte completa verde depois do `apply`.

## C. Contratos HTTP

| Endpoint / situação | Antes | Depois | Front |
|---|---|---|---|
| Erro de qualquer endpoint | `{error,message}` | + `timestamp`, `requestId`; header `X-Request-Id` | compatível (lê só `error`/`message`) |
| `POST /backup` falha | 500 `{"message":"Erro: <msg qualquer>"}` | 500 `{error:"Erro de Backup",message:<curada>}`; inesperada: 500 genérico; data inválida: **400** | `backupService.ts` ajustado |
| `POST /backup` sucesso e URL de autorização | 200 | inalterado | — |
| Cielo 422/409 | `{mensagem,erros}` / `{precisaConfirmar,mensagem}` | + `error`, `message`, `timestamp`, `requestId`; `mensagem` mantido | sem alteração |
| `resolve-not-executed` sem `note` | 400 (service) | 400, mesma mensagem | sem consumidor |
| `confirmar` item, código ausente/branco | 404 "…null não encontrado" | **400** "Informe o código do produto fiscal." | front sempre envia código |
| `duplicar` mês inválido | 400 "Competência de destino inválida." | idêntico | — |
| `duplicar` ano ausente | aceito como 0 | **400** | front sempre envia |
| `PATCH freight-config` km/l ou horas ≤ 0, valor > 99999999.9999 | aceito (quebrava cálculo / erro de banco) | 400 | tela mostra falha genérica |
| Notificação: canal/valor inválido; página/tamanho inválidos | 400 | 400, mesma estrutura (mensagem de página/tamanho agora em português) | compatível |
| Qualquer `IllegalArgumentException` interna | 400 com texto interno | **500** genérico | compatível |
| Rota sem handler (`NoHandlerFoundException`) | 500 | 404 | — |
| `POST /api/notifications/test/database-storage-alert` | `maxSize "5120 MB"` | `"1024 MB"` (limite real) | sem consumidor |
Rotas: 145 = 145 (golden). JSON de sucesso, datas e valores monetários: inalterados.

## D. Segurança

`SecurityFilterChainRealTest` (35 testes): **reais** `SecurityConfig` (matchers, CORS, stateless, method security), `SecurityFilter`, `DeviceTokenAuthFilter`, `RateLimitingFilter`, `TokenConfiguration` + `TokenBlocklist` (JWT HS256 assinado com segredo de teste), `RequestIdFilter`, `GlobalExceptionHandler`, firewall do Spring e controllers. Simulados só `UserRepository`, `DeviceTokenValidator` e serviços.
Cobertura: público x protegido; **401 x 403** (sem token = 403; token inválido/expirado/outro segredo/outro emissor/revogado = 401; sem permissão = 403 com JSON padrão); token por Bearer e por cookie; usuário removido (403); banco indisponível (503, sem vazar texto); EMPLOYEE x MANAGER (matcher e `@PreAuthorize`); catch-all; troca de senha obrigatória (403 `PASSWORD_CHANGE_REQUIRED`, exceto `/auth/me` e `PUT /users`); Origin forjada; dispositivo (só `POST /api/compras/notas/capturas`; nunca herda o acesso do dono; token revogado e dono removido = 401); 12 caminhos alternativos (`//`, `/./`, `;`, `%2F`, `%00`, maiúsculas, `..`, `.json`, etc.) sem 2xx; HEAD; rate limit (11ª = 429); `requestId`; ausência de vazamento.
Mutação: abrir o catch-all (`permitAll`) derruba 2 testes; configuração restaurada (idêntica). Enfraquecer só a regra de `/users/**` não derruba nada porque `@PreAuthorize` também protege (defesa em profundidade).
Achados (comportamento atual, **não** alterado): (1) anônimo recebe 403, não 401 (sem entry point); (2) o `SecurityFilter` só ignora token inválido em `/auth`, `/auth/refresh`, `/auth/logout`; em `/actuator/health`, `/backup/oauth2callback` e `/auth/me` um token inválido anexado dá 401; (3) GET com `Origin` não permitida também é recusado pelo `CorsFilter` (403, "Invalid CORS request") antes do `SecurityFilter`; (4) o corpo dos erros do filtro é `{"erro": ...}` e a mensagem de troca de senha usa `mensagem`, diferentes do padrão `{error,message}`.
Não coberto: contêiner servlet real e `JWT` emitido pelo fluxo de login real (`AuthController`), que depende do banco.

## E. Qualidade
- `mvn -B test` (JDK 25): **910 testes, 0 falhas, 0 erros, 3 ignorados** (mesmos 3: `SchemaValidationTest`, `CombinedScoreStatusHistoryIntegrationTest`, `LegacyStorageMigrationIntegrationTest`).
- Novos: 69 (841 → 910), sendo 35 de cadeia de segurança real; mais 4 testes existentes ajustados por mudança deliberada de contrato (`BackupControllerCharacterizationTest`, `BackupServiceCharacterizationTest`, `NotificationControllerStorageAlertTest`, `AuthorizationMatrixCharacterizationTest` só o construtor) e os da Etapa 3 (`PageRequestsTest`, `ControllerContractRulesTest`). Nenhum teste removido ou ignorado.
- `ApplicationStartupTest` (MySQL 8.4 real, contexto completo com o novo filtro): passa, 145 rotas.
- Regras arquiteturais: todas aprovadas; ARCH-07 = 11, ARCH-08 = 71.
- `spotless:check` global: aprovado.
- Frontend: não há `node_modules` nem runner de testes no repositório; a única alteração (`backupService.ts`) foi revisada por leitura e não foi executada.

## F. Pendências

| Item | Por que não resolvido | Risco | Decisão necessária | Etapa |
|---|---|---|---|---|
| Sinal/teto de campos de frete (custos, percentuais, taxa fixa) | sem regra comercial | médio | negócio define limites | 4 ou decisão de produto |
| Remover alias `mensagem` da Cielo | depende de trocar `cieloService.ts` | baixo | ajustar front | 4 |
| Corpo dos erros da cadeia de segurança (`{"erro"}`/`mensagem`) fora do padrão; front depende de 401/403 | mudar exige coordenar front (`fetchInterceptor`, `AuthContext`) | baixo | padronizar | 4 |
| Anônimo = 403 (sem 401) e token inválido em rota pública = 401 | comportamento que o front usa | médio | decisão de contrato de sessão | 4 |
| Endpoint de teste de alerta e agendamento de `checkDatabaseStorage()` | decisão de produto/operação (frequência, multi-instância) | baixo | manter, remover ou agendar | produto |
| `IllegalArgumentException` de biblioteca por entrada do cliente que não foi mapeada | sem como provar ausência | baixo | observar logs de 500 por `requestId` | contínuo |
| Login ponta a ponta (JWT emitido pelo `AuthController`) com banco real | fora do escopo | baixo | teste de integração com MySQL | 4 |
| Pendências da Etapa 2 (Sicoob S1–S5, ARCH-07/08, AUD-044) | exigem homologação/decisão | — | ver relatório da Etapa 2 | — |
| `NotificationController` ainda concentra parse de dinheiro/canal | baixo ganho | baixo | — | — |

## G. Estado final do Git
Branch `prod`; HEAD inicial = final = `30ae2a207de69779900b6b8c2a8d9d88dc93b38c`. **Sem commit, push, merge ou PR.** 111 arquivos modificados em relação ao HEAD (≈90 só de formatação do Spotless, o restante funcional da Etapa 3 e 3.8, incl. `application.properties` e o front `services/backupService.ts`) e 18 entradas novas não rastreadas (arquivos e pastas): `RequestIdFilter`, `InvalidRequestException`, `PageRequests`, `StorageAlertTestResponse`, `StorageAlertTestResult`, `docs/etapa-3/`, e os novos testes (`SecurityFilterChainRealTest`, `RequestIdFilterTest`, `RequestValidationContractTest`, `PaginationContractTest`, `ControllerContractRulesTest`, `GlobalExceptionHandler*`, `PageRequestsTest`, `controller/cielo/`, `controller/freight/`, `dto/`, `mapper/`). Nada em `pom.xml` ou migrations.
