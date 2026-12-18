# Etapa 4 — 00. Diagnóstico e baseline (Fases 4.0 e 4.1)

## 1. Estado Git inicial

| Item | Valor |
|---|---|
| Branch | `marcosffp/back-etapa-3-apis` |
| HEAD | `a550b9be1a9dc096dd89750a2c7824ad0346ef5a` ("refactor(back): etapa 3 e 3.8 …") |
| `git status` | **limpo** (0 alterações) |

O prompt supunha alterações não commitadas das Etapas 3 e 3.8. **Não havia**: elas já estavam no commit `a550b9be`. Nada foi descartado; a Etapa 4 foi feita sobre esse HEAD, sem `reset`/`clean`/`checkout`, sem commit, push, merge ou PR.

## 2. Ambiente

JDK 25 (`/opt/homebrew/Cellar/openjdk@25/25.0.5.0.3`, `JAVA_HOME` e `PATH` definidos explicitamente — o `java` padrão da máquina é o 27), Maven 3.10.0, Spring Boot 4.1.0. Docker disponível (Testcontainers com `mysql:8.4`). Nenhuma dependência nova, nenhuma migration, nenhum `pom.xml` alterado.

## 3. Etapas anteriores presentes

| Verificação | Resultado |
|---|---|
| Etapa 2 (modularização) | `DependencyCycleAnalysisTest`, `TransactionBoundaryRulesTest`, `IntegrationBoundaryRulesTest`, `ConfigBoundaryRulesTest`, `ControllerBoundaryRulesTest` presentes e verdes |
| Etapa 3 (APIs) | `ControllerContractRulesTest`, `GlobalExceptionHandlerClassificationTest` presentes e verdes |
| Etapa 3.8 (hardening) | `SecurityFilterChainRealTest`, `RequestIdFilterTest`, `ApplicationStartupTest` presentes e verdes |

## 4. Baseline de testes (antes de qualquer alteração)

`mvn -B test`, JDK 25, **1 min 44 s**.

| Indicador | Referência (3.8) | Medido |
|---|---:|---:|
| Testes | 910 | **910** |
| Falhas / Erros | 0 / 0 | **0 / 0** |
| Ignorados | 3 | **3** (`SchemaValidationTest`, `CombinedScoreStatusHistoryIntegrationTest`, `LegacyStorageMigrationIntegrationTest`) |
| Rotas (`src/test/resources/startup/endpoints.txt`) | 145 | **145** |
| ARCH-02 (ciclos entre domínios) | 0 | **0** |
| ARCH-07 | 11 | **11** |
| ARCH-08 | 71 | **71** |
| Spotless | aprovado | **aprovado** |

Problemas preexistentes no baseline: nenhuma falha. Avisos de execução (não falhas): Mockito self-attaching, dois `org.json.JSONObject` no classpath (`android-json` do Vaadin via starter de teste e `org.json:json`), ambos só em teste.

## 5. Inventário quantitativo (estado inicial)

Arquivos `.java` em `src/main/java`: **560**. Pacotes folha com código: **135**. Teste: 137 arquivos.

| Camada | Classes | Direto na raiz | Observação |
|---|---:|---:|---|
| `service` | 206 | 0 | organizado por domínio |
| `dto` | 119 | 0 | organizado por domínio |
| `model` | 63 | **10** | `User`, `Role`, `AuthenticatedUser`, `RefreshToken`, `LoginAuditLog`, `LoginLockout`, `DispositivoVinculado`, `FreightConfig`, `FileStatus` (+ `package-info`) |
| `exception` | 41 | 4 | `DomainException`, `GlobalExceptionHandler`, `InvalidRequestException`, `BackupException` |
| `repository` | 39 | **6** | 4 de usuário/login, `DispositivoVinculadoRepository`, `FreightConfigRepository` |
| `controller` | 28 | 0 | |
| `config` | 22 | 6 | `AsyncExecutorConfig`, `Base64FileDecoder`, `Base64FilesInitializer`, `JacksonConfig`, `RequestIdFilter`, `SwaggerConfig` |
| `integration` | 22 | 0 | |
| `mapper` | 9 | **9** | todos soltos na raiz |
| `util` | 7 | 7 | |
| `websocket` / `tools` | 2 / 1 | — | |

Maiores pacotes folha: `service.purchase` **27**, `dto.purchase` **26**, `model.purchase` 19, `service.invoice` 18, `service.billet` 16, `repository.purchase` 15, `service.cielo` 15.

### Leitura dos números (não é regra de limite)

- **`service.purchase` (27)** misturava quatro assuntos sem relação de dependência entre si: cliente (4 classes), agrupamento/cobrança (`CombinedScore*` + `DueDateCalculator`, `BrazilianHolidays`, `GroupedProductService`, `PurchasePhotosPdfGenerator`, `PurchaseClientChangeService`), captura de nota por câmera/Gemini (7) e o núcleo da compra (4). O grafo de dependência interno confirmou que os três primeiros formam blocos coesos; `tabelapreco` já era subpacote, então o padrão existia.
- **`dto.purchase` (26)** seguia o mesmo corte (`client` e `tabelapreco` já eram subpacotes).
- **`model.purchase` (19)** e **`repository.purchase` (15)**: coesos como entidades do mesmo agregado/contexto JPA; dividir só moveria arquivos (associações `@ManyToOne` entre elas). **Não alterados.**
- **`mapper` (9 soltos)**, **`model` (10 soltos)**, **`repository` (6 soltos)**: cada domínio já tinha `controller/service/dto/exception` com o mesmo nome; faltavam `mapper/`, `model/` e `repository/` correspondentes para `user`, `device`, `freight`, `purchase`, `climate`, `finance`.

## 6. Acoplamento (evidência por imports e por ArchUnit)

Matriz entre camadas (nº de pares pacote→pacote): `service → model 46, dto 39, exception 36, repository 29, config 10, integration 9, util 9, mapper 7`; `controller → service 25, dto 21, model 9, util 4`. Sentido de dependência saudável (controller → service → repository/model/integration).

Dependências **para cima** encontradas (as únicas):

| De → Para | Classe | Tratamento |
|---|---|---|
| `dto.notification → service.notification` | `StorageAlertTestResponse` usava `StorageAlertTestResult` | `StorageAlertTestResult` movido para `dto.notification` (o service passa a depender do dto, sentido normal) |
| `exception.cielo → service.cielo` | `CieloErrosException` usava `CieloErro` | `CieloErro` movido para `dto.cielo` |
| `exception → config` | `GlobalExceptionHandler → RequestIdFilter` (constante do atributo) | mantido: é só uma constante pública de rastreio; mover obrigaria criar pacote só para ela |
| `model.purchase → exception.purchase` | `Status` lança `PurchaseException` | mantido (mesmo domínio) |

Maiores fan-outs por pacote: `service.invoice` 16, `service.purchase` 14, `service.billet` 14, `service.user` 10, `service.notification` 9. São orquestradores de fluxo (emissão fiscal, boleto); nenhuma evidência de dependência indevida — `IntegrationBoundaryRulesTest` e `TransactionBoundaryRulesTest` continuam verdes.

Duplicação de validação: a regra de tamanho de senha existe em três lugares com limites diferentes (ver `06-pendencias-e-decisoes.md`, item D-5).
