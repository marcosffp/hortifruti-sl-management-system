# com.hortifruti.sl.hortifruti.service.realtime

Notificação em tempo real por WebSocket.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `RealtimeNotificationRegistry.java` | `@Component` | Registro em memória das conexões abertas por usuário; empurra eventos (pareamento concluído, extração de captura terminada). |
| `RealtimeTicketService.java` | `@Component` | Ticket de uso único e vida curta que autentica o handshake de `/ws/realtime` (o cookie de sessão não chega ao WebSocket por causa do rewrite same-origin do Next). |
