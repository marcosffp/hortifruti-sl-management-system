# com.hortifruti.sl.hortifruti.controller.maps

Consultas de mapas do frontend (sessão `MANAGER` ou `EMPLOYEE`). A chave do Google e o endereço do OSRM ficam só no backend.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `MapsController.java` | `@RestController` (`/maps`) | `GET /places/autocomplete`, `GET /places/details` e `POST /route` (linha da rota), com cota por usuário. |
