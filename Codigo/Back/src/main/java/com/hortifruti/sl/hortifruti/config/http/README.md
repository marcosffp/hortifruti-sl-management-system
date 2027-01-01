# com.hortifruti.sl.hortifruti.config.http

Peças comuns dos `RestClient` de integração, que preservam o comportamento do antigo `RestTemplate`.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `LegacyAccept.java` | classe utilitária | Cabeçalho `Accept` que o `RestTemplate` enviava sozinho e o `RestClient` não envia; fixado para a migração não mudar a requisição. |
| `EagerStatusInterceptor.java` | `ClientHttpRequestInterceptor` | Mantém `ResourceAccessException` para falha de rede ao enviar/aguardar a resposta sobre `HttpURLConnection`. |
