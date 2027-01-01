# com.hortifruti.sl.hortifruti.integration.maps

Clientes de mapas usados pelo frontend de frete.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `PlacesClient.java` | `@Component` | Google Places (autocomplete e detalhes); roda só no backend, a URL com a chave nunca vai para o log e falhas viram `MapsProviderException` genérica. |
| `OsrmClient.java` | `@Component` | Rotas compatíveis com OSRM (`/route/v1/driving`); servidor configurável em `osrm.base-url`. Respostas inesperadas são registradas em log. A rota só desenha a linha no mapa; o frete não depende dela. |
