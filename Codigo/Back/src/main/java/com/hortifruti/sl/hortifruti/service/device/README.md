# com.hortifruti.sl.hortifruti.service.device

Dispositivos vinculados (celular de captura de notas) a um usuário autenticado.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `DispositivoVinculadoService.java` | `@Service` | Pareamento por código de 6 dígitos em memória (TTL curto, uso único, um por usuário), emissão do token opaco (só o hash é persistido), validação do token com revogação automática por inatividade (90 dias), listagem e revogação. Notifica o PC via `service.realtime`. Implementa `config.auth.DeviceTokenValidator` (porta usada por `DeviceTokenAuthFilter`). Movido de `config.auth` na Etapa 2.5, sem mudança de comportamento. |
