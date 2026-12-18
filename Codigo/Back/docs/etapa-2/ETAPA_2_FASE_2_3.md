# Etapa 2 — Fase 2.3: isolamento das integrações externas

Data: 2026-12-16 · branch `backend-architecture-review` · HEAD `0a5a177f` (inicial = final; **sem commit nem PR**) · JDK 25 (`/opt/homebrew/opt/openjdk@25`; o `mvn` padrão da máquina usa JDK 27, que quebra o Lombok).

## A. Diagnóstico

| Integração | Cliente (antes → depois) | Consumidores | Responsabilidade | Risco | Decisão |
|---|---|---|---|---|---|
| Focus NFe | `config.FocusNfeApiClient` → `integration.focus` | IssueInvoice, InvoiceQuery, InvoiceCancelService, DanfeXmlService, FiscalNote*, InvoiceAnnulment* | transporte, Basic auth, retry de rede, erro→InvoiceException | alto | movido; MediaType/ResponseEntity/exceções HTTP saíram dos services |
| Sicoob boleto/OAuth | `config.billet.*` → `integration.sicoob` | BilletIssue/Cancel/Query | transporte mTLS, token, retry 401 | alto | movido; services de boleto **não alterados** (D-F) |
| Sicoob extrato | `config.sicoob.*` → `integration.sicoob` | SicoobStatementService | extrato v4 | médio | movido + testes |
| Banco do Brasil | `config.bb.*` → `integration.bb` | BBStatementService, BBSaldoService | extrato v2, OAuth | médio | movido + testes |
| Gemini | HTTP dentro de `GeminiExtractionService` → `integration.gemini.GeminiApiClient` | GeminiExtractionService | transporte | médio | extraído |
| WhatsApp (UltraMsg) | HTTP dentro de `WhatsAppService` → `integration.whatsapp.UltraMsgClient` | WhatsAppService | transporte | médio | extraído |
| OpenWeather | `config.climate` → `integration.openweather` | WeatherForecastService | transporte | baixo | movido + testes |
| Google Maps (não estava na lista) | HTTP dentro de `DistanceMatrixService` → `integration.googlemaps.DistanceMatrixClient` | DistanceMatrixService | transporte + parse | baixo | extraído |
| R2 | `service.storage` | vários | armazenamento | — | não alterado (ver F) |

Clientes compartilhados por mais de um domínio: apenas `config.ssl.MtlsRestTemplateFactory` (BB e Sicoob); `genericRestTemplate` (WhatsApp, OpenWeather, Maps). Nenhum cliente é usado por dois domínios.

## B. Implementação
- **Movidos (git mv, só pacote):** FocusNfeApiClient, FocusNfeRestTemplateConfig → `integration.focus`; BilletHttpClient, BilletSSLConfig, EgressIpLogger, SicoobToken, SicoobExtratoClient, SicoobEnvironmentGuard → `integration.sicoob`; BB* (5) → `integration.bb`; OpenWeatherClient → `integration.openweather`; GeminiRestTemplateConfig → `integration.gemini`; READMEs; `FocusNfeFailures` (service.invoice → integration.focus, agora público). `JacksonConfig` (ObjectMapper global) ficou em `config.billet` (Etapa 2.5).
- **Criados:** `FocusFile` (enum XML/PDF/ANY no lugar de `MediaType`), `FiscalFileDownload` (record: bytes, contentType, fileName), `GeminiApiClient` + `GeminiCallException`/`GeminiUnavailableException` (503), `UltraMsgClient` (+ `Result`), `DistanceMatrixClient`.
- **Alterados:** `DanfeXmlService`/`InvoiceService` devolvem `FiscalFileDownload`; `InvoiceController` monta o `ResponseEntity` (mesmos headers); `IssueInvoiceWithBilletService.extractBytes`; `InvoiceCancelService`/`IssueInvoice`/`InvoiceOperationReconcilers` usam `FocusNfeFailures`; `GeminiExtractionService`, `WhatsAppService`, `DistanceMatrixService` perderam RestTemplate/HttpEntity/HttpHeaders/MediaType.
- Nenhuma interface genérica criada: o contrato é o próprio cliente específico no pacote `integration.<fornecedor>`.

## C. Compatibilidade
- Focus: URLs, `Accept`, retry de rede, 404/422, `already_processed`, justificativa 15–255, estados e `external_operation`: intactos (testes de reconciliação e MySQL verdes). Nenhuma `@Transactional`, `REQUIRES_NEW`, `noRollbackFor` ou chave de idempotência tocada.
- Sicoob/BB/OpenWeather: só pacote. Premissas S1–S5 não tratadas como fatos.
- Gemini: prompt, schema, parâmetros, retry/backoff, mensagens e causa (`getCause()` original preservada) idênticos.
- WhatsApp: formato de número, form, caption, regra do `"error"`, mensagens (inclusive o re-embrulho duplicado em `sendDocument`) idênticos.
- Rotas: 145 (ApplicationStartupTest verde). JSON/DTOs inalterados; headers de download iguais byte a byte (teste de endpoint escrito antes).

## D. Testes
- Escritos **antes** da mudança e verdes no código antigo: `GeminiExtractionServiceContractTest` (11), `WhatsAppServiceContractTest` (9), `DistanceMatrixServiceContractTest` (4), `InvoiceFileDownloadEndpointTest` (3). Asserções mantidas depois (só a montagem nos `*TestSupport` mudou; no download, `FiscalNoteXmlStorageServiceTest`/`InvoiceServiceCharacterizationTest`/`IssueInvoiceWithBilletServiceCharacterizationTest` trocaram só os tipos).
- Novos contratos: `FocusNfeApiClientContractTest` (7), `FocusNfeFailuresTest` (3), `SicoobTokenContractTest` (6), `BilletHttpClientContractTest` (9), `SicoobExtratoClientContractTest` (4), `BBExtratoClientContractTest` (6), `OpenWeatherClientContractTest` (3), `IntegrationBoundaryRulesTest` (7, com controle negativo).
- **`mvn -B test`: 651 testes, 0 falhas, 0 erros, 3 ignorados** (os mesmos; exigem `-Dschema.validate.url`). Inclui `ExternalOperationMysqlIntegrationTest`, `FailureRecoveryMysqlIntegrationTest`, `TransactionBoundaryCharacterizationTest`, `ApplicationStartupTest` (MySQL 8.4 real, Flyway, `validate`).
- Spotless: aplicado e verificado só nos arquivos novos/movidos desta fase (BUILD SUCCESS); arquivos antigos fora do padrão não foram reformatados (mesma ressalva da 2.2).
- Nenhuma chamada externa real: tudo com `MockRestServiceServer`/mocks; `EgressIpLogger` mockado (ele consulta `api.ipify.org` de verdade no caminho de erro do token).

## E. Arquitetura
| Regra | Antes | Depois |
|---|---:|---:|
| ARCH-01 / 02* / 09 / 10 / 12 / 13 | 0 | 0 |
| ARCH-03 / 04 / 11 | 3 / 22 / 16 | iguais (2.4 / 2.5) |
| ARCH-07 | 119 | **65** |
| ARCH-08 | 71 | **71** — a regra passou a medir `integration.*`; a dependência service→cliente concreto continua. Mover pacote não reduziu esta métrica, e não a apresento como ganho. |

\*ARCH-02 global não é prova de ausência de ciclos. Regras novas (`IntegrationBoundaryRulesTest`): config sem `*Client`; services sem `web.client` (exceto fluxo de boleto); services sem `org.springframework.http` fora de lista justificada; `integration` não depende de service/controller/repository/model; integrações não se conhecem; cada cliente só é usado pelo domínio dono. As regras `RealtimeIndependenceTest`, `GoogleBackupNotificationDependencyRulesTest`, `PurchaseDomainRulesIndependenceTest` seguem verdes.

## F. Riscos e pendências
1. **Achado (bug pré-existente, não corrigido):** em `BBExtratoClient` e `SicoobExtratoClient` o retry em 401 é inalcançável (o `catch` interno embrulha o 401 antes). Um token expirado só se recupera ao expirar o cache local. Caracterizado em teste; corrigir muda comportamento de autenticação → decisão sua.
2. Boleto (`BilletService/Issue/Cancel/Query/Validation/PdfCreate`) segue com `ResponseEntity`/`HttpClientErrorException` nos services (D-F). ARCH-07/08 restantes são em grande parte isso.
3. `ExternalOperationAdminService` (`ResponseStatusException`/`HttpStatus`) não alterado (contrato recém-validado).
4. R2 dentro de `@Transactional(readOnly=true)` (`PurchaseService.buscarImagem`, `CapturaNotaPendenteService`): **mantido** e documentado; sem teste de fronteira que proteja a mudança.
5. Services ainda dependem diretamente do cliente concreto (sem interface): `service.invoice` (cliente Focus + parse JSON), extratos BB/Sicoob (devolvem `JsonNode`/DTO Sicoob). Parse da resposta Focus (`FiscalNoteFocusNfeClient`, `DanfeXmlService`) continua no service.
6. Gemini: prompt/schema/enriquecimento continuam em `GeminiExtractionService` (acoplados ao domínio de compra, sem tipos HTTP).
7. S1–S5 do Sicoob continuam sem comprovação oficial. `BBToken` sem teste de contrato próprio.
8. `JacksonConfig` em `config.billet` (2.5). `mvn` padrão da máquina (JDK 27) não compila; usar JDK 25.

## G. Estado do repositório
Branch `backend-architecture-review`; HEAD inicial = final = `0a5a177f`; sem commit/PR (165 entradas em `git status`, somando 2.1–2.3). Nenhuma chamada externa real foi feita. Fase 2.4 não iniciada.
