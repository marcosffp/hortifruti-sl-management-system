# com.hortifruti.sl.hortifruti.config.auth

Configuração de segurança da API: `SecurityFilterChain`, filtros (JWT, dispositivo vinculado, rate limiting) e primitivas de token (JWT, hash de token opaco, blocklist). A lógica de aplicação de autenticação (login, proteção contra brute-force, refresh tokens, pareamento de dispositivos) mora em `service.user` e `service.device`.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `DeviceTokenValidator.java` | interface | Porta mínima (uma operação) que `DeviceTokenAuthFilter` usa para validar o token do dispositivo. Definida em `config` e implementada por `service.device.DispositivoVinculadoService`, de modo que a dependência aponte de `service` para `config` e a configuração não conheça o service concreto. |
| `DeviceTokenAuthFilter.java` | `@Component` (`OncePerRequestFilter`) | Autentica o cookie `device_token`: concede só `ROLE_DEVICE_CAPTURE` (nunca a role do usuário), limite de 15 req/min por dispositivo (429). |
| `HttpRequestUtils.java` | classe utilitária (final, construtor privado) | Resolve o IP real do cliente a partir do header `X-Forwarded-For` (a aplicação roda atrás de proxies — Railway e rewrite do Next.js — então `getRemoteAddr()` sempre retornaria o IP do proxy) e o `User-Agent` da requisição. Usado por `service.user.Auth`/`RateLimitingFilter` para rate limiting e lockout por IP; movida de `util/` por só ser usada neste pacote. |
| `RateLimitingFilter.java` | `@Component` (`OncePerRequestFilter`) | Limita requisições por combinação IP+endpoint usando Bucket4j (10 requisições/minuto por bucket), retornando HTTP 429 quando excedido. |
| `SecurityConfig.java` | `@Configuration` (`@EnableWebSecurity`, `@EnableMethodSecurity`) | Define a `SecurityFilterChain`: CORS, CSRF desabilitado (API stateless), sessão stateless, lista de rotas públicas (`/auth/**`, Swagger, callback OAuth2 do Google) e regras de role por domínio (produtos/recomendações exigem MANAGER; notificações aceitam EMPLOYEE ou MANAGER exceto os endpoints de teste/diagnóstico; leitura de clientes/usuários aceita EMPLOYEE). Registra `RateLimitingFilter` e `SecurityFilter` na cadeia. |
| `SecurityFilter.java` | `@Component` (`OncePerRequestFilter`) | Valida a origem da requisição (defesa contra CSRF via cookie cross-site), extrai o token (header `Authorization` ou cookie `auth_token`) e popula o `SecurityContextHolder` a partir do JWT validado. |
| `TokenBlocklist.java` | `@Component` | Denylist em memória de JWTs revogados, usada para que `/auth/logout` invalide o token imediatamente. Válido apenas para deployment de instância única (perde estado em restart). |
| `TokenHasher.java` | `@Component` | Geração e hash SHA-256 de tokens opacos (refresh token e token de dispositivo). |
| `TokenConfiguration.java` | `@Component` | Geração (HMAC256), validação e revogação de JWT (biblioteca auth0), incluindo claims `id` e `role`. Consulta o `TokenBlocklist` antes de validar. |
| `SecurityErrorResponses.java` | classe utilitária | Corpo JSON padronizado das respostas 401/403 geradas pelo filtro de segurança, alinhado ao formato do `GlobalExceptionHandler`. |
