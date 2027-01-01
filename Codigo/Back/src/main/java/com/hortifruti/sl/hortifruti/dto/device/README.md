# com.hortifruti.sl.hortifruti.dto.device

DTOs do pareamento de dispositivo.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `IniciarPareamentoResponse.java` | `record` | Código de 6 dígitos e validade. |
| `ConfirmarPareamentoRequest.java` | `record` | Código digitado no celular. |
| `ConfirmarPareamentoResponse.java` | `record` | Retorno interno: o `deviceToken` só vira cookie `httpOnly`, nunca vai no corpo. |
| `PareamentoConfirmadoResponse.java` | `record` | Corpo público da confirmação (sem o token). |
| `PareamentoStatusResponse.java` | `record` | Se o celular já tem vínculo válido. |
| `DispositivoResponse.java` | `record` | Dispositivo vinculado, para listagem. |
