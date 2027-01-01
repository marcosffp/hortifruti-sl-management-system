# com.hortifruti.sl.hortifruti.websocket

Transporte WebSocket de `/ws/realtime` (canal servidor → PC). Direção das dependências: `config.realtime.RealtimeWebSocketConfig` → `websocket` → `service.realtime`; nada do negócio depende deste pacote e ele não conhece entidades, repositórios nem outros domínios (regras em `ConfigBoundaryRulesTest`).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `AuthHandshakeInterceptor.java` | `@Component` | Autentica o handshake trocando o ticket de uso único (`RealtimeTicketService`) pelo `usuarioId`, guardado nos atributos da sessão. Recusa ticket ausente/inválido/expirado/já consumido. |
| `RealtimeWebSocketHandler.java` | `@Component` | Registra a sessão ao conectar e a remove ao desconectar em `RealtimeNotificationRegistry`; mensagens do cliente são ignoradas. |

O endpoint, as origens permitidas e o interceptor continuam declarados em `config.realtime.RealtimeWebSocketConfig`; eventos e payloads JSON em `service.realtime`.
