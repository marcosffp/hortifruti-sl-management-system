# com.hortifruti.sl.hortifruti.config.email

Configuração do `RestClient` genérico (OpenWeather, Distance Matrix, UltraMsg).

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `GenericRestClientConfig.java` | `@Configuration` | Declara o `genericRestClient` (timeouts de conexão/leitura de 30s; usado por OpenWeather, Distance Matrix e UltraMsg). O nome é deliberadamente diferente de `restClient`/`restTemplate` para não colidir por autowiring de nome com os beans mTLS (`bbRestClient`, `billetRestClient`) caso um `@Qualifier` seja perdido — incidente já ocorrido em produção. |
