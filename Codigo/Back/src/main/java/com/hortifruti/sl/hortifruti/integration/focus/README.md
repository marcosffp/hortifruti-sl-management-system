# com.hortifruti.sl.hortifruti.integration.focus

Cliente HTTP da Focus NFe (NF-e). Único ponto de contato com a API; a camada de aplicação decide só pela classificação das falhas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FocusNfeApiClient.java` | `@Component` | Emissão, consulta e cancelamento de NF-e. |
| `FocusNfeRestClientConfig.java` | `@Configuration` | `RestClient` único da integração, usado também no download de XML/DANFE. |
| `FocusNfeFailures.java` | classe utilitária | Classifica a falha em "não existe", "rejeição definitiva" ou "desfecho incerto" sem expor as exceções do cliente HTTP. |
| `FocusFile.java` | `enum` | Tipo de arquivo baixado (enviado no `Accept`); `ANY` não restringe o formato. |
