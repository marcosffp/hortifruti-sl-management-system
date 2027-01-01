# com.hortifruti.sl.hortifruti.config.gemini

Configuração do cliente HTTP usado pela extração de notas via Gemini Vision (`GeminiExtractionService`, em `service.purchase`).

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `GeminiRestClientConfig.java` | `@Configuration` | Declara o `geminiRestClient` (o usado pelo `GeminiApiClient`) com timeout de conexão/leitura vindo de `gemini.timeout.ms` (não usa o `genericRestClient` compartilhado porque o envio de imagem pode legitimamente demorar mais que as demais integrações). |
| `GeminiCallException.java` | `RuntimeException` | Falha na chamada ao Gemini. |
| `GeminiUnavailableException.java` | `RuntimeException` | Gemini indisponível (503); dispara o retry com backoff. |
