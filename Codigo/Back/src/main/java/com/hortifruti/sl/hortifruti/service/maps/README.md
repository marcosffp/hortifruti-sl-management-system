# com.hortifruti.sl.hortifruti.service.maps

Consultas de mapas para o frontend: valida a entrada, aplica a cota por pessoa e só então chama o fornecedor.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `MapsService.java` | `@Service` | Autocomplete, detalhes e rota. A cota é consumida antes da chamada externa, inclusive quando o fornecedor falha. |
| `UsageQuota.java` | `interface` | Cota de uso por pessoa autenticada para operações que custam dinheiro. |
| `InMemoryUsageQuota.java` | `@Component` | Implementação em memória, **por instância** (com mais de uma instância o limite efetivo multiplica). Limites por minuto em `MAPS_QUOTA_AUTOCOMPLETE`, `MAPS_QUOTA_DETAILS` e `MAPS_QUOTA_ROUTE`. |
| `MapsOperation.java` | `enum` | Operações com cota própria. |
