# com.hortifruti.sl.hortifruti.integration

Clientes HTTP de sistemas externos, um subpacote por fornecedor. Só transporte e classificação de falhas; regra de negócio fica em `service.*`. Regras executáveis em `IntegrationBoundaryRulesTest`; `RestTemplate` é proibido em produção (tudo usa `RestClient`).

- `bb/` — Banco do Brasil (saldo e extrato, mTLS) (ver `bb/README.md`).
- `sicoob/` — Sicoob (boletos e extrato, mTLS) (ver `sicoob/README.md`).
- `focus/` — Focus NFe (emissão, consulta e cancelamento de NF-e).
- `gemini/` — Google Gemini (extração de notas por foto) (ver `gemini/README.md`).
- `googlemaps/` — Distance Matrix (frete).
- `maps/` — Google Places e OSRM (autocomplete e rota do mapa de frete).
- `openweather/` — previsão do tempo (ver `openweather/README.md`).
- `whatsapp/` — UltraMsg.
