# Etapa 4 — 05. Testes e resultados (Fase 4.7)

Todos os números abaixo vêm da saída do Maven (`mvn -B test`, JDK 25.0.5, Maven 3.10.0, Docker/Testcontainers `mysql:8.4`), não de estimativa. O somatório de `target/surefire-reports/*.xml` **não** foi usado como total porque mistura relatórios de execuções parciais anteriores.

## 1. Baseline x final

| Indicador | Baseline (medido antes de alterar) | Final (medido) |
|---|---:|---:|
| Testes | 910 | **937** (+27) |
| Falhas | 0 | **0** |
| Erros | 0 | **0** |
| Ignorados | 3 | **3** (os mesmos: `SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest`, `CombinedScoreStatusHistoryIntegrationTest` — esta agora em `service.purchase.combinedscore`) |
| Rotas (`endpoints.txt`, golden não alterado) | 145 | **145** (`ApplicationStartupTest` verde) |
| ARCH-01 / 02 / 03 / 04 / 05 / 06 / 09 | 0 | **0** |
| ARCH-07 | 11 | **11** |
| ARCH-08 | 71 | **71** |
| Ciclos entre domínios (`DependencyCycleAnalysisTest`) | 0 | **0** |
| Spotless | aprovado | **aprovado** (`spotless:check` exit 0) |
| Tempo da suíte | 1 min 44 s | 2 min 21 s (+MySQL real do E2E) |

Os +27 são: `AuthenticationEndToEndMysqlTest` 19, `RateLimitingFilterMemoryTest` 3, `SecurityFilterChainRealTest` 3, `RequestIdFilterTest` 2. Nenhum teste foi removido.

## 2. Execuções exigidas pela Fase 4.7

| # | Item | Resultado |
|---|---|---|
| 1–2 | Unitários e de integração | suíte completa verde |
| 3 | Testcontainers | `ApplicationStartupTest` (15), `AuthenticationEndToEndMysqlTest` (19), `LoginProtectionServiceMysqlIntegrationTest`, `BilletFileStorageMysqlIntegrationTest`, `FailureRecoveryMysqlIntegrationTest` etc. — verdes (Docker disponível; sem Docker eles se desabilitam sozinhos, o que **não** ocorreu aqui) |
| 4 | Cadeia de segurança real | `SecurityFilterChainRealTest` 38 / `AuthorizationMatrixCharacterizationTest` 36 / `DeviceTokenAuthFilterCharacterizationTest` 5 |
| 5 | Autenticação ponta a ponta | `AuthenticationEndToEndMysqlTest` 19 |
| 6 | Contrato dos controllers | `ControllerContractRulesTest`, `*ContractTest`, `RequestValidationContractTest`, `PaginationContractTest` |
| 7–8 | Arquitetura e ciclos | `*BoundaryRulesTest`, `PurchaseDomainRulesIndependenceTest`, `IntegrationBoundaryRulesTest`, `DependencyCycleAnalysisTest`, `GoogleBackupNotificationDependencyRulesTest`, `RealtimeIndependenceTest` |
| 9 | Spotless | aprovado |
| 10 | Suíte completa | 937 / 0 / 0 / 3 — `BUILD SUCCESS` |

## 3. Verificações obrigatórias

| Verificação | Evidência |
|---|---|
| Nenhum controller acessa repository / expõe entidade JPA | ARCH-03 = 0, ARCH-04 = 0 |
| Nenhum ciclo novo | ARCH-01 = 0, ARCH-02 = 0, `naoHaCicloEntreDominios` verde |
| Nenhuma dependência indevida entre domínios | `GoogleBackupNotificationDependencyRulesTest` 4/4, `IntegrationBoundaryRulesTest` 8/8 |
| Fronteiras de integração e transações | `IntegrationBoundaryRulesTest`, `TransactionBoundaryRulesTest`, `TransactionBoundaryCharacterizationTest` verdes |
| Nenhuma rota removida/alterada | lista das 145 rotas idêntica ao golden (arquivo sem diff no Git) |
| Contrato JSON | nenhuma propriedade de DTO foi renomeada (os DTOs só mudaram de pacote); mudanças de resposta **intencionais** e listadas em `02`, §2 (anônimo 401; corpo dos erros da cadeia; 429 com `Retry-After`) |
| Nenhuma falha de autorização | matriz de perfis e E2E; só o anônimo passou de 403 para 401; ninguém ganhou acesso |
| Nenhuma chamada externa real | testes usam MockMvc, mocks e MySQL de Testcontainers; o perfil de teste usa URLs `.invalid`; `EgressIpLogger` substituído |

## 4. Mutações (os novos testes realmente detectam a falha)

| Mutação | Testes que falharam |
|---|---|
| Remover `revokeAllForUser` **e** `assertCredentialCurrent` | 5: `SecurityFilterChainRealTest.tokenAnteriorATrocaDeSenha`, `…tokenLegadoSemVersaoDaCredencial`; `AuthenticationEndToEndMysqlTest.redefinicaoPorGerenteAfetaSoOAlvo`, `tokenLegadoSemVersao`, `trocaDeSenhaEncerraSessoes` |
| Desligar o teto do rate limit | 2 de 3 de `RateLimitingFilterMemoryTest` |

Código original restaurado e verificado (nenhum marcador de mutação restou) antes da execução final.

## 5. Erros de caminho encontrados e corrigidos durante a etapa

Registrados porque são o motivo de as regras de arquitetura existirem: (1) mover `User/Role/AuthenticatedUser/UserRepository` para `*.user` fechou um ciclo `notification–purchase–realtime–user` → revertido; (2) mover `BackupException` para `exception.backup` criou dependência `notification → backup` (7 violações) → revertido; (3) `ProductMapper` em `mapper.product` fechou ciclo `climate–product` → vai para `mapper.climate`; (4) regras ArchUnit com pacote *exato* (`service.purchase`) ficariam mais fracas após dividir o pacote → ajustadas para `service.purchase..`; (5) a primeira execução completa falhou em `ExternalOperationControllerWebTest` (4º teste que fixava "anônimo = 403", não pego pelos testes parciais) → atualizado, suíte final verde.

## 6. Limites

- Frontend: sem `node_modules`/runner; `cieloService.ts` só revisado por leitura.
- Não há teste com mais de uma instância nem com relógio real para expiração do JWT.
- `/actuator/health` com banco fora do ar não foi exercitado.
