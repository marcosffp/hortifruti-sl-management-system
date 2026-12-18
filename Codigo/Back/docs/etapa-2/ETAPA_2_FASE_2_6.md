# Etapa 2 — Conclusão: correções pendentes da 2.5 + Fase 2.6 (consolidação)

Branch `marcosffp/back-config-infra-organization`, HEAD `cd783dec` (inicial = final). JDK 25. Sem commit e sem PR. Todo o trabalho das fases 2.1–2.5 foi preservado (continua no working tree/index).

## A. Estado inicial

Branch/HEAD conferidos; 45 entradas no `git status` (renomeações staged + alterações das fases anteriores). Baseline medido antes de editar: 766 testes, 0 falhas/erros, 3 ignorados; ARCH-07 = 65, ARCH-08 = 71, demais 0.

## B. Concorrência no login (`LoginProtectionService`)

**Causa raiz.** `getOrCreate` fazia `save` e capturava `DataIntegrityViolationException` dentro da transação de `registerFailure`. O erro do banco deixava a sessão do Hibernate inconsistente: a perdedora da corrida falhava com `org.hibernate.AssertionFailure`, e a leitura sem bloqueio permitia perda de incremento.

**Correção.** `LoginLockoutRepository.insertIfAbsent` (`INSERT … ON DUPLICATE KEY UPDATE identifier = identifier`: nunca lança erro de unicidade e já adquire o bloqueio da linha existente) + `findForUpdate` (`SELECT … FOR UPDATE`, `PESSIMISTIC_WRITE`). Requisições concorrentes sobre o mesmo contador passam uma por vez, cada uma vendo o valor confirmado pela anterior. Ordem de bloqueio sempre conta → IP (sem deadlock). `registerSuccess` usa a mesma leitura travada. UNIQUE mantida; regras de lockout, mensagens e alerta intocadas.

**Evidência (MySQL 8.4 real, `LoginProtectionServiceMysqlIntegrationTest`, 7 testes; rodados 3×, estáveis).** Oráculo: o estado final de N falhas *concorrentes* tem de ser idêntico ao de N falhas *sequenciais* em outro identificador. Cobre 2 e 10 requisições sobre identificador novo (0 exceções, 1 linha por chave, estado `(7 tentativas, nível 1, bloqueado)` igual ao sequencial, 10 auditorias), 10 sobre identificador existente, soma exata abaixo do limite, bloqueio progressivo + recuperação, persistência entre instâncias e **falha real de persistência** (identificador de 300 chars) propagada como `DataAccessException` com rollback completo e serviço utilizável depois. O teste antigo (que aceitava `AssertionFailure`) foi substituído; os 17 testes de caracterização unitários foram atualizados.

**Limite.** Há uma ida ao banco a mais por falha de login (upsert + select) e serialização por conta/IP, aceitável para o volume de login.

## C. `InitialDataInitializer`

`InitialDataService` (`service.bootstrap`, `@Service`) concentra a lógica; o runner `InitialDataInitializer` virou orquestrador fino (usuários → catálogo se vazio → frete → reposição se corrompido), chamando o service por outro bean (**sem auto-invocação**; proxy efetivo). Cada passo é uma transação própria e curta; a criação/reposição do catálogo é atômica. A leitura que detecta catálogo corrompido **não** é transacional (senão a falha de leitura marcaria a reposição para rollback). Ordem dos runners preservada (`Base64FilesInitializer` 0, dados 1, catálogo fiscal 2); decodificação, ambiente e persistência não se misturam.

**Evidência (`InitialDataMysqlIntegrationTest`, 10, MySQL real, perfil `prod`).** Banco vazio; usuários existentes; catálogo completo (ids intactos em reexecuções); incompleto mas válido (preservado); lista de picos vazia e dado ilegível (repostos para 27); **falha simulada por trigger no 11º insert** → rollback total, catálogo original intacto (reposição) e catálogo vazio (população); nova execução após a falha recupera os 27; execução concorrente nunca deixa lote parcial nem dois gerentes (contagem sempre múltiplo de 27). **Limitação:** não há UNIQUE em `products.name`; duas instâncias subindo simultaneamente podem duplicar o catálogo (documentado no teste).

## D. Jackson e Spring MVC

**Achado.** O Spring MVC **não usa** o `ObjectMapper` Jackson 2 de `JacksonConfig`. Conversor efetivo: `JacksonJsonHttpMessageConverter` (Jackson 3, `tools.jackson` 3.1.4) com o `JsonMapper` auto-configurado por `spring.jackson.*` (`date-format=dd/MM/yyyy`, `time-zone=America/Sao_Paulo`). Não há `MappingJackson2HttpMessageConverter`. O bean Jackson 2 (2.21.4) serve a quem o injeta (clientes de integração, registry WebSocket).

**Decisão.** Sem migração e sem alterar dependências nem JSON. Documentado no Javadoc de `JacksonConfig`. Testes no contexto completo (`ApplicationStartupTest`, +5): conversor efetivo; JSON exato do mapper do MVC (datas ISO, `LocalDateTime` sem deslocamento, `Instant`, `ZonedDateTime`, enum, `null` presente, `BigDecimal`, record, bean vazio, campo desconhecido ignorado); **diferenças medidas entre os dois mappers: só `java.util.Date` (MVC `15/12/2026` × bean ISO) e profundidade máxima (MVC 500 × bean 2000)**; resposta HTTP real (`GET /api/dispositivos` via MockMvc no contexto completo, data ISO e `ultimoUsoEm:null`); requisição HTTP real (campo desconhecido ignorado, validação 400 mantida). Comparação com o comportamento anterior: nenhum código de serialização mudou nesta etapa.

## E. ARCH-07 (tipos `org.springframework.http` em services): 65 → 11

| Classe | Uso | Resolução |
|---|---|---|
| `BilletService` (24) | devolvia `ResponseEntity<byte[]/String>` | agora `BilletPdf`/`BilletCancelResult`; controller monta status/headers (200/204/409 e `Content-Disposition` idênticos, `BilletControllerHttpContractTest`) |
| `PdfCreate` (8), `BilletCancel` (10), `BilletIssue` (4) | envelope HTTP | `BilletPdf`, `BilletCancelResult`; `issueBillet` devolve `Map` |
| `CombinedScoreCancellationService`, `IssueInvoiceWithBilletService` | consumiam `ResponseEntity` | consomem os tipos de aplicação (`baixado()`, `content()`) |
| `ExternalOperationAdminService` (5) | `HttpStatus` | fábricas semânticas em `ExternalOperationAdminException` (`notFound/conflict/unprocessable/invalidRequest`); status e mensagens idênticos |
| **`BilletQuery` (5), `BilletValidation` (6) — mantidos** | interpretam `204 No Content` de `BilletHttpClient.getWithResponse` | remover exige tipar a listagem/consulta do Sicoob, cujas premissas S1–S5 não estão confirmadas (G). Exceção explícita e única em `IntegrationBoundaryRulesTest` |

Fluxo T1 → HTTP → T2, `external_operation`, mensagens e recuperação preservados (`BilletServiceCharacterizationTest`, `TransactionBoundaryCharacterizationTest`, `FailureRecoveryMysqlIntegrationTest`, `ExternalOperationMysqlIntegrationTest` passam).

## F. ARCH-08 (service → cliente/guard de integração): 71 → 71, justificado e travado

Nenhuma interface foi criada. Classificação: Focus NFe (`FocusNfeApiClient`, `FocusFile`; 8 classes de `service.invoice`), Sicoob boleto (`BilletHttpClient`, `SicoobEnvironmentGuard`; 4), Sicoob extrato (`SicoobExtratoClient`; 1), BB (`BBExtratoClient`, `BBEnvironmentGuard`; 2), OpenWeather (1). Gemini, WhatsApp e Google Maps já não aparecem.

Respostas às perguntas do enunciado: cada cliente tem **uma implementação**, é concreto e mockável (os testes já o mockam); `*EnvironmentGuard` são flags booleanas, não transporte; o vazamento real é o **JSON/String cru** devolvido por Focus, BB e Sicoob (G2/G3) — uma interface não o corrige, só tipar a resposta, o que reescreve parsing fiscal/financeiro sem caracterização completa (proibido). Portanto o ganho de interfaces é nulo hoje. A fronteira ficou protegida por regra: `clientesSoSaoUsadosPeloDominioDono` (cada cliente só pelo domínio dono) e teto 71 em `ArchitectureDiagnosticTest` (só pode diminuir).

## G. R2 e fronteiras transacionais

Inventário exato por ArchUnit (`TransactionBoundaryRulesTest`): três chamadas ao R2 dentro de métodos `@Transactional` e duas auto-invocações de `@Transactional`. Auditoria encontrou ainda um **defeito sistêmico comprovado em MySQL real**: gravações feitas em `afterCommit` "participam" da transação já commitada e **nunca são gravadas**.

| Local | Situação encontrada | Correção | Evidência |
|---|---|---|---|
| `BilletFileStorageService.cancelBilletFile` (pós-commit do cancelamento) | R2 movia o arquivo, a linha ficava `ACTIVE` apontando para a chave antiga (`@Transactional` inócuo por auto-invocação) | R2 sem transação; só o `save` em `REQUIRES_NEW` | `BilletFileStorageMysqlIntegrationTest` (6): falhou antes (`ACTIVE`), passa |
| `BilletFileStorageService.saveBilletFile` | upload dentro de `@Transactional` | sem `@Transactional` (mesma ordem objeto→linha, idempotente) | idem; `TransactionBoundaryCharacterizationTest` atualizado (3º BEGIN/COMMIT deixou de existir) |
| `CombinedScorePhotoFileStorageService` (PDF de fotos pós-commit) | upload ocorria mas a linha não era gravada; todo download regerava o PDF; `replace` não era atômico | gravações em `REQUIRES_NEW`; desativar+criar numa transação só | `CombinedScorePhotoAfterCommitMysqlIntegrationTest` (2): falhou antes, passa |
| `FiscalNoteXmlStorageStore.cancelXmlFile` (pós-commit do cancelamento de NF) | XML ia para `canceladas/` no R2, linha seguia `ACTIVE` | gravações em `REQUIRES_NEW` (R2 fora de transação) | `FiscalNoteXmlCancelAfterCommitMysqlIntegrationTest` (1): falhou antes, passa |
| `CapturaNotaPendenteService.confirmarComoCompra` | `delete` no R2 **antes** do commit: falha do R2 desfazia a compra e falha do commit já tinha apagado a foto | delete **pós-commit**, decisão **revalidada** no momento (nenhuma irmã pendente nem compra referenciando a chave); falha do R2 só gera log `ERROR` com a chave (convenção de `BilletFileStorageService#deleteAllFiles`); sem R2 a confirmação funciona | `CapturaNotaPendenteConfirmacaoR2Test` (7) |

Decisão sobre a alternativa de "operação pendente": não foi criada infraestrutura paralela; o delete é idempotente e a chave fica no log. **Pendência**: não existe varredura automática de fotos órfãs (já era assim). Os dois itens de fiscal/boleto acima corrigem *persistência de estado de arquivo*, não regra fiscal nem financeira.

## H. Outras pendências

- **G1 `ExternalOperationAdminService`**: separado dos tipos HTTP (E). MANAGER, justificativa, auditoria, status e mensagens preservados (testes de service, controller web e matriz de autorização).
- **G2 parsing Focus / G3 parsing BB e Sicoob**: **mantidos nos services**; rever exige caracterização completa dos cálculos de conciliação e da máquina de estados fiscal. Sem alteração (`already_processed`, 404, 422, reconciliação intactos).
- **G4 Sicoob S1–S5**: sem confirmação oficial; nenhuma chamada nem alteração de OAuth, escopos, paginação ou status. Validação depende de homologação autorizada: (1) listagem sem `codigoSituacao` com >1 página; (2) baixa e escopo exigido; (3) valores reais de `situacaoBoleto`; (4) `seuNumero` duplicado; (5) emissão/renovação com token expirado.
- **G5 AUD-044**: `DatabaseStorageAlertService.checkDatabaseStorage()` **continua sem agendamento** (só `NotificationController` e testes o chamam; o teste do service já registra a ausência). Não adicionei `@Scheduled`: exigiria decidir frequência, configuração e proteção contra execução duplicada em várias instâncias.
- **G6 segurança**: `TokenBlocklist`, `TokenConfiguration`, `TokenHasher`, `HttpRequestUtils` ficam em `config.auth` (primitivas de segurança usadas por filtros e services); nenhuma foi movida só para zerar métrica.

## I. Consolidação arquitetural

| Regra | Etapa 0 | Após 2.1–2.5 | **Final** | Teto executável | Observação |
|---|---:|---:|---:|---:|---|
| ARCH-01 ciclos `service.<domínio>` | 3 | 0 | **0** | 0 | |
| ARCH-02 ciclos (todas as camadas) | 26 | 0\* | **0\*** | 0 | \*contagem global não prova ausência; ver ciclos abaixo |
| ARCH-03 controller → repository | 3 | 0 | **0** | 0 | `ControllerBoundaryRulesTest` |
| ARCH-04 controller → `@Entity` | 22 | 0 | **0** | 0 | |
| ARCH-05 model → infra | 0 | 0 | **0** | 0 | agora executável |
| ARCH-06 model → web/http | 0 | 0 | **0** | 0 | agora executável |
| ARCH-07 service → `spring.http` | 127 | 65 | **11** | 11 | `BilletQuery`/`BilletValidation` (E) |
| ARCH-08 service → cliente de integração | 71 | 71 | **71** | 71 | justificado (F); só o domínio dono |
| ARCH-09 purchase → invoice/billet | 14 | 0 | **0** | 0 | |
| ARCH-10 storage → domínio | 61 | 0 | **0** | 0 | |
| ARCH-11 config → service | 16 | 16 | **0** | 0 | (2.5) |
| ARCH-12 `@Transactional` → HTTP direto | 2 | 0 | **0** | 0 | |
| ARCH-13 jakarta × Spring | 6 | 0 | **0** | 0 | |

Mudanças de metodologia: ARCH-08 mede `integration.*` desde a 2.3; **os tetos tornaram o relatório executável** (`ArchitectureDiagnosticTest` agora falha acima do teto; controle negativo `tetoMenorQueOMedidoFalha`); nenhuma definição de regra foi relaxada. **Regras novas da 2.6**: `TransactionBoundaryRulesTest` (inventário exato de R2 em `@Transactional` — hoje vazio — e ausência de auto-invocação de `@Transactional`); fachada de boleto/consumidores/`ExternalOperationAdminService` sem tipos HTTP; `ConfigBoundaryRulesTest` (2.5) inalterado. Suíte coerente: `ControllerBoundary`, `IntegrationBoundary`, `ConfigBoundary`, `TransactionBoundary`, `Realtime/GoogleBackup/PurchaseDomain` e `DependencyCycleAnalysis`.

**Ciclos.** `DependencyCycleAnalysisTest` (Tarjan sobre o grafo de domínios extraído do bytecode, independente de `slices()`): nenhum componente com mais de um domínio; controle negativo com ciclo sintético. Escopo: domínios de negócio das camadas controller/service/repository/model/dto/mapper/exception + `websocket`; não cobre ciclos dentro de um mesmo domínio, `config`, `util` nem `integration` (que tem regras próprias).

**Limitações das regras.** ArchUnit vê dependências estáticas diretas (não reflexão, proxies ou fluxo transitivo); "domínio sem HTTP/infra" é coberto por ARCH-05/06 (entidades) e pelas regras de service; não há camada `domain` separada de `model`.

## J. Testes

`mvn -B test` (JDK 25): **811 testes, 0 falhas, 0 erros, 3 ignorados** (preexistentes: `SchemaValidationTest`, `CombinedScoreStatusHistoryIntegrationTest`, `LegacyStorageMigrationIntegrationTest`). Baseline da etapa: 672 → 766 (2.5) → 811. Spotless: `check` limpo nos arquivos Java alterados/novos (aplicado só neles).

| Grupo | Testes |
|---|---|
| MySQL 8.4 real | `LoginProtectionServiceMysql` 7; `InitialDataMysql` 10; `BilletFileStorageMysql` 6; `CombinedScorePhotoAfterCommitMysql` 2; `FiscalNoteXmlCancelAfterCommitMysql` 1; `ExternalOperationMysql` 7; `FailureRecoveryMysql` 9; `ApplicationStartupTest` 15 |
| Startup (schema de produção V27 + V28..V38, Flyway ligado, `validate`, contexto completo, **145 rotas** = golden inalterado) | 15 |
| Jackson/MVC | 5 (no startup) + `JacksonConfigCharacterization` 11 |
| Segurança/autenticação | `AuthorizationMatrix` 36, `DeviceTokenAuthFilter` 5, `Dispositivo` 13, `Login` 17+7, `RefreshToken` 5 |
| WebSocket | 13 (+ endpoint no startup) |
| Transação/R2 | `TransactionBoundaryCharacterization` 7, `CapturaNotaPendenteConfirmacaoR2` 7, `TransactionBoundaryRules` 2 |
| Boleto/NF/conciliação | `BilletServiceCharacterization` 23, `BilletCancel`, `BilletControllerHttpContract` 4, `IssueInvoice*`, `CombinedScoreCancellation*` — todos passando |
| ArchUnit | `ConfigBoundary` 13, `IntegrationBoundary` 8, `DependencyCycleAnalysis` 3, demais |

## K. Compatibilidade

Rotas: 145, golden inalterado. JSON: nenhum serializador ou DTO alterado; contrato HTTP de boleto (200/204/409, `Content-Type: application/pdf`, `Content-Disposition`) verificado no controller. Mensagens e status de boleto e de operações externas: preservados. Transações: T1/T2 do boleto intactas; **o armazenamento do PDF perdeu o 3º BEGIN/COMMIT** (mudança intencional, teste atualizado). Emissão fiscal/cancelamento NF-e e conciliação: nenhum código de regra alterado. Autenticação: regras de lockout idênticas; apenas a concorrência foi corrigida. WebSocket: sem alteração desde a 2.5. Mudança comportamental voluntária e documentada: os 3 "pós-commit" (boleto, fotos, XML da NF) agora **efetivamente gravam** o novo estado; antes ele se perdia.

## L. Pendências remanescentes

| ID | Impacto | Motivo de não correção | Evidência necessária | Próxima ação |
|---|---|---|---|---|
| ARCH-07 residual (`BilletQuery`/`BilletValidation`) | baixo | depende de tipar contrato Sicoob não confirmado (S1–S5) | homologação autorizada | tipar após validar listagem/204 |
| ARCH-08 (71) | baixo | JSON/String cru de Focus/BB/Sicoob nos services; interface não resolve | caracterização completa de parsing fiscal/financeiro | tipar respostas por cliente, um fornecedor por vez |
| G2/G3 parsing nos services | médio (manutenção) | risco fiscal/financeiro | testes de caracterização de conciliação e NF | idem |
| S1–S5 Sicoob | médio | sem fonte oficial acessível | sandbox/homologação | executar os 5 cenários |
| AUD-044 sem agendamento | baixo | exige decisão de produto | frequência, config, execução única em multi-instância | definir e agendar com lock |
| Fotos órfãs no R2 (falha do delete pós-commit) | baixo | não há varredura | — | rotina de limpeza com a chave logada |
| Catálogo duplicável em subida simultânea de 2 instâncias | baixo | sem UNIQUE em `products.name`/lock | decisão de schema | migration + índice, ou lock de inicialização |
| Mapper Jackson 2 × Jackson 3 coexistem | baixo | sem migração (proibida sem caracterização) | — | decidir unificação em fase própria; hoje documentado e testado |
| Login ponta a ponta sem teste HTTP completo | baixo | startup test não autentica | — | teste de login no contexto completo |
| Matriz de autorização com filtros simulados (MockMvc standalone) | médio | limitação preexistente | — | teste com `SecurityFilterChain` real |

## M. Estado final do repositório

Branch `marcosffp/back-config-infra-organization`; HEAD inicial = final = `cd783dec`; sem commit nem PR (51 arquivos modificados/renomeados vs HEAD, `+1191/−914`, e 27 novos, incluindo as fases 2.1–2.5 que continuam sem commit). Nada em `pom.xml`, migrations ou `application.properties`. Nenhuma chamada externa real: só mocks e MySQL descartável local (Testcontainers); R2, Focus, Sicoob, BB, Gemini, WhatsApp, Maps e OpenWeather não foram contatados; sem credenciais reais.

**A Etapa 2 não deve ser tratada como 100% encerrada sem a decisão humana sobre a seção L**: nada ali é regressão, mas há itens (S1–S5, parsing de fornecedores, AUD-044) que dependem de homologação ou de decisão de produto e foram deliberadamente não tocados.
