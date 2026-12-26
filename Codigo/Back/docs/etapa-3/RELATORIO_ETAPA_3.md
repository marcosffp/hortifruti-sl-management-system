# Etapa 3 — Padronização e evolução das APIs e serviços

Escopo: `Codigo/Back`. Sem commit, push, merge ou PR. Nenhuma chamada a Focus NFe, Sicoob, BB, R2, Gemini, WhatsApp, Maps ou OpenWeather (somente mocks e MockMvc).

## A. Estado inicial

| Item | Valor |
|---|---|
| Branch | `prod` |
| HEAD | `30ae2a207de69779900b6b8c2a8d9d88dc93b38c` |
| Git | limpo (nenhum arquivo modificado, novo ou não rastreado) |
| Java / Spring Boot | JDK 25 (`openjdk@25`, forçado por `JAVA_HOME`; o `mvn` padrão aponta para o JDK 27) / Spring Boot 4.1.0, Spring Data 4.1.3 |
| Testes iniciais | **811 testes, 0 falhas, 0 erros, 3 ignorados** (igual ao fechamento da Etapa 2) |

## B. Diagnóstico (Fase 3.0)

28 controllers, 143 métodos mapeados (os 145 do golden de rotas incluem rotas fora de controllers, ex. WebSocket), 104 `@PreAuthorize`. Já estavam OK (herança da Etapa 2): nenhum controller usa repository ou entidade JPA; `Page` é serializado via DTO (`@EnableSpringDataWebSupport(VIA_DTO)`); erros de domínio são centralizados em `GlobalExceptionHandler` (`DomainException` → `{error, message}`); 118 de 135 DTOs já são `record`.

| # | Problema | Localização | Impacto | Prio. | Solução / situação |
|---|---|---|---|---|---|
| 1 | Erros de protocolo HTTP (JSON malformado, parâmetro ausente ou de tipo errado, método não suportado, upload acima do limite, recurso inexistente, ordenação por propriedade inexistente) caíam no catch-all e viravam **500 "Erro interno"** | `GlobalExceptionHandler` | Erro do cliente reportado como falha do servidor; polui log/alertas de 5xx e esconde a causa | **P0** | **Corrigido** (8 handlers; 400/404/405/413) |
| 2 | `PATCH /distance/freight-config` com corpo parcial **zerava os campos ausentes** (MapStruct `SET_TO_NULL`); o front só envia os campos alterados | `FreightConfigMapper` | Edição parcial da configuração de frete falhava (NOT NULL) ou apagava valores. Reproduzido em teste vermelho→verde | **P0** | **Corrigido** (`IGNORE` de nulos) |
| 3 | `POST /distance` sem `origin`/`destination` → NPE no service → 500 | `DistanceController`, `LocationRequest` | 500 por entrada inválida | P1 | **Corrigido** (`@Valid`, `@NotNull`, intervalo de lat/lng) |
| 4 | Listagens sem teto de `size` (`?size=1000000` carrega a tabela inteira) | Client, CombinedScore, Purchase (2), Statement, Transaction, Product | Risco de memória/DoS por qualquer usuário autenticado | P1 | **Corrigido** (teto 100, `PageRequests`) |
| 5 | `GET /products?sortBy=inexistente` → 500 | `ProductController` | 500 por entrada inválida | P1 | **Corrigido** (via handler 1) |
| 6 | `@RequestBody` sem `@Valid` | `ExternalOperationController#resolveNotExecuted`, `TabelaPrecoClienteController#confirmarItem/#duplicar`, `DistanceController#updateFreightConfig` | Validação só no service ou ausente | P1 | **Não alterado** (ver F); travado por teste arquitetural |
| 7 | `BackupController` captura `Exception` e devolve `500` com `"Erro: " + e.getMessage()` | `BackupController#performBackup` | Mensagem de exceção chega ao cliente (o service já embrulha tudo em `BackupException`); formato diferente do padrão | P1 | **Não alterado** (ver F): o front lê o corpo bruto |
| 8 | `IllegalArgumentException` → 400 com `ex.getMessage()` | `GlobalExceptionHandler` | Qualquer `IllegalArgumentException` interna (bug) vira 400 com texto interno | P2 | Documentado |
| 9 | `CieloRecebimentoController` tem 3 `@ExceptionHandler` locais com corpo `{mensagem, erros/precisaConfirmar}` (chave `mensagem`, não `message`) | `CieloRecebimentoController` | Dois formatos de erro na API | P2 | **Mantido** (front depende: `cieloService.ts`) |
| 10 | `Map<String,Object>` / `Map` como corpo de sucesso | `registerClient`, `summary`, `tabelaPrecoVigente`, `testDatabaseStorageAlert` | Contrato sem tipo | P2 | **Mantido**, inventariado e travado (`ControllerContractRulesTest`) |
| 11 | Controller com lógica: `NotificationController#testDatabaseStorageAlert` (cálculo do % com 5 GB fixos, rotulado "excluir depois"), parse de dinheiro/canal | `NotificationController` | Regra fora da camada de serviço | P2 | Documentado (endpoint de teste a remover por decisão de produto) |
| 12 | `ReportTaxController` devolve `400` com bytes de texto quando o ZIP sai vazio; `DashboardController`/`BackupController` recebem datas como `String` | idem | Contrato inconsistente | P3 | Documentado (datas inválidas já viram 400 via `DateTimeException`) |
| 13 | Respostas inconsistentes de sucesso: `DistanceController#getDistance` e `ClientController#getClientSummary` não usam `ResponseEntity`; `201` só em `POST /products`; criações devolvem `200` | vários | Estético; 200 vs 201 é consumido pelo front como `ok` | P3 | **Mantido** (não alterar status por uniformidade) |
| 14 | Sem `timestamp`/`requestId` no corpo de erro | `GlobalExceptionHandler` | Rastreabilidade | P3 | Não fazia parte do padrão atual; não introduzido (ver F) |

Uso de `@Valid`: demais `@RequestBody` (todos os outros) já validam. Ausência de `@Validated` na classe só impede `@Positive` etc. em parâmetros; hoje só `ProductController` o usa e nenhum outro controller declara constraints em `@RequestParam`.

## C. Implementações

| Arquivo | Problema | Solução / justificativa | Impacto no contrato | Testes |
|---|---|---|---|---|
| `exception/GlobalExceptionHandler.java` | #1, #5 | Handlers para `HttpMessageNotReadableException` e parte multipart ausente (400), `MissingServletRequestParameterException` (400), `MethodArgumentTypeMismatchException` (400), `PropertyReferenceException` (400), `HttpRequestMethodNotSupportedException` (405 + `Allow`), `MaxUploadSizeExceededException` (413), `NoResourceFoundException` (404). Mesmo formato `{error, message}` e `Content-Type: application/json`. Mensagens fixas ou só com o **nome** do parâmetro: nunca o texto do Jackson, nomes de classe, o valor enviado ou stack | 500 → 4xx **apenas** para entrada inválida do cliente; nenhum campo JSON mudou | `GlobalExceptionHandlerFrameworkErrorsContractTest` (11) |
| `mapper/FreightConfigMapper.java` | #2 | `@BeanMapping(nullValuePropertyMappingStrategy = IGNORE)` no update | PATCH parcial passa a funcionar como o front espera; PATCH completo idêntico; `0` explícito continua valor | `FreightConfigMapperPatchTest` (2; vermelho sem a anotação) |
| `dto/freight/LocationRequest.java`, `Location.java`, `DistanceController.java` | #3 | `@Valid` + `@NotNull` em origem/destino; lat ∈ [-90, 90], lng ∈ [-180, 180] | Entrada válida inalterada (200, mesmo JSON); inválida 500 → 400 | `DistanceControllerContractTest` (5) |
| `util/PageRequests.java` + 6 controllers | #4 | Teto de 100 (mesma convenção já usada em `ExternalOperationController`); page negativo e size ≤ 0 continuam 400 | `size > 100` é reduzido a 100 sem erro; padrões (0/20 e 0/10) e estrutura de `Page` preservados | `PageRequestsTest` (4), `PaginationContractTest` (6) |
| `architecture/ControllerContractRulesTest` (novo) | #6, #10 | Trava: todo `@RequestBody` é `@Valid` exceto 4 justificados; inventário exato dos `Map` de sucesso | — | 2 |

Não foram criados DTOs, envelopes, camadas nem interfaces, nem adicionadas bibliotecas. DTOs e records: já em maioria; sem duplicação que justifique mudança nesta etapa.

## D. Compatibilidade

Rotas antes/depois: **145 = 145** (golden `ApplicationStartupTest` passa). Nenhuma rota, verbo, `produces`/`consumes` ou autorização alterados.

| Endpoint | Contrato anterior | Contrato novo | Consumidor afetado | Compatibilidade |
|---|---|---|---|---|
| Qualquer endpoint com JSON malformado, parâmetro ausente/errado, método inválido | 500 `{error:"Erro interno do servidor"}` | 400/405 `{error:"Erro de validação"\|"Método não permitido", message}` | Todos os `services/*.ts`: tratam `!response.ok` e exibem a mensagem passando por `sanitizeErrorMessage` | Compatível: único ramo por status HTTP no front é 401 (`fetchInterceptor.ts`, `authService.ts`), que não foi tocado; os demais serviços só testam `!response.ok`; o formato `{error,message}` é o mesmo |
| `PATCH /distance/freight-config` | Corpo parcial → falha (NOT NULL) | Aplica só os campos enviados | `freightService.updateFreightConfig` / `FreightConfigsModal` (envia `changedFields`) | Compatível e **corrige** o fluxo; resposta `FreightConfigDTO` inalterada |
| `POST /distance` | Sem origem/destino → 500 | 400 `{error, message}` | `freightService.calculateFreight` envia sempre os dois pontos | Compatível (só checa `ok`) |
| Listagens paginadas | `size` ilimitado | `size` máx. 100 | Front usa 10 e 20 (`combinedScoreService`, `purchaseService`, `transactionService`, `groupedProductsService`) | Compatível |
| `GET /products?sortBy=x` inválido | 500 | 400 | O front não envia `sortBy`/`sortDir` (usa o padrão `name`/`ASC`) | Compatível |

JSON de sucesso: **nenhum campo, tipo, formato de data, número ou valor monetário foi alterado**. Códigos de sucesso: inalterados. Frontend: **não foi modificado**.

## E. Testes

`mvn -B test` (JDK 25): **841 testes, 0 falhas, 0 erros, 3 ignorados** (os mesmos 3 da Etapa 2). Baseline 811 + **30 novos**: 11 (`GlobalExceptionHandlerFrameworkErrorsContractTest`) + 5 (`DistanceControllerContractTest`) + 2 (`FreightConfigMapperPatchTest`) + 4 (`PageRequestsTest`) + 6 (`PaginationContractTest`) + 2 (`ControllerContractRulesTest`). Nenhum teste existente foi removido ou alterado. Contrato/web (MockMvc): 28 dos novos; sem MySQL novo, pois nada alterado depende do banco (os testes MySQL existentes seguem passando).

- Regras arquiteturais: todas aprovadas; ARCH-07 = 11 e ARCH-08 = 71 (tetos da Etapa 2 inalterados), 0 nas demais.
- Evidência vermelho→verde: `FreightConfigMapperPatchTest` falha sem `IGNORE` (campos viram `null`). Os demais testes novos foram escritos junto da correção; para os handlers do item 1 o comportamento anterior (500) decorre do catch-all `Exception` e não foi reexecutado em vermelho.
- Spotless: `apply` rodado só nos arquivos desta etapa. `spotless:check` global ainda reporta **`AuthorizationMatrixCharacterizationTest`, preexistente e não tocado** (a Etapa 2 também só formatou arquivos próprios); não foi reformatado para não ampliar o diff.

## F. Pendências (não resolvidas de propósito)

| Item | Motivo | Risco / impacto | Dependência | Próxima ação |
|---|---|---|---|---|
| `@Valid` em `resolveNotExecuted`, `confirmarItem`, `duplicar` | Hoje a validação mora no service e produz 422 (nota < 10 caracteres), 404 (produto fiscal) e erro de competência. Mover para o DTO mudaria status/mensagem | baixo | Decisão de contrato com o front | Migrar com os mesmos status via exceções do service ou ajustar o front |
| Limites de `FreightConfigDTO` (não negativo, percentuais) | Regra comercial desconhecida (margem negativa pode ser legítima) | médio (valores absurdos aceitos) | Decisão do negócio | Definir mínimos/máximos e aplicar `@DecimalMin` |
| `BackupController` 500 com `"Erro: " + e.getMessage()` | O front exibe o corpo cru do erro (`backupService.startBackup`) e `BackupControllerCharacterizationTest` fixa o formato | médio (vaza mensagem da exceção; MANAGER apenas) | Ajuste simultâneo front + back | Responder `BackupException` pelo handler global e ler `message` no front |
| Dois formatos de erro (Cielo `mensagem`) | Front depende | baixo | Ajuste no front | Unificar em fase própria |
| `IllegalArgumentException` → 400 com mensagem crua | Vários services lançam com texto curado; separar exige varredura | baixo | Auditoria de mensagens | Criar exceção de entrada inválida dedicada |
| `timestamp`/`requestId` no erro | Mudaria o corpo de todos os erros; sem correlação de log hoje | baixo | Decisão (MDC/filtro) | Fase de observabilidade |
| Matriz de autorização/filtros reais em MockMvc standalone | Limitação preexistente (Etapa 2) | médio | — | Teste com `SecurityFilterChain` real |
| `NotificationController#testDatabaseStorageAlert` | Endpoint de teste ("excluir depois"), 5 GB fixos | baixo | Decisão de produto | Remover ou mover cálculo para service |
| Pendências da Etapa 2 (Sicoob S1–S5, ARCH-07 residual/ARCH-08, AUD-044) | Fora do escopo | — | Homologação/decisão | Conforme relatório da Etapa 2 |

Não foram avaliados em profundidade (sem alteração, registrados): N+1 nas listagens e ordenação padrão de cada consulta — nenhuma consulta foi tocada.

## G. Estado final do Git

Branch `prod`; HEAD inicial = final = `30ae2a207de69779900b6b8c2a8d9d88dc93b38c`. Modificados (11): `ProductController`, `StatementController`, `TransactionController`, `DistanceController`, `ClientController`, `CombinedScoreController`, `PurchaseController`, `Location`, `LocationRequest`, `GlobalExceptionHandler`, `FreightConfigMapper`. Novos: `util/PageRequests.java`, 6 arquivos de teste (em 6 pacotes/arquivos) e este relatório. Nada em `pom.xml`, migrations, `application.properties` ou no frontend. **Sem commit, push, merge ou PR.**
