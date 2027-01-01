# com.hortifruti.sl.hortifruti.integration.googlemaps

Google Maps Distance Matrix.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `DistanceMatrixClient.java` | `@Component` | Monta a URL (origem/destino/chave), faz o GET e converte a resposta em distância e duração. Falhas de transporte propagam como exceções do `RestClient`. |
