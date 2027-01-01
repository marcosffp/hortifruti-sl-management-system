# com.hortifruti.sl.hortifruti.repository.user

Autenticação.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `RefreshTokenRepository.java` | `JpaRepository` | `findByTokenHash`, `revokeAllActiveByUserId` e `deleteAllExpiredBefore`. |
| `LoginAuditLogRepository.java` | `JpaRepository` | CRUD do log de auditoria de login. |
| `LoginLockoutRepository.java` | `JpaRepository` | `findByIdentifierTypeAndIdentifier`, usado no lockout. |
