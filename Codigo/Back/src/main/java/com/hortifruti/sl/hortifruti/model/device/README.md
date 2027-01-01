# com.hortifruti.sl.hortifruti.model.device

Dispositivo pareado.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `DispositivoVinculado.java` | `@Entity` | Vínculo celular ↔ usuário criado uma vez por pareamento (código de 6 dígitos) e reaproveitado nas capturas; só o hash do `device_token` é persistido. |
