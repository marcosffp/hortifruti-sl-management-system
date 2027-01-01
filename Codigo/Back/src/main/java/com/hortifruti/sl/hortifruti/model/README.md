# com.hortifruti.sl.hortifruti.model

Pacote raiz das entidades JPA e enums de domínio. Contém a identidade compartilhada (`User`, `Role`, `AuthenticatedUser`) e enums compartilhados entre subpacotes, além das entidades específicas de cada domínio de negócio nas subpastas.

`package-info.java` define a convenção de modelagem do projeto: usar `@ManyToOne`/`@OneToMany` quando a entidade "pertence" a outra no mesmo domínio (ex.: `Purchase.client`), e usar uma FK crua (`Long xId`) quando a referência é fraca ou cross-domain (ex.: `CombinedScore.clientId`, `BilletFile.combinedScoreId`).

## Arquivos

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `User.java` | `@Entity` (`users`) | Usuário do sistema, implementa `UserDetails` (Spring Security). Campos: `username` (único), `password`, `position`, `role` (`@Enumerated` de `Role`). Gera `GrantedAuthority` como `ROLE_<role>`. |
| `Role.java` | Enum | Papéis de usuário: `MANAGER`, `EMPLOYEE`. Método `fromString` lança `IllegalArgumentException` se valor inválido/vazio. |
| `FileStatus.java` | Enum | Status de arquivos armazenados (boletos, XMLs de nota fiscal): `ACTIVE`, `CANCELLED`. Usado por `model.billet.BilletFile` e `model.invoice.FiscalNoteXmlStorage`. |
| `package-info.java` | Documentação de pacote | Define a convenção de modelagem de relacionamentos (associação JPA vs. FK crua) usada em todo o pacote `model` e subpacotes. |

## Subpacotes

- `billet/` — arquivo de boleto (`BilletFile`) armazenado no Cloudflare R2.
- `climate/` — produto climático, categorias de temperatura e recomendação sazonal.
- `finance/` — extrato bancário, transação e enums de conciliação financeira.
- `googleauth/` — credencial OAuth2 do Google (Drive/Gmail) persistida no banco, criptografada em repouso.
- `invoice/` — armazenamento de XML/DANFE de nota fiscal e anulações de NF-e.
- `notification/` — enums de canal, tipo e destinatário de notificações.
- `purchase/` — cliente, compra, produtos de nota, agrupamento (`CombinedScore`), capturas de nota, tabela de preços por cliente e logs de rastreio.
- `cielo/` — recebimentos de cartão (vendas, recebimentos, cargas, alertas).
- `device/` — dispositivo pareado (`DispositivoVinculado`).
- `freight/` — configuração de frete.
- `operation/` — operações externas (NF-e/boleto) e operações idempotentes.
- `product/` — produto fiscal e histórico de peso de caixa.
- `user/` — refresh token, auditoria e lockout de login.

## Localização atual (Etapa 4)

`RefreshToken`, `LoginAuditLog` e `LoginLockout` (usados só pelo domínio de usuário/login) foram para `model.user`; `DispositivoVinculado` para `model.device`; `FreightConfig` para `model.freight`. `User`, `Role` e `AuthenticatedUser` ficam na raiz de propósito: são a identidade compartilhada por vários domínios (realtime, compras, filtros de segurança) e `DependencyCycleAnalysisTest` trata a raiz da camada como base comum — colocá-las em `model.user` fecha ciclos entre domínios (testado e revertido). `FileStatus` fica na raiz pelo mesmo motivo (usado por billet, invoice e purchase).
