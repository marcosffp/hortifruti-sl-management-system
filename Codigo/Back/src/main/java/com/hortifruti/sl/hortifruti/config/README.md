# com.hortifruti.sl.hortifruti.config

Configurações do Spring (declaração de beans, propriedades, filtros e segurança, infraestrutura técnica de inicialização). **Não contém lógica de aplicação nem depende de `service..`** (regra executável em `ConfigBoundaryRulesTest`): services, dados iniciais e clientes de integração ficam em `service.*` e `integration.<fornecedor>`.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `Base64FileDecoder.java` | `@Component` | Decodifica para arquivos temporários em disco os segredos Base64 vindos de variáveis de ambiente: credenciais do Google Drive, certificado PFX (e-CNPJ, usado por Sicoob/BB) e chave PEM. Usado na inicialização (`Base64FilesInitializer`) e por `MtlsRestClientFactory`. |
| `SwaggerConfig.java` | `@Component` | Define o bean `OpenAPI` customizado (título, versão, esquema de segurança Bearer JWT e suporte a upload multipart) usado pelo springdoc/Swagger UI. |
| `Base64FilesInitializer.java` | `@Component` (`CommandLineRunner`, `@Order(0)`) | Decodifica na subida os segredos Base64 (credenciais do Google Drive, PFX, PEM) para arquivos temporários. Roda ANTES da inicialização de dados. Antes fazia parte de `UserInitializer`. |
| `JacksonConfig.java` | `@Configuration` | Define o `ObjectMapper` `@Primary` GLOBAL da aplicação (módulo `JavaTimeModule`, datas não seriais como timestamp, tolerância a beans vazios e propriedades desconhecidas, limite de aninhamento 2000). Movido de `config.billet`: a configuração é global, não específica de boleto. |
| `AsyncExecutorConfig.java` | `@Configuration` | Executores do `@Async` (notificações, backup, extração de capturas). |
| `RequestIdFilter.java` | `Filter` | Gera o `requestId` (UUID) de cada requisição, põe no log (MDC) e devolve no header `X-Request-Id` e no corpo de erro. |

## Subpacotes

- `auth/` — autenticação, JWT, proteção contra brute-force, rate limiting e refresh tokens (ver `auth/README.md`).
- `notification/` — `NotificationEnvironmentGuard` (bloqueio de envios reais no ambiente de homologação).
- `realtime/` — `RealtimeWebSocketConfig`: registra o endpoint `/ws/realtime`; handler e interceptor ficam em `websocket/`.
- `email/` — `RestClient` genérico (`GenericRestClientConfig`: OpenWeather, Distance Matrix, UltraMsg; ver `email/README.md`).
- `http/` — peças comuns dos `RestClient` de integração: `LegacyAccept` (o `Accept` que o antigo `RestTemplate` enviava e o `RestClient` não) e `EagerStatusInterceptor` (mantém `ResourceAccessException` em falha de rede de requisições com corpo sobre `HttpURLConnection`).
- `freight/` — propriedades de configuração de cálculo de frete (ver `freight/README.md`).
- `ssl/` — infraestrutura compartilhada de mTLS reaproveitada por BB e Sicoob (ver `ssl/README.md`).
- `storage/` — configuração do cliente S3 para Cloudflare R2 (ver `storage/README.md`).

## Onde foi parar o que NÃO é configuração (Etapa 2.5)

- `service/user`: `Auth`, `LoginProtectionService`, `RefreshTokenService`, `RefreshTokenCleanupService`.
- `service/device`: `DispositivoVinculadoService` (implementa `config.auth.DeviceTokenValidator`).
- `service/bootstrap`: `InitialDataInitializer` (antes `UserInitializer`) e `FiscalProductInitializer`.
- `websocket`: `RealtimeWebSocketHandler`, `AuthHandshakeInterceptor`.
- `http/` — ver acima (`LegacyAccept`, `EagerStatusInterceptor`).
- `maps/` — `MapsRestClientConfig`: `RestClient` do Places/OSRM (prazo curto, sem redirecionamento).
