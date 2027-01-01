# com.hortifruti.sl.hortifruti.controller.cielo

Endpoint dos recebimentos de cartão (Cielo). Dados financeiros: somente `MANAGER`.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CieloRecebimentoController.java` | `@RestController` (`/api/recebimentos-cartao`) | `GET` consulta os recebimentos; `POST /importar` (multipart) envia os CSVs da Cielo. Trata `CieloErrosException` (422) e as confirmações/conflitos (409). |
