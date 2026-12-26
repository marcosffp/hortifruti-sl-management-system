# Etapa 4 — 04. Qualidade e confiabilidade (Fase 4.6)

Escopo honesto: o que foi **medido ou provado** está marcado; o que foi só **lido** está dito como leitura. Nada abaixo foi "resolvido" apenas por análise.

## 1. Transações

- **Mudança desta etapa:** `UserService.updateUser` e `updateUserById` passaram a `@Transactional`, para que a nova senha e a revogação dos refresh tokens (`RefreshTokenService.revokeAllForUser`, também `@Transactional`, mesma transação) sejam atômicas. Provado no E2E: senha recusada por tamanho (400) **não** derruba a sessão; troca válida derruba todas. Nenhuma chamada externa dentro dessa transação.
- **Preservado da Etapa 2:** `TransactionBoundaryRulesTest` (2), `TransactionBoundaryCharacterizationTest` (7), `RefreshTokenService.rotate` com `noRollbackFor = TokenException`, pós-commit do R2. Todos verdes na suíte final. Não foi reaberta nenhuma fronteira transacional existente.
- **Não revisado a fundo (leitura):** as demais transações de `invoice`/`billet`/`finance`. Foram cobertas na Etapa 2; sem evidência nova de problema nesta etapa.

## 2. Concorrência

| Ponto | Situação |
|---|---|
| Rotação de refresh token | Já trata a corrida legítima (trava pessimista `FOR UPDATE` + janela de 10 s) e o reuso malicioso (revogação em massa). Reconfirmado pelo E2E (rotaciona; token rotacionado novo também funciona). |
| Lockout de login | Persistido no MySQL (por conta e por IP); coberto por `LoginProtectionServiceMysqlIntegrationTest` (Etapa 2) e pelo E2E (8 falhas → conta bloqueada, resposta genérica). |
| Sessão derrubada por troca de senha vs. requisição em voo | Uma requisição já autorizada antes da troca termina normalmente; a próxima falha. Sem condição de corrida de dados. |
| `InitialDataService.createInitialUsersIfEmpty` (`count()==0`) com 2 instâncias subindo juntas | **Possível**, não provada: ambas veem 0 usuários, a segunda esbarra em `uk_users_username` e a subida falha (o orquestrador reinicia e passa). Deploy atual é single-instance; **não** foi adicionado lock. Registrado em `06` (R-5). |
| Jobs `@Scheduled` em múltiplas instâncias | `RefreshTokenCleanupService` (delete idempotente) e a evicção do rate limit são seguros; `ExternalOperationRecoveryJob` e o alerta de armazenamento (não agendado) precisam de coordenação **se** escalar (`03`, `06`). |

## 3. Persistência e consultas

**Não houve medição.** Não foi feita análise de planos, contagem de queries ou perfil de carga; portanto **nenhum índice, migration ou consulta foi alterada**. O que se sabe por leitura: `getAllUsers` usa `findAll` (tabela de poucas linhas), e os acessos de autenticação têm índice único em `users.username` e, em `refresh_tokens`, índice único em `token_hash` e `idx_refresh_tokens_user_id` (este último serve à nova revogação por usuário) — conferido no `schema-producao-2026-12-15.sql`. Qualquer afirmação de N+1/gargalo exigiria o log de queries de um cenário real: item R-6 da Etapa 5.

## 4. Tratamento de exceções

- Revisados os 9 `catch` com corpo vazio: 7 são *fallback* de parsing deliberado e comentado; `TokenConfiguration.revokeToken` ignora token já inválido (correto no logout); `ExternalOperationRecoveryJob` engolia sem log a falha de registrar a tentativa de conciliação → **agora loga `warn`**.
- Nenhum `printStackTrace`. `catch (Exception)` genérico em filtros de segurança: `SecurityFilter` separa `TokenException` (401) de falha inesperada (503, sem vazar texto — teste `bancoIndisponivel`), correto e preservado.
- `GlobalExceptionHandler` (Etapa 3) intocado; o corpo de erro dos filtros agora segue o mesmo contrato (`02`, §2).
- Perda de causa original: os pontos revisados preservam `cause` (`TokenException(msg, e)`, `BackupException`).

## 5. Qualidade dos testes

Adicionados, todos sobre comportamento observável (não sobre implementação):

| Teste | Nº | Prova |
|---|---:|---|
| `AuthenticationEndToEndMysqlTest` | 19 | login real → JWT real → rota protegida; logout; refresh; troca de senha (própria e por gerente); usuário removido/renomeado; rebaixamento de role; token expirado/adulterado/`alg:none`/outro emissor/outro segredo; senha temporária; CSRF/CORS; lockout |
| `SecurityFilterChainRealTest` | +3 (38) | token anterior à troca de senha; token legado sem `cv`; corpo padronizado dos erros da cadeia |
| `RateLimitingFilterMemoryTest` | 3 | teto de buckets; IP abusivo continua limitado; comportamento normal preservado |
| `RequestIdFilterTest` | +2 (6) | redispatch assíncrono reaproveita o id e limpa o MDC; header do cliente continua ignorado |

**Verificação de que os testes pegam a falha (mutação):** (a) desligar `revokeAllForUser` + `assertCredentialCurrent` → 5 testes falham (`tokenAnteriorATrocaDeSenha`, `tokenLegadoSemVersaoDaCredencial`, `redefinicaoPorGerenteAfetaSoOAlvo`, `tokenLegadoSemVersao`, `trocaDeSenhaEncerraSessoes`); (b) desligar o teto do rate limit → 2 de 3 falham. Código original restaurado e conferido depois de cada mutação.

Atualizados por mudança **intencional** de contrato (anônimo 403 → 401, corpo/Content-Type dos filtros): `AuthorizationMatrixCharacterizationTest` (1), `DeviceTokenAuthFilterCharacterizationTest` (2), `ExternalOperationControllerWebTest` (1), `SecurityFilterChainRealTest` (4). Em cada um a asserção anterior descrevia exatamente o comportamento corrigido (S-2/S-3); nenhuma asserção de *permissão* foi relaxada (quem é barrado continua barrado, só muda 403→401 para o anônimo).

Lacunas conhecidas: sem teste de **expiração real por relógio** (usa JWT assinado já vencido; `jwt.expiration-minutes` tem granularidade de minuto); sem teste de múltiplas instâncias; frontend sem runner.
