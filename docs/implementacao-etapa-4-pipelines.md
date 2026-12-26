# Etapa 4 — Otimização das pipelines de CI/CD e dos testes

> Data: 2026-12-25 · Referências: `docs/auditoria-ci-cd.md`, `docs/implementacao-etapa-1-confiabilidade-ci-cd.md`,
> `docs/implementacao-etapa-2-seguranca-observabilidade-ci-cd.md`, `docs/implementacao-etapa-3-performance.md`.
> **Estado: IMPLEMENTADA, REVISADA E MERGEADA EM `prod` (PR #539, `a140a34c`); pipelines pós-merge validadas em 3 execuções
> (seção 14).** Nada foi mergeado em `master`. Cada número abaixo traz a fonte e o cenário. **Atenção à publicação:** `sync-to-public.yml`
> copia `docs/` para o repositório público; este texto não contém credenciais nem dados de clientes.

Convenções: **[MEDIDO-CI]** tempo de execução real no GitHub Actions (API do Actions) · **[MEDIDO-LOCAL]** máquina do
desenvolvedor (Docker local, 10 CPUs; **não comparável** com o runner de 2 vCPU) · **[ESTÁTICO]** leitura de código ·
**[HIPÓTESE]** não comprovado.

---

## 1. Resumo executivo

| Item | Antes | Depois | Fonte |
|---|---|---|---|
| Backend: job de testes (por fuso, mediana) | ≈ 308–312 s (p50 de 32 execuções) | ≈ 200 s (n = 6 execuções da configuração final) | [MEDIDO-CI] |
| Backend: soma do tempo por classe (Surefire) | 232–275 s | 86–157 s | [MEDIDO-CI] |
| Backend: workflow completo (parede) | 349–394 s (3 pushes em `prod`) | 253–260 s (PR) | [MEDIDO-CI] |
| Backend: minutos faturáveis por execução | 14–16 | 12–13 | [MEDIDO-CI] |
| Backend: `mvn verify` local, UTC | 2 min 45 s | 1 min 34 s – 1 min 37 s | [MEDIDO-LOCAL] |
| Contêineres MySQL por execução da suíte | **11** (um por classe) | **2** (um por configuração de servidor) | [ESTÁTICO + MEDIDO-LOCAL] |
| Front: Playwright (job) | p50 233 s; 185–244 s nos 3 pushes de referência | 170–262 s em 5 execuções (mediana ≈ 205 s); **1 execução anômala de 532 s** (seção 7.3) | [MEDIDO-CI] |
| Front: workflow completo (parede) | 222–287 s | 253–301 s | [MEDIDO-CI] |
| Testes executados | 1098 no back (3 ignorados), 111 de navegador | **idem** | [MEDIDO] |

> **Os números autoritativos são os da seção 14.3** (3 execuções em `prod` após o merge); a tabela abaixo reúne as
> medições feitas durante o desenvolvimento, em PR.

**Conclusão honesta:** o ganho do **backend é real e grande** (≈ −100 s de parede, ≈ −1/3 do job de testes, 2 minutos
faturáveis a menos por execução). No **frontend o ganho não é distinguível do ruído** do CI (variação de 170 a 262 s com
o mesmo código); as mudanças são tecnicamente justificadas, mas não posso afirmar redução do tempo total do front. O
gargalo restante do front é a execução serial dos 111 testes de navegador (≈ 140 s), tratada na seção 8.

---

## 2. Estado inicial e inventário das pipelines

Branch de trabalho `marcosffp/etapa-4-pipelines`, criada a partir de `origin/prod` (`635fdb09`, PR #538). `master` não foi
tocada. As alterações locais pré-existentes em `docs/auditoria-ci-cd.md` e
`docs/implementacao-etapa-1-confiabilidade-ci-cd.md` (outro worktree) **não** foram incluídas.

| Workflow | Gatilhos | Jobs | Observação |
|---|---|---|---|
| `backend-ci.yml` | PR (qualquer), push em `master/dev/hml/prod`, manual | `verify` (matriz UTC × America/Sao_Paulo), `sast` (Semgrep + SpotBugs), `validate` (check agregado), `metricas` | sem filtro `paths` (decisão da Etapa 1) |
| `frontend-ci.yml` | idem | `checks` (tipos, Biome, build), `tests` (matriz de 2 fusos), `audit`, `segredos` (Gitleaks), `sast` (Semgrep), `e2e` (Playwright), `validate`, `metricas` | idem |
| `sync-to-public.yml` | push em `prod`, manual | `aguardar-ci` (espera os dois CIs do mesmo SHA), `publish` | `aguardar-ci` custa ≈ 6 min de runner por push em `prod` |
| `auditoria-semanal.yml` | segunda 09:00 UTC, manual, PR que toca nos scripts | npm, maven (OSV), actions, segredos, spotbugs, métricas, sinalizar | não é disparada por commits comuns |
| Dependabot | semanal (maven, npm, github-actions), limite de 5/5/3 PRs | — | cada PR dispara os dois CIs |

Disparos: um PR dispara Backend CI + Frontend CI; o merge em `prod` os dispara de novo (necessário: o gate da publicação
exige `push` no SHA do merge); `concurrency` já cancela PRs superados e **não** cancela pushes (Etapa 1).

## 3. Linha de base

**Histórico (API do Actions, `ci-history.py`, 40 execuções, [MEDIDO-CI]):** testes do back p50 308–312 s (CV 12 %);
Playwright p50 233 s; testes do front p50 84 s; Tipos/lint/build p50 61,5 s; SAST back p50 109 s; Semgrep front 30,5 s;
Gitleaks 11 s; npm audit 12,5 s. Workflow back p50 346 s (PR) / 349 s (push); front 283 s / 233 s.

**Execuções de referência (3 pushes em `prod`, [MEDIDO-CI]):** `Maven verify` 198–322 s (job 221–356 s);
Spotless 12–19 s **em cada um dos dois fusos**; Playwright 185–244 s, dos quais "Instalar Chrome" 21–28 s,
"Instalar dependências" 8–15 s e o passo Playwright 136–189 s (inclui o `next build`).

**Por classe (relatórios Surefire de um push real, [MEDIDO-CI]):** soma 232–275 s; `ApplicationStartupTest` 50–57 s;
`AuthenticationEndToEndMysqlTest` 25–29 s; 10 classes de MySQL de 9,5–15 s cada; as demais ≈ 141 classes somam ≈ 40 s.

**Local ([MEDIDO-LOCAL]):** `mvn verify` (UTC) 2 min 45 s, 1098 testes, 3 ignorados; 11 classes de MySQL de 7,3–9,7 s cada
(sem contar `AuthenticationEndToEnd`, 27,5 s). Playwright: 111 testes em 1 min 46 s (build incluído).

Runner do CI: **2 vCPU, ≈ 7,9 GB** (registrado pelo passo novo, [MEDIDO-CI]).

## 4. Gargalos e causas comprovadas

| # | Gargalo | Causa técnica | Evidência |
|---|---|---|---|
| B1 | 11 contêineres MySQL por JVM | cada classe tinha `@Container static MySQLContainer` próprio (as duas subclasses de `MysqlIntegrationSupport` reiniciavam o mesmo campo estático) | [ESTÁTICO]; soma das classes caiu ≈ 40 % |
| B2 | Spotless em cada fuso | `mvn spotless:check` rodava na matriz (2×, ≈ 15 s no caminho crítico) sem depender do fuso | [MEDIDO-CI] 12–19 s |
| B3 | Download da imagem `mysql:8.4` no 1º teste | o runner não traz a imagem; o download corria **dentro** do Surefire | [HIPÓTESE] parcialmente comprovada: não medi o download isoladamente (o log do `docker pull` não foi coletado) |
| F1 | Chrome e build do e2e em série | "Instalar Chrome" (≈ 25 s, rede) e `next build` (≈ 25 s, CPU) são independentes | [MEDIDO-CI] |
| F2 | 111 testes de navegador seriais | `workers: 1`: o backend simulado guarda estado em memória | [ESTÁTICO]; ≈ 140 s no CI |
| F3 | Download travado do ffmpeg do Playwright | o `playwright install chrome` baixa um binário auxiliar do CDN do Playwright a cada execução | [MEDIDO-CI] uma execução esperou ≈ 5,5 min nesse download |

**O que NÃO é gargalo (investigado):** o `forkCount` do Surefire (1 fork, `reuseForks` padrão, sem paralelismo — seção 8);
as migrations/Hibernate (`ddl-auto=create` por classe levam ≈ 1–2 s cada); cache do Maven e do npm (já configurados via
`setup-java`/`setup-node`); duplicação entre jobs de segurança (cada um cobre um alvo diferente).

## 5. Backend: contêiner MySQL compartilhado por JVM

### 5.1 Arquitetura anterior

Onze classes com `@Testcontainers(disabledWithoutDocker = true)` + `@Container static MySQLContainer` (cada uma subia e
derrubava o seu). As classes `*MysqlIntegrationTest` criam o contexto Spring **à mão** no `@BeforeAll`
(`AnnotationConfigApplicationContext`), com `hbm2ddl=create` (ou `ProductionLikeEnvironment` + Flyway) e o fecham no
`@AfterAll`; **não há cache de contexto do Spring entre essas classes**. Só `ApplicationStartupTest` e
`AuthenticationEndToEndMysqlTest` usam `@SpringBootTest` (cada uma com o seu contexto, perfil `prod`, `@DynamicPropertySource`).
Uma classe usava `--log-bin-trust-function-creators=1`. Sem paralelismo no JUnit.

### 5.2 Arquitetura posterior

`support/BancoMysql` (classe de teste nova):

* **Um servidor por configuração de servidor, por JVM**, iniciado de forma preguiçosa no primeiro uso e parado por *shutdown
  hook* (o Ryuk do Testcontainers continua como rede de segurança). Hoje: o servidor padrão e o de
  `--log-bin-trust-function-creators=1` (**2 contêineres, antes 11**).
* **Um banco novo e vazio por uso** (`hf_<n>`), com `GRANT ALL` **apenas nele** para o usuário `test` (o mesmo usuário sem
  privilégio de administrador de antes). Cada classe continua com esquema, dados e conexões próprios; nenhuma enxerga o
  banco de outra. `MysqlIntegrationSupport` cria um banco novo a cada classe concreta (no `@BeforeAll`).
* Mesmos nomes de método (`getJdbcUrl/getUsername/getPassword`): a mudança nas 11 classes é só a declaração do campo.
* `@Testcontainers(disabledWithoutDocker = true)` foi **mantido**: sem Docker as classes continuam sendo ignoradas.
* Uma classe que precisa de `root` (`migrationV38…`, cria `migration_check`) usa `getRootPassword()`.

**Por que a configuração do servidor não foi unificada:** `log_bin_trust_function_creators` é global; ligá-la para todos
mudaria o comportamento das classes que hoje rodam sem ela (potencialmente escondendo erro que apareceria em produção).
Servidores distintos por configuração mantêm o comportamento anterior.

**Riscos considerados:** (a) contaminação entre classes: mitigada por banco próprio; (b) limite de conexões (151 padrão):
contextos são fechados no `@AfterAll` e os `@SpringBootTest` ficam em bancos distintos; a suíte passou sem erro de conexão
nas execuções locais e do CI; (c) paralelismo: não há (nem foi habilitado); (d) encerramento: *shutdown hook* + Ryuk.

### 5.3 Resultado

* [MEDIDO-LOCAL] `mvn verify`: 2:45 → 1:41 (1ª execução) → 1:34–1:37 nas seguintes; soma por classe 143,7 s → 80–87 s;
  1098 testes, 3 ignorados nos dois (os mesmos: `SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest`,
  `CombinedScoreStatusHistoryIntegrationTest`). Nos dois fusos (UTC e America/Sao_Paulo): 1098 testes, 0 falhas.
* [MEDIDO-CI] soma por classe 232–275 s → 86–157 s.

## 6. Backend: demais mudanças

| Mudança | Justificativa | Resultado |
|---|---|---|
| Spotless saiu da matriz e foi para o job `sast` | independe do fuso; rodava 2× no caminho crítico | −12–19 s no job de testes; o job `sast` (em paralelo, não crítico) ganhou esse passo; `validate` continua exigindo `sast = success`, então a verificação **não foi removida** |
| `docker pull mysql:8.4` em segundo plano no início do job | tirar o download do caminho do Surefire | ganho **não isolado** (não medi o pull); custo zero; imagem deve coincidir com `BancoMysql.IMAGEM` |
| JaCoCo instrumenta só `com/hortifruti/**` | o agente instrumentava também Spring/Hibernate; o relatório só cobre `target/classes` | cobertura **idêntica** (colunas do `jacoco.csv` sem diferença, verificado); ganho local de ≈ 3 s, **ganho em CI não distinguível** |
| Passo que registra `nproc` e memória | evidência do runner | 2 vCPU, 7,9 GB |

**Testado e revertido:** `-Djacoco.skip=true` no fuso UTC. Local: −3 s; no CI o job UTC ficou **mais lento** nas 3
execuções com a opção (221, 220, 199 s contra 149, 195, 135 s do outro fuso, mesma configuração, runners diferentes).
Não consegui isolar a causa (ruído do runner é a hipótese mais provável), então reverti: sem ganho comprovado, não fica.

## 7. Frontend

### 7.1 Mudanças

* **Chrome em paralelo ao build do e2e:** `npx playwright install --with-deps chrome` em segundo plano enquanto roda
  `next build`; o Playwright só serve o build (`E2E_PREBUILT=1` em `playwright.config.ts`; sem a variável, o comportamento
  é o de antes, para uso local). As variáveis do build repetem as do `webServer`; divergência quebra os testes, não passa
  em silêncio. Os testes e as asserções são os mesmos (111 passam local e no CI).
* **Cache do Next (`.next/cache`)** no job e2e (chave: lockfile + `src/**`). [MEDIDO-LOCAL] build a frio 11,3 s × a quente 3,1 s;
  [MEDIDO-CI] num dos runs o build levou ≈ 8 s (compilação de 568 ms).
* **Cache de `~/.cache/ms-playwright`** (binários auxiliares): ver F3. A instalação do Chrome em si (apt, versão estável
  corrente) continua em toda execução.

### 7.2 Resultado [MEDIDO-CI]

| Execução (config. final do front) | Job Playwright | Passo "Chrome + build" | Passo Playwright |
|---|---|---|---|
| 1 (commit 2) | 170 s | 33 s | 111 s |
| 2 | 210 s | — | — |
| 3 (dispatch) | 262 s | — | — |
| 4 (rerun) | 188 s | — | — |
| 5 (commit 5, com cache do Playwright) | 232 s | 40 s | 156 s |
| 6 (dispatch, com cache do Playwright) | 203 s | 32 s | 140 s |

Linha de base: p50 233 s (n = 40); 185 / 233 / 244 s nos 3 pushes de referência. O passo "Chrome + build" (≈ 32–40 s)
substitui "Instalar Chrome" (21–28 s) + build (≈ 25 s), uma economia de ≈ 15–20 s por execução, **menor que o ruído** do
passo Playwright (111–156 s com o mesmo código). Por isso **não declaro redução comprovada do tempo do front**.

### 7.3 Execução anômala (532 s)

Em uma execução (run `51863690208`) o passo paralelo levou 346 s: o build terminou em 8 s e o `playwright install`
esperou ≈ 5,5 min no download do ffmpeg do CDN do Playwright. Não é efeito da paralelização (o mesmo download existia
na linha de base, em série). Mitigação: cache de `~/.cache/ms-playwright`. Não tenho amostras suficientes para afirmar
que eliminou o problema; foi um evento isolado em ≈ 9 execuções.

## 8. Avaliado e NÃO implementado

| Oportunidade | Decisão e justificativa |
|---|---|
| **Sharding do Playwright** (2 jobs) | Cada shard repetiria ≈ 80 s de preparação (checkout, Node, `npm ci`, Chrome, build) para dividir ≈ 140 s de testes: job de ≈ 203 s → ≈ 150 s, **+ ≈ 80 s de runner por execução**. Como o back também leva ≈ 200–255 s, a parede do **conjunto** quase não mudaria. Não vale o custo. Reabrir se o back cair abaixo de ≈ 150 s. |
| Paralelismo (workers > 1) no Playwright | o backend simulado guarda estado global; exigiria um mock e um `next start` por worker (o rewrite `/api` é fixado no build). Em 2 vCPU a CPU já é o limite. |
| `forkCount`/threads maiores no Surefire | o runner tem 2 vCPU e o MySQL, o Chrome e a JVM competem; as classes de integração compartilham um servidor. Sem medição que justifique; arriscado para a estabilidade. |
| Compartilhar o contexto Spring entre `ApplicationStartupTest` e `AuthenticationEndToEndMysqlTest` | ≈ 20–50 s no CI, mas as duas classes mexem em dados (usuários, histórico do Flyway); contaminação possível. Fica como melhoria futura, com banco por classe já pronto. |
| Filtro `paths`/pular o back em PR só de front (e vice-versa) | economizaria ≈ 12 min/PR, mas enfraquece o *gate* "sempre roda" decidido na Etapa 1 e o back lê `docs/` (esquema de produção). **Não** alterei gates. |
| Reduzir esperas fixas (`waitForTimeout` ≈ 6 s somados) | são provas de que "nada acontece"; trocar por condições é mudança de teste, fora do escopo. |
| `aguardar-ci` do `sync-to-public` (≈ 6 min de runner por push em `prod`) | encolhe com os CIs mais rápidos; reestruturar o gate foi descartado na Etapa 1 por segurança. |
| Cache do Next também no job `checks` | build de ≈ 24 s fora do caminho crítico; sem ganho de parede. |
| Unificar o servidor de `--log-bin-trust-function-creators` | mudaria o ambiente das outras classes (seção 5.2). |

## 9. Arquivos alterados

`Codigo/Back/pom.xml` (JaCoCo `includes`) · `Codigo/Back/src/test/.../support/BancoMysql.java` (novo) ·
`ProductionLikeEnvironment.java` e 11 classes de teste (declaração do banco) · `.github/workflows/backend-ci.yml` ·
`.github/workflows/frontend-ci.yml` · `Codigo/Front/playwright.config.ts` · este documento. Nenhuma migration, nenhum
código de produção, nenhum segredo.

## 10. Preservação das Etapas 1–3

Verificações mantidas: Spotless (agora no `sast`, exigido pelo `validate`), compilação, 1098 testes nos dois fusos,
SpotBugs/Find Security Bugs, Semgrep (back e front), Gitleaks, `npm audit` (política), JaCoCo (relatório), métricas.
Nomes dos checks (`Backend (Spotless e testes)`, `Tipos, lint, testes e build`, `Testes (UTC)`, etc.) e o gate do
`sync-to-public.yml` **inalterados**; proteção de branch intocada; nenhum segredo introduzido. A matriz de fusos UTC e
America/Sao_Paulo foi mantida. Esta etapa **substitui** a decisão 20.1/P2 da Etapa 3 ("manter um contêiner por classe"),
reaberta por instrução e agora com medição em CI.

Fora do escopo e intocado: a conferência de **2026-12-28** da Etapa 2 (1ª execução agendada da auditoria semanal e 1ª
rodada do Dependabot) segue **pendente e não simulada**; a issue #533 segue separada.

## 11. Riscos e limitações

* **Poucas amostras e muito ruído:** o CI varia 30–50 % entre execuções idênticas (runners diferentes). Usei medianas de
  3–6 execuções, não é análise estatística formal; o ganho do back (≈ 100 s) é maior que o ruído, o do front não.
* Os valores "antes" vêm de execuções em `prod` (push) e do histórico; os "depois", de PR/dispatch/rerun do mesmo
  código-base. Eventos diferentes têm perfis de cache diferentes (caches de PR leem o de `prod`).
* Local × CI: o runner (2 vCPU) é ≈ 2× mais lento que a máquina local; só comparei local com local e CI com CI.
* Dois servidores MySQL simultâneos usam ≈ 2× a memória de antes (runner com 7,9 GB; sem falha observada).
* Um mesmo banco criado por `BancoMysql` não é removido ao final da classe (o contêiner some ao fim da JVM).
* O ganho do `docker pull` antecipado e do `includes` do JaCoCo **não foi isolado**.

## 12. Pendências e próximos passos

| # | Item |
|---|---|
| P1 | Reavaliar sharding do e2e se o back cair abaixo de ≈ 150 s (seção 8) |
| P2 | Medir `ApplicationStartupTest` por fase (contêiner, esquema, Flyway, contexto) e avaliar compartilhar contexto |
| P3 | Acumular mais execuções para uma mediana mais firme (`ci-history.py`, após o merge) |
| P4 | Etapa 2: conferência de 2026-12-28 (inalterada) |

## 13. PRs e commits

PR **#539** (`marcosffp/etapa-4-pipelines` → `prod`), **mergeado** em `a140a34c` (merge commit). PR **#540**
(`marcosffp/etapa-4-registro`, só documentação, seção 14), **mergeado** em `415b4d15`; o CI desse commit em `prod`
(Backend CI, Frontend CI e Publish Portfolio Repo) terminou **com sucesso**. Commits: MySQL
compartilhado + Spotless; pré-download, Chrome em paralelo e cache do Next; JaCoCo `includes`; reversão de `jacoco.skip`;
cache do Playwright; relatório; correção do comentário do JaCoCo no `pom.xml` (`310d932f`, último da branch).

## 14. Finalização (2026-12-26)

### 14.1 Estado do GitHub encontrado (lido, não presumido)

PR #539 aberto, `CLEAN`/mergeável, sem comentários nem revisões, 14 checks verdes; `prod` não tinha avançado
(`635fdb09`); nenhum outro PR aberto. Proteção de `prod`: checks exigidos `Tipos, lint, testes e build` e
`Backend (Spotless e testes)`, 0 aprovações exigidas, `enforce_admins` ligado; **inalterada**. Merge feito com `--merge`
(mesmo estilo dos PRs anteriores).

### 14.2 Revisão técnica

* **Comparação de testes [MEDIDO-CI]:** os 1098 casos (`classname` + `name`) do Surefire de um push em `prod` antes e de uma
  execução depois são **o mesmo conjunto** (0 só-antes, 0 só-depois, 0 com status diferente; 1095 passam, 3 ignorados nos
  dois). Nenhum teste saiu, entrou ou mudou de status. Sem Failsafe no `pom.xml`; o Surefire padrão roda tudo uma vez.
* **Isolamento / dependência oculta [MEDIDO-LOCAL]:** suíte completa em **3 ordens de classes** (alfabética em
  America/Sao_Paulo; reversa em UTC; **aleatória** em UTC): 1098 testes, 0 falhas, 0 erros, 3 ignorados em todas, sem
  erro de conexão. Ordem reversa e aleatória exercitam a hipótese "uma classe depende do banco que a anterior deixou".
* **Contêineres [MEDIDO-LOCAL, log do Testcontainers]:** `Container mysql:8.4 started` aparece **11 vezes** na execução
  anterior e **2 vezes** na final (servidor padrão + servidor de `--log-bin-trust-function-creators`).
* **Ciclo de vida:** servidor preguiçoso por configuração, *shutdown hook* + Ryuk; banco `hf_<n>` novo por uso (as
  subclasses de `MysqlIntegrationSupport` recebem um banco novo cada uma); usuário sem privilégio de admin com `GRANT`
  só no seu banco; `@Testcontainers(disabledWithoutDocker)` mantido. `@DynamicPropertySource` das duas classes
  `@SpringBootTest` chama o banco de forma preguiçosa (o contexto só é montado com Docker presente).
* **Paralelismo:** não habilitado (JUnit e Surefire seriais, 1 fork); o compartilhamento **não** é seguro para execução
  paralela de classes e isso não foi pedido. **Registrar antes de qualquer `junit.jupiter.execution.parallel`.**
* **Workflows:** diff revisado linha a linha. Sem verificação removida: Spotless (agora no `sast`, exigido pelo `validate`),
  Gitleaks, Semgrep, SpotBugs, npm audit, JaCoCo, métricas; nomes dos checks inalterados; `sync-to-public.yml`,
  `auditoria-semanal.yml` e `dependabot.yml` **não foram tocados** (OSV/Dependabot seguem como estavam). Caches do
  Maven/npm já existiam; os novos (Next e binários do Playwright) são escopados por ref (PR não escreve no cache de
  `prod`). Uma única correção: o comentário do JaCoCo no `pom.xml` citava um ganho que o CI não confirmou.
* **Frontend:** lint (350 arquivos), tipos e `next build` verdes; Playwright com **111 passando, 0 falhas, 0 *flaky*** em
  2 execuções locais consecutivas (e `playwright test --list`: 111 testes em 7 arquivos). `workers: 1` mantido (o mock
  guarda estado), então não há paralelismo a validar; todos os cenários rodam.

### 14.3 Execuções reais pós-merge em `prod` (commit `a140a34c`) [MEDIDO-CI]

Três execuções comparáveis do mesmo commit: tentativa 1 (push), 2 e 3 (*re-run*). A 1ª roda com cache frio em `prod`;
as 2 e 3 acertaram o cache do Next e do Playwright (log: `Cache hit`).

| Tentativa | Back: UTC | Back: SP | Back: parede | Front: Playwright | Front: parede | Min. faturados (back / front) |
|---|---|---|---|---|---|---|
| 1 (push) | 193 s | 159 s | ≈ 223 s | 240 s | ≈ 291 s | 12 / 15 |
| 2 | 203 s | 209 s | ≈ 245 s | 234 s | ≈ 268 s | 12 / 15 |
| 3 | 170 s | 227 s | ≈ 263 s | 226 s | ≈ 257 s | 11 / 15 |
| **Mediana** | **193 s** | **209 s** | **≈ 245 s** | **234 s** | **≈ 268 s** | **12 / 15** |

Todos os jobs terminaram em sucesso; `Publish Portfolio Repo` publicou depois dos dois CIs verdes do mesmo SHA.

| Comparação (mediana) | Antes | Depois | Veredito |
|---|---|---|---|
| Back, job de testes (pior dos dois fusos) | ≈ 343 s (3 pushes de referência; histórico p50 308–312 s por fuso) | ≈ 209 s | **redução comprovada, ≈ −40 %**, maior que a variação entre execuções |
| Back, workflow (parede) | 349–394 s (mediana 384 s) | ≈ 245 s | **redução comprovada, ≈ −35 %** |
| Back, minutos faturados | 14–16 | 11–12 | −2 a −4 por execução |
| Front, Playwright | p50 233 s (n = 40) | 234 s | **sem redução**: igual à linha de base |
| Front, workflow (parede) | 222–287 s (mediana 277 s) | 257–291 s (mediana 268 s) | **sem diferença distinguível** |

**Fusos:** a mediana por fuso é UTC 193 s e America/Sao_Paulo 209 s; as diferenças entre os fusos (até 57 s numa mesma
tentativa) são variação de runner, não de código (a configuração é idêntica nos dois e a ordem inverte entre tentativas).

**Limitações das medições:** 3 execuções do mesmo commit (re-runs podem cair em runners parecidos); não há como
estabelecer significância estatística; o CI tem variação de 30–50 % entre execuções idênticas. A conclusão do back vale
porque o ganho (≈ 100–140 s) é muito maior que essa variação e aparece também no relatório por classe (soma 232–275 s →
86–157 s). **Para afirmar qualquer ganho no front seriam necessárias, no mínimo, ≈ 10 execuções comparáveis
antes/depois, e a evidência atual sugere que ele não existe** (Playwright 226–240 s contra p50 233 s).

### 14.3.1 Estado final verificado

| Verificação | Resultado |
|---|---|
| Etapa 4 (#539) em `prod` | mergeada, `a140a34c`; 14 checks verdes antes do merge |
| CI pós-merge em `prod` (3 execuções) | Backend CI e Frontend CI verdes nas 3; Publish publicou após os dois CIs |
| Registro (#540) em `prod` | mergeado, `415b4d15`; Backend CI, Frontend CI e Publish verdes |
| Suíte do back (local) | 1098 testes, 0 falhas/erros, 3 ignorados em 3 ordens (SP alfabética, UTC reversa, UTC aleatória) |
| Contêineres MySQL (log do Testcontainers) | 11 → 2 |
| Playwright (local) | 111 passando em 2 execuções; 111 testes em 7 arquivos |
| Back, job de testes (CI, mediana pós-merge) | ≈ 209 s (antes ≈ 343 s) — reduzido |
| Front, Playwright (CI, mediana pós-merge) | 234 s (antes p50 233 s) — **sem redução** |
| `master`, proteção de branch, gates de publicação | não alterados |
| Conferência de 2026-12-28 (Etapa 2) e issue #533 | pendente/separadas, não simuladas |

### 14.4 Pendências

| # | Pendência | Situação | Motivo / ação futura |
|---|---|---|---|
| P1 | Sharding do Playwright | **Não implementar** | Back ≈ 245 s de parede; dividir o e2e não reduziria a parede do conjunto e custaria ≈ +80 s de runner. Reabrir se o back cair abaixo de ≈ 150 s. |
| P2 | Medir/compartilhar o contexto de `ApplicationStartupTest` e `AuthenticationEndToEndMysqlTest` | **Futuro, opcional** | Não é requisito da etapa; risco de contaminação de dados; seria o próximo ganho do back (≈ 20–50 s no CI). |
| P3 | Mais execuções para firmar medianas | **Parcialmente feita** | 3 execuções pós-merge registradas aqui; rodar `ci-history.py` após ≥ 10 pushes/PRs para uma mediana firme, sobretudo do front. |
| P4 | Conferência de 2026-12-28 da Etapa 2 | **Inalterada, separada, não simulada** | Primeira execução agendada da auditoria e primeira rodada semanal do Dependabot. |
| — | Front sem ganho de tempo | **Conhecido** | O custo é a execução serial de 111 testes (≈ 140–157 s em 2 vCPU). Só mudaria com mock multi-instância ou sharding (itens descartados na seção 8). As mudanças do front (Chrome em paralelo, caches) permanecem por serem inofensivas e reduzirem exposição a downloads externos, **mas não são apresentadas como ganho de tempo**. |

A issue #533 permanece separada.

### 14.5 Riscos conhecidos

* Compartilhar um servidor impede paralelizar classes de integração sem rever o desenho (14.2).
* Dois MySQL simultâneos ≈ 2× a memória de antes (runner com ≈ 7,9 GB; sem falha observada em 6 execuções de CI + 6 locais).
* Bancos `hf_<n>` não são removidos ao fim da classe; somem com o contêiner no fim da JVM.
* Cache do Playwright/Next: se corromper, apagar as chaves `playwright-*`/`nextjs-e2e-*` na aba *Actions › Caches*.
* O pré-download do `mysql:8.4` ignora falha de propósito (o Testcontainers baixa de qualquer modo); a tag em `BancoMysql.IMAGEM`
  e no workflow deve ser mantida igual.
