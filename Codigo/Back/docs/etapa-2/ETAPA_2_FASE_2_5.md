# Etapa 2 — Fase 2.5: organização da configuração e da infraestrutura transversal

Branch `marcosffp/back-config-infra-organization` (a `backend-architecture-review` do enunciado existe como branch separada; o trabalho foi feito sobre o HEAD `cd783dec`, árvore limpa). JDK 25 (`openjdk@25`) em todas as execuções. Sem commit e sem PR.

## A. Diagnóstico — as 16 violações de ARCH-11

As 16 violações vinham de **4 classes**. Nenhuma outra classe de `config` dependia de `service..`.

| Classe | Pacote anterior | Responsabilidade real | Dependências | Destino | Violações | Risco |
|---|---|---|---|---|---:|---|
| `LoginProtectionService` | `config.auth` | Aplicação: contadores por conta/IP, lockout progressivo, alerta por e-mail, auditoria | 2 repositories, `NotificationCoordinator`, `EmailTemplateService` | `service.user` | 6 | Médio (login) |
| `DispositivoVinculadoService` | `config.auth` | Aplicação: pareamento, validação de token, revogação | repository, `RealtimeNotificationRegistry`, `TokenHasher` | `service.device` | 3 | Médio |
| `AuthHandshakeInterceptor` | `config.realtime` | Infra de transporte WebSocket (ticket → `usuarioId`) | `RealtimeTicketService` | `websocket` | 3 | Baixo |
| `RealtimeWebSocketHandler` | `config.realtime` | Infra de transporte (registra/remove sessão) | `RealtimeNotificationRegistry` | `websocket` | 4 | Baixo |

Classes analisadas que **não** geravam ARCH-11 mas tinham a responsabilidade errada (movidas porque dependiam das anteriores ou eram services em `config`):

| Classe | Situação | Destino |
|---|---|---|
| `Auth` | Orquestrador do login; dependia de `LoginProtectionService` (moveria a violação) | `service.user` |
| `RefreshTokenService`, `RefreshTokenCleanupService` | Lógica transacional de aplicação (um é `@Service`); consumidor só `AuthController` | `service.user` |
| `UserInitializer` | Regras de dados iniciais + decodificação de segredos (AUD-007) | dividido (ver F) |
| `FiscalProductInitializer` | Seed com repository, mesma natureza | `service.bootstrap` |
| `JacksonConfig` | `ObjectMapper` `@Primary` global em `config.billet` | `config` |

Permanecem em `config`, com motivo: `SecurityConfig`, `SecurityFilter`, `RateLimitingFilter`, `DeviceTokenAuthFilter` (filtros e segurança são configuração); `TokenConfiguration`, `TokenHasher`, `TokenBlocklist`, `HttpRequestUtils` (primitivas de segurança usadas pelos filtros e pelos services); `AsyncExecutorConfig`, `SwaggerConfig`, `R2Config`, `RestTemplateConfig`, `FreightProperties`, `ssl/*`, `NotificationEnvironmentGuard`, `Base64FileDecoder`, `RealtimeWebSocketConfig` (beans/propriedades/infra Spring).

## B. Implementação (só mudança de pacote, exceto onde indicado)

- **`DeviceTokenValidator`** (novo, `config.auth`): porta de uma operação (`validarToken`) que o `DeviceTokenAuthFilter` usa; `DispositivoVinculadoService` a implementa. É a única abstração criada: inverte a dependência (service → config) para o filtro, que é configuração, não conhecer o service concreto. `DispositivoAutenticado` passou de record interno do service para a porta; o corpo de `validarToken` não mudou.
- **`Base64FilesInitializer`** (novo, `config`, `@Order(0)`): só a decodificação dos segredos, extraída de `UserInitializer`; o código é o mesmo (try/catch que registra e não derruba a subida).
- **`InitialDataInitializer`** (`service.bootstrap`, `@Order(1)`) = `UserInitializer` sem o passo de decodificação. Ordem relativa preservada: decodifica (0) → dados (1) → catálogo fiscal (2).
- `AuthController`/`DispositivoController`: só imports.
- Dependências removidas de `config`: todas as de `service..`. Mantidas: `config → repository` nos filtros (carregam o usuário autenticado) e `service → config.auth.{TokenConfiguration,TokenHasher,HttpRequestUtils}` (primitivas de segurança compartilhadas).
- Removido `config/billet/README.md` (pacote vazio desde a 2.3, descrevia classes que já estão em `integration`). READMEs de `config`, `config.auth`, `service`, `service.user` atualizados; novos para `service.device`, `service.bootstrap`, `websocket`.

**Decisão sobre o domínio dos services.** A primeira versão criou `service.auth`; a análise independente de ciclos (seção G) mostrou `user ↔ auth ↔ device` porque os DTOs vivem em `dto.user`/`dto.device`. Os services foram alinhados ao domínio dos DTOs (`service.user`, `service.device`) e o ciclo desapareceu.

## C. Segurança

Não alterados: `SecurityFilterChain`, `SecurityFilter`, `RateLimitingFilter`, `DeviceTokenAuthFilter` (só o tipo do campo injetado), `TokenConfiguration`, `@PreAuthorize`, CORS/Origin, principal `User`/`AuthenticatedUser`, regras de lockout, TTLs, mensagens, respostas HTTP.

Testes (todos passam antes e depois da mudança): `LoginProtectionServiceCharacterizationTest` (16), `LoginProtectionServiceMysqlIntegrationTest` (2, MySQL 8.4 real), `DispositivoVinculadoServiceCharacterizationTest` (13), `DeviceTokenAuthFilterCharacterizationTest` (5; filtro e service reais: só `ROLE_DEVICE_CAPTURE`, 401, 429 na 16ª requisição), `RefreshTokenServiceCharacterizationTest` e `AuthorizationMatrixCharacterizationTest` (36) preexistentes. `ApplicationStartupTest` confirma que a cadeia real contém `SecurityFilter`, `DeviceTokenAuthFilter` e `RateLimitingFilter` e que há um único `DeviceTokenValidator` (o service).

**Limitações.** A matriz de autorização usa MockMvc standalone com filtros simulados (preexistente). O fluxo de login ponta a ponta (HTTP → `Auth` → lockout) não tem teste de integração com o contexto completo; o `ApplicationStartupTest` não faz requisições HTTP.

## D. Jackson

`JacksonConfig` configura o `ObjectMapper` `@Primary` **global**; nada nele é específico de boleto, então foi para `config` (sem separar nada). O bean continua `objectMapper`, único no contexto. `JacksonConfigCharacterizationTest` (11) fixa literais JSON: datas ISO (não timestamp), `LocalDateTime` sem deslocamento de fuso, `Instant`/`ZonedDateTime`, records, enums por nome, nulos presentes, campos desconhecidos ignorados, bean vazio, `ACCEPT_SINGLE_VALUE_AS_ARRAY=false`, profundidade 2000, DTO real. `ApplicationStartupTest` confirma que o bean vem de `jacksonConfig`.

Limitação: o teste prova o `ObjectMapper` Jackson 2 do bean; não afirmo qual mapper o Spring MVC usa para as respostas REST (Spring Boot 4 prefere Jackson 3) — isso não foi alterado e não foi investigado.

## E. WebSocket

`RealtimeWebSocketHandler` e `AuthHandshakeInterceptor` saíram de `config.realtime` para o pacote `websocket` (transporte). `RealtimeWebSocketConfig` continua em `config.realtime` (endpoint, origens, interceptor). Direção: `config.realtime → websocket → service.realtime`; `service.realtime` continua sem conhecer `purchase` (RealtimeIndependenceTest intacto). Handlers dependem **diretamente** dos dois componentes de realtime; não foram criadas interfaces nem eventos/enums paralelos.

Testes: `RealtimeNotificationRegistryCharacterizationTest` (8: payloads exatos `{"type":"dispositivo-pareado"}` e `{"type":"captura-atualizada","capturaId":42,"status":"PRONTA"}`, destinatário, sessão fechada, falha de envio remove só a sessão com falha, serialização falha sem propagar) e `RealtimeWebSocketTransportCharacterizationTest` (5: registro do endpoint/origens/interceptor, ticket válido/ausente/inválido/reusado, conexão/desconexão, mensagens do cliente ignoradas). O startup test confirma `/ws/realtime` com o interceptor no contexto real. Não testei uma conexão WebSocket real de ponta a ponta.

## F. UserInitializer

Existia, em `config`, com lógica de aplicação (quais usuários nascem por ambiente, repopulação destrutiva do catálogo). Dividido em `config.Base64FilesInitializer` (infra) e `service.bootstrap.InitialDataInitializer` (dados). Comportamento preservado: `local` → `root` (MANAGER) e `admin` (EMPLOYEE); demais perfis → um único `admin` MANAGER com senha aleatória de 20 caracteres, só no console, `mustChangePassword=true`; catálogo de 27 produtos criado se vazio e repopulado se corrompido; frete padrão se inexistente. **Idempotente**; sem credenciais reais. `@Transactional` não foi adicionado (o original não tinha; `deleteAllInBatch` + repopulação continuam sem transação única — pendência).

Testes: `InitialDataInitializerCharacterizationTest` (9), `Base64FilesInitializerTest` (3, inclui a ordem 0 < 1 < 2) e, em MySQL real, `ApplicationStartupTest`: 1 usuário `admin` MANAGER com troca obrigatória, 27 produtos, 1 frete; reexecutar os dois runners não duplica nada.

## G. Arquitetura

| Regra | Antes (medido nesta fase) | Depois |
|---|---:|---:|
| ARCH-01 | 0 | 0 |
| ARCH-02 | 0 (contagem global; ressalva) | 0 (idem) |
| ARCH-03 | 0 | 0 |
| ARCH-04 | 0 | 0 |
| ARCH-07 | 65 | 65 |
| ARCH-08 | 71 | 71 |
| ARCH-09 | 0 | 0 |
| ARCH-10 | 0 | 0 |
| **ARCH-11** | **16** | **0** |
| ARCH-12 | 0 | 0 |
| ARCH-13 | 0 | 0 |

Metodologia: nenhuma regra mudou de definição. ARCH-11 caiu a 0 porque as responsabilidades saíram de `config` (e o filtro de dispositivo passou a depender de uma porta), não por exceção; ARCH-07/08 não eram alvo.

**Novas regras executáveis** (`ConfigBoundaryRulesTest`, 13 testes, todas `allowEmptyShould(false)`): `config` sem dependência de `service..`; sem `@Service`; sem `@Transactional`; `service/controller/integration` sem dependência de `@Configuration` ou filtro de segurança (única exceção, justificada: as constantes de `AsyncExecutorConfig` usadas em `@Async("...")`); filtro de dispositivo só depende da porta e o service a implementa; `ObjectMapper` global declarado só em `JacksonConfig`; `websocket` só conhece `service.realtime`; nada do negócio depende de `websocket`; só `config.realtime` liga o transporte; `service.bootstrap` é folha; nenhum `CommandLineRunner` com repository em `config`. **Controle negativo** (`regrasDetectamViolacoes`): classes fake violadoras fazem 6 regras falharem. Preservados e passando: `RealtimeIndependenceTest`, `GoogleBackupNotificationDependencyRulesTest`, `PurchaseDomainRulesIndependenceTest`, `IntegrationBoundaryRulesTest`, `ControllerBoundaryRulesTest`.

**Análise independente de ciclos** (`DependencyCycleAnalysisTest`): Tarjan sobre o grafo de domínios extraído do bytecode, sem `slices()`. Resultado final: nenhum componente com mais de um domínio (incluindo `websocket`/`realtime`, `backup`/`googleauth`/`notification`/`scheduler`, `purchase`/`realtime`). Prova de utilidade: ela detectou o ciclo `user↔auth↔device` da primeira versão, que o ARCH-02 não acusou. Controle negativo com ciclo sintético. Escopo: ciclos entre domínios de camadas de negócio; não cobre ciclos dentro de um domínio nem `config`/`util`.

## H. Testes

| Item | Antes | Depois |
|---|---:|---:|
| `mvn -B test` | 672 testes, 0 falhas, 0 erros, 3 ignorados | **766**, 0 falhas, 0 erros, 3 ignorados |

Ignorados (preexistentes, inalterados): `SchemaValidationTest`, `CombinedScoreStatusHistoryIntegrationTest`, `LegacyStorageMigrationIntegrationTest`. MySQL 8.4 real (Testcontainers): `ExternalOperationMysqlIntegrationTest` (7), `FailureRecoveryMysqlIntegrationTest` (9), `TransactionBoundaryCharacterizationTest` (7), `ApplicationStartupTest` (10, era 4: Flyway ligado, `ddl-auto=validate`, schema de produção + V28..V38, **145 rotas idênticas ao golden**, `endpoints.txt` não alterado). Spotless: `spotless:check` limpo nos 35 arquivos Java alterados/novos (apliquei só neles; o repositório inteiro não foi reformatado).

## I. Riscos e pendências

1. **Achado preexistente, não corrigido** (`LoginProtectionService.getOrCreate`): a recuperação de `DataIntegrityViolationException` não funciona dentro da transação de `registerFailure`. Em falhas concorrentes sobre um identificador novo, as threads perdedoras falham com `org.hibernate.AssertionFailure` (sessão inconsistente), em vez de recontar. O banco permanece íntegro (linha única por chave). O `LoginProtectionServiceMysqlIntegrationTest` fixa o comportamento atual e deve ser endurecido quando corrigido. Corrigir mexe em regra de login, fora do escopo de uma movimentação.
2. `InitialDataInitializer` repopula o catálogo (`deleteAllInBatch` + saves) sem transação única (comportamento original).
3. `RefreshToken*` e `Auth` agora em `service.user` usam `config.auth.TokenHasher/TokenConfiguration/HttpRequestUtils` (services → primitivas de segurança em `config`); aceito e documentado nas regras.
4. `TokenBlocklist` (estado em memória, instância única) permanece em `config.auth`, junto de `TokenConfiguration` que a consulta.
5. Incerto: o mapper Jackson usado pelo MVC (seção D). Fase 2.6 pode consolidar.
6. ARCH-07 (65) e ARCH-08 (71): não tratados, conforme o escopo.

## J. Estado do repositório

Branch `marcosffp/back-config-infra-organization`; HEAD inicial = HEAD final = `cd783dec` (nenhum commit, nenhum PR). Alterações só no working tree/index (`git mv` deixa as renomeações staged): 27 arquivos modificados/renomeados (`+357/-196`), mais os novos (testes, `Base64FilesInitializer`, `DeviceTokenValidator`, READMEs, este relatório). Nada em `src/main/resources`, `pom.xml` nem migrations. Nenhuma chamada externa real: testes só com mocks e MySQL descartável local via Testcontainers; nenhuma credencial real; o `EgressIpLogger` continua substituído no startup test.
