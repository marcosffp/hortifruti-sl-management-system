# com.hortifruti.sl.hortifruti.exception.maps

Exceções do módulo de mapas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `MapsProviderException.java` | `RuntimeException` | Falha do fornecedor (Google Places/OSRM); mensagem genérica, detalhes só no log. |
| `MapsQuotaExceededException.java` | `RuntimeException` | Cota por minuto do usuário excedida. |
