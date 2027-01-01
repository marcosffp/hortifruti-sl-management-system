# com.hortifruti.sl.hortifruti.config.realtime

Configuração do WebSocket de tempo real.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `RealtimeWebSocketConfig.java` | `@Configuration`, `@EnableWebSocket` | Registra o endpoint `/ws/realtime`; handler e interceptor de handshake ficam em `websocket/`. |
