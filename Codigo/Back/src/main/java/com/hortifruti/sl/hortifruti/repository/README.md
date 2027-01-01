# com.hortifruti.sl.hortifruti.repository

Repositórios Spring Data JPA. Na raiz fica só `UserRepository` (identidade compartilhada). Repositórios específicos de cada domínio de negócio ficam em subpacotes.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `UserRepository.java` | `JpaRepository<User, Long>` | Entidade `User`. `findByUsername(String)` busca usuário por login; `findByRole` (`@Query`) lista usuários por `Role`; `getUsersCount`/`getUsersCountByRole` (`@Query`) retornam contagens totais e por papel. |

## Subpacotes

- `billet/` — repositório de arquivos de boleto armazenados (ver billet/README.md).
- `climate/` — repositório de produtos por categoria de temperatura (ver climate/README.md).
- `finance/` — repositórios de extratos e transações bancárias (ver finance/README.md).
- `googleauth/` — repositório de credenciais OAuth2 do Google persistidas no banco (ver googleauth/README.md).
- `invoice/` — repositório de XML de notas fiscais armazenadas (ver invoice/README.md).
- `purchase/` — repositórios de clientes, compras, agrupamentos, capturas, tabelas de preço e logs (ver purchase/README.md).
- `cielo/` · `device/` · `freight/` · `operation/` · `product/` · `user/` — um repositório por entidade dos subpacotes homônimos de `model` (ver o README de cada um).

## Localização atual (Etapa 4)

`RefreshTokenRepository`, `LoginAuditLogRepository`, `LoginLockoutRepository` → `repository.user`; `DispositivoVinculadoRepository` → `repository.device`; `FreightConfigRepository` → `repository.freight`. `UserRepository` fica na raiz (identidade compartilhada, ver `model/README.md`).
