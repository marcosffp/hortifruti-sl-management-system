# Etapa 4 — 02. Auditoria de segurança (Fases 4.3 e 4.4)

Fluxo auditado: `RequestIdFilter` → `CorsFilter` → `RateLimitingFilter` → `DeviceTokenAuthFilter` → `SecurityFilter` (JWT) → `AuthorizationFilter` (matchers) → `@PreAuthorize` → controller. Leitura de código + testes contra a cadeia real e contra MySQL real.

## 1. Achados

Severidade = impacto × explorabilidade neste sistema (single-instance, usuários internos).

| ID | Achado | Evidência | Sev. | Estado |
|---|---|---|---|---|
| S-1 | **Trocar a senha não derrubava sessões.** Access token seguia válido até expirar (`jwt.expiration-minutes`, 60) e o **refresh token seguia emitindo access tokens por até 30 dias**. Um token roubado sobrevivia à "recuperação" da conta. Valia para `PUT /users` e `PUT /users/{id}` (gerente redefinindo a senha de outro). | `UserService.changePassword` só gravava o hash; nenhum teste cobria. Mutação desta etapa (desligar a correção) quebra 5 testes. | **Alta** | **Corrigido** |
| S-2 | **Anônimo em rota protegida recebia 403**, mas o `fetchInterceptor` só renova a sessão em **401**. Com o cookie `auth_token` vencido (some do navegador após 60 min) a requisição chegava anônima → 403 → sem `/auth/refresh` automático. O javadoc do interceptor e de `TokenException` já assumiam "token ausente = 401". | `SecurityFilterChainRealTest` (3.8, achado 1) e `AuthorizationMatrixCharacterizationTest.anonimoRecebe403…` | Média | **Corrigido** (401) |
| S-3 | **Respostas de erro da cadeia sem `Content-Type`** e com formato próprio (`{"erro":…}`, `mensagem`, rate limit `{"error": "<frase em inglês>"}`), sem `requestId`/`timestamp`. | 3.8 §achado 4 | Baixa | **Corrigido** (ver §3) |
| S-4 | **Usuário inexistente respondia mais rápido que senha errada** (BCrypt só roda no 2º caso): o tempo de resposta enumerava contas, anulando a mensagem genérica. | `Auth.autenticar` | Baixa | **Corrigido** (BCrypt fictício) |
| S-5 | **Rate limit sem teto de memória.** Chave `ip:URI`; um cliente que varia o caminho (`/x/1`, `/x/2`…) cria um bucket por requisição até o TTL (10 min). | `RateLimitingFilterMemoryTest` (mutação: sem o teto o teste falha — ver `05`) | Média (DoS por memória) | **Corrigido** (teto + bucket por IP) |
| S-6 | `PUT /users` ("troca da própria senha") **não confere `request.username` com o principal**. | `UserController.updateUser` | Baixa: exige `MANAGER`, e `MANAGER` já redefine qualquer senha em `PUT /users/{id}`; sem escalada | **Não alterado** — decisão D-4 |
| S-7 | **Blocklist, rate limit, lockout em memória** (single-instance). Em N instâncias: logout vale só na instância que o recebeu; cotas multiplicam por N. | `TokenBlocklist`, `RateLimitingFilter` (documentado no código) | Média se escalar | **Não alterado** — D-2 |
| S-8 | Senha temporária do admin inicial sai no **stdout** na subida em `prod`. O comentário diz "não é logada", mas o stdout do Railway é o agregador de logs. | `InitialDataService.createBootstrapManager` | Média (1× por instalação, troca obrigatória no 1º login) | **Corrigido na Etapa 4.1** (D-3) |
| S-9 | `jwt.secret` sem validação de força (HMAC256 aceita qualquer tamanho). | `TokenConfiguration` | Baixa (segredo por ambiente, via env) | **Não alterado** — registrado |
| S-10 | **Operações financeiras sem restrição de perfil além do catch-all.** `BilletController` (gerar, cancelar, `cancel-by-number`, `mark-paid`), `CombinedScoreCancellationController` (`DELETE /combined-scores/{id}`) e `CombinedScoreController` não têm `@PreAuthorize`; só o matcher `anyRequest().hasAnyRole(EMPLOYEE, MANAGER)` os protege. Logo um **EMPLOYEE** cancela boleto, marca como pago e exclui agrupamento. Não é escalada nem IDOR (o perfil é o previsto pela regra central), mas é permissão ampla numa área de dinheiro. | `grep PreAuthorize controller/billet controller/billing controller/purchase/CombinedScoreController` → 0 | Média (regra de negócio) | **Não alterado** — D-7 |

Não encontrado: token aceito indevidamente (assinatura, emissor, expiração, `alg:none`, outro segredo, outro emissor — todos 401 nos testes); usuário removido/renomeado ainda autenticado (401); role vinda do claim (a role é lida do **banco** a cada requisição, rebaixar vale na hora); refresh reutilizável (rotação + revogação em massa em reuso, com janela de 10 s para a corrida legítima); IDOR em rotas de usuário (todas `MANAGER`, `@PreAuthorize` + matcher); device token virando sessão (só `POST /api/compras/notas/capturas`, nunca herda o acesso do dono).

## 2. Correções implementadas

### S-1 — sessões encerradas na troca de senha
- `User#getCredentialVersion()`: SHA-256 (16 hex) do hash BCrypt atual, calculado no getter (nada persistido, **sem migration**). O hash BCrypt tem sal e muda a cada troca; o valor não permite reconstruir senha nem hash.
- `TokenConfiguration.generateToken(AuthenticatedUser)` grava a versão no claim `cv`; `validate(token)` devolve `ValidatedToken(subject, cv)`; `assertCredentialCurrent` compara em tempo constante. `SecurityFilter` chama depois de carregar o usuário. Token **sem** `cv` é recusado (401): é o formato anterior; cada cliente renova uma vez via `/auth/refresh` e segue.
- `RefreshTokenService.revokeAllForUser(id)` (reusa a query `revokeAllActiveByUserId`), chamado em `UserService.changePassword`. `updateUser` e `updateUserById` agora são `@Transactional`: **senha nova e revogação ocorrem juntas ou nenhuma** (teste: senha recusada por tamanho não derruba a sessão).
- Efeito de contrato: quem troca a **própria** senha precisa entrar de novo (seu access e refresh também caem). É o comportamento esperado; ver D-1 (reemitir cookies seria alternativa de UX).

### S-2/S-3/4.4 — contrato de erro único na cadeia
`SecurityErrorResponses` (pacote `config.auth`) produz `{error, message, timestamp, requestId}` com `Content-Type: application/json;charset=UTF-8`, o mesmo formato do `GlobalExceptionHandler`, para: origem proibida, token inválido, indisponibilidade ao validar sessão, troca de senha obrigatória, rate limit, device token e — novos — o `AuthenticationEntryPoint` (401) e o `AccessDeniedHandler` (403) do `SecurityConfig`. Textos são constantes; nenhuma mensagem de exceção ou dado da requisição entra no corpo.

| Situação | Antes | Agora |
|---|---|---|
| Anônimo em rota protegida | 403, corpo vazio | **401** `{error:"Não Autenticado",…}` |
| Role insuficiente na cadeia (matcher) | 403, corpo vazio | 403 `{error:"Acesso Negado",…}` |
| Token inválido/expirado/revogado/credencial antiga | 401 `{"erro":…}` | 401 `{error:"Erro de Token",…}` + `erro` |
| Usuário do token removido | segue anônimo → 403 | segue anônimo → **401** |
| Origem forjada (se passar do CORS) | 403 `{"erro":…}` | 403 `{error:"Acesso Negado",…}` + `erro` |
| Troca de senha obrigatória | 403 `{"erro":"PASSWORD_CHANGE_REQUIRED","mensagem":…}` | 403 `{error:"Troca de senha obrigatória", code:"PASSWORD_CHANGE_REQUIRED",…}` + `erro` + `mensagem` |
| Falha ao validar sessão (banco) | 503 `{"erro":…}` | 503 `{error:"Serviço Indisponível",…}` + `erro` |
| Rate limit (IP e dispositivo) | 429 `{"error":"Too many requests…"}` | 429 `{error:"Muitas Requisições", message:<pt-BR>,…}` + header `Retry-After: 60` |

**Compatibilidade.** Os campos legados (`erro`, `mensagem`) foram **mantidos com o valor de antes**, para não quebrar em silêncio consumidores que o repositório não enxerga. Consumidores no frontend verificados:
- `fetchInterceptor.ts`: decide só por status (401 → refresh). **S-2 o beneficia.**
- `AuthContext.tsx` / `authService.ts`: status; no login lê `message || erro` (compatível).
- `cieloService.ts`: lia só `mensagem` → **alterado** para `message ?? mensagem` (3 pontos). Só então o alias `mensagem` do backend pode sair (D-6).
- `backupService.ts` já lê `message` (3.8). Nenhum código do front lê `PASSWORD_CHANGE_REQUIRED` nem `erro` de resposta de filtro.
- O front não tem `node_modules`/runner no repositório: a alteração de `cieloService.ts` foi **revisada por leitura, não executada**.

Caracterização das decisões herdadas da 3.8: (1) anônimo 403 → **401**, decidido (benefício S-2, contradizia a documentação do próprio front); (2) token inválido em rota pública (`/auth/me`, `/actuator/health`, `/backup/oauth2callback`) → **mantido 401**: é o que faz o front renovar a sessão em `/auth/me`; só `/auth`, `/auth/refresh`, `/auth/logout` ignoram token; (3) erros antes do `GlobalExceptionHandler` → mesmo formato; (4) `CorsFilter` ainda responde `Invalid CORS request` em texto simples para Origin estranha — **não alterado**: só afeta requisições cross-origin recusadas, que o navegador não deixa o script ler.

### S-4 — timing de login
`Auth` gera um hash BCrypt na subida (`@PostConstruct`, mesmo encoder e custo) e o compara com a senha digitada quando o usuário não existe.

### S-5 — teto no rate limit
`RateLimitingFilter.MAX_BUCKETS = 20_000`. Acima disso, chaves **novas** caem num bucket único do IP (`ip:*`, limite padrão 10/min); quem já tem bucket não muda. Provado por `RateLimitingFilterMemoryTest` (mapa limitado; IP que varia caminhos passa a levar 429; abaixo do teto o comportamento é o de antes: 11ª = 429, outra rota = outro bucket). Efeito colateral aceito: durante um ataque que encha o teto, usuários novos dividem o bucket do próprio IP.

## 3. Revisões sem alteração (com a razão)

| Tema | Conclusão |
|---|---|
| **CSRF desabilitado** | Correto para este modelo: API stateless, sem sessão de servidor. A autenticação por **cookie** é a exposição; mitigada por três camadas: `SameSite` (`None` em hml/prod por causa dos domínios separados — `Lax` só em local), `CorsFilter` (só `frontend.url`/`backend.url`, com credenciais) e o check de `Origin` do `SecurityFilter` em POST/PUT/PATCH/DELETE. Bearer não é enviado automaticamente pelo navegador. Habilitar o CSRF do Spring exigiria token no front sem ganho sobre as camadas atuais. Testado ponta a ponta: POST com cookie válido e `Origin` estranha → 403 e nada criado; `Origin` do front → 200. |
| **CORS** | Origens fixas (2), métodos explícitos, `allowedHeaders=*` com credenciais (aceitável porque a origem é fixa e não curinga). Preflight de origem estranha → 403 sem `Allow-Origin`. |
| **Cookies** | `HttpOnly` sempre; `Secure` + `SameSite=None` em hml/prod (verificado no `Set-Cookie` real); refresh com `Path=/api/auth` (o caminho que o navegador enxerga atrás do rewrite do Next); `Max-Age` coerente com o JWT/refresh; logout envia `Max-Age=0`. |
| **Matchers x `@PreAuthorize`** | Catch-all `hasAnyRole(EMPLOYEE, MANAGER)` em vez de `authenticated()` impede que `ROLE_DEVICE_CAPTURE` alcance rotas novas. `/users/**` e `/products/**` (`ProductController`, 8 `@PreAuthorize`) têm defesa dupla (matcher + `@PreAuthorize`); boletos, agrupamentos e `FiscalProductController` dependem só do matcher (S-10). Cobertos por `AuthorizationMatrixCharacterizationTest` (36) e `SecurityFilterChainRealTest` (38, inclui 12 caminhos alternativos sem 2xx). |
| **Device token** | Hash no banco, validado por requisição (revogação vale na hora), cota de 15/min **por dispositivo**, autoridade montada à mão e restrita a um endpoint; dono removido → 401. `bucketsPorDispositivo` não é evictado, mas é limitado pelo nº de dispositivos. |
| **Rate limit por IP** | `X-Forwarded-For` usa o **último** valor (o acrescentado pela infraestrutura); correto atrás de **um** proxy confiável. Se a topologia ganhar um proxy a mais (CDN), o IP vira o do proxy e todos dividem a cota — checar ao mudar a infra. Login tem proteção própria (lockout progressivo por conta e por IP, no MySQL). |
| **Swagger/actuator** | docs desabilitadas em hml/prod; só `/actuator/health` exposto, `show-details=never`. |
| **Refresh** | Rotacionado a cada uso; reuso após a janela revoga todas as sessões; `noRollbackFor=TokenException` garante que a revogação em massa seja gravada. |

## 4. Testes que provam

`AuthenticationEndToEndMysqlTest` (19, MySQL 8.4 real + perfil `prod` + esquema real; **nenhum** componente de autenticação simulado) e `SecurityFilterChainRealTest` (38), `RateLimitingFilterMemoryTest` (3), `RequestIdFilterTest` (6). Detalhe em `05-testes-e-resultados.md`.
