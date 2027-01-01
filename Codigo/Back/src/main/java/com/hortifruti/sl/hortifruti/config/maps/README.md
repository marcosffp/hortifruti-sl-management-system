# com.hortifruti.sl.hortifruti.config.maps

Configuração do cliente HTTP das consultas de mapas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `MapsRestClientConfig.java` | `@Configuration` | `RestClient` do Google Places e do OSRM: prazo curto e nenhum redirecionamento (a chave não pode vazar para outro host). |
