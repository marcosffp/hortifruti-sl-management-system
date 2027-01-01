# com.hortifruti.sl.hortifruti.service.user

Cadastro e administração de usuários do sistema (papéis MANAGER/EMPLOYEE), incluindo validação de senha e nome de usuário único. Também concentra a aplicação de autenticação (login, proteção contra brute-force e refresh tokens); a configuração de segurança (filtros, `SecurityFilterChain`, JWT) fica em `config.auth`.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `UserService.java` | `@Service` | Cria usuário com senha codificada (`PasswordEncoder`); atualiza usuário por username ou por ID (valida tamanho de senha entre 4-20 caracteres, unicidade de username ao trocar); exclui por username; lista usuários por papel ou todos; retorna contagem total de usuários e por papel (`UsersCountResponse`). |
| `Auth.java` | `@Component` | Orquestra o login: valida credenciais via `LoginProtectionService`/`PasswordEncoder`, gera o JWT e usa mensagem de erro genérica idêntica para usuário inexistente, senha incorreta e conta/IP bloqueados (evita enumeration attack). Movido de `config.auth` (Etapa 2.5). |
| `LoginProtectionService.java` | `@Component` | Brute-force protection: contadores independentes por conta e por IP, lockout progressivo (15min/1h/24h), reset após período limpo, e-mail de alerta com throttle e auditoria em `LoginAuditLog`/`LoginLockout` (MySQL). Movido de `config.auth`. |
| `RefreshTokenService.java` | `@Component` | Emissão e rotação de refresh tokens; reuso de token revogado revoga todas as sessões do usuário. Movido de `config.auth`. |
| `RefreshTokenCleanupService.java` | `@Service` | Job agendado (cron diário, 3h) que remove refresh tokens expirados. Movido de `config.auth`. |
