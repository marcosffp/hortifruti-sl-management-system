# com.hortifruti.sl.hortifruti.model.user

Autenticação e proteção de login (usadas só pelo domínio de usuário). `User`, `Role` e `AuthenticatedUser` ficam na raiz de `model` por serem identidade compartilhada.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `RefreshToken.java` | `@Entity` (`refresh_tokens`) | Refresh token rotativo, por `userId` (FK crua); guarda `tokenHash`, `expiresAt`, `revokedAt`. |
| `LoginAuditLog.java` | `@Entity` (`login_audit_logs`) | Auditoria de toda tentativa de login; `FailureReason` (`USER_NOT_FOUND`, `BAD_PASSWORD`, `ACCOUNT_LOCKED`, `IP_LOCKED`). |
| `LoginLockout.java` | `@Entity` (`login_lockouts`) | Lockout progressivo por conta ou IP (`IdentifierType`); único em `(identifier_type, identifier)`. |
