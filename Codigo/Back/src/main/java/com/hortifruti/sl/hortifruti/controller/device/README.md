# com.hortifruti.sl.hortifruti.controller.device

Pareamento de celular para captura de notas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `DispositivoController.java` | `@RestController` (`/api/dispositivos`) | `POST /pareamento/iniciar`, `POST /pareamento/confirmar` (público; `device_token` só em cookie `httpOnly`), `GET /pareamento/status`, `POST /pareamento/desvincular`, `GET` lista e `DELETE /{id}` revoga. |
