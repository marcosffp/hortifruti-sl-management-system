# Auditoria técnica de CI/CD, hooks, testes e performance

> **Data da coleta:** 2026-12-24 · **Branch auditada:** `marcosffp/snakehead` (HEAD `4ea5c740`)
> **Natureza:** somente leitura. Nenhum workflow, hook, script ou configuração foi alterado. Os únicos
> comandos de escrita foram builds locais do back (`target/`, ignorado pelo git) para medir tempos.
> **Local do documento:** `docs/auditoria-ci-cd.md` (raiz). O repositório não tinha pasta `docs/` na raiz; a
> documentação técnica existente é por módulo (`Codigo/Back/docs`, `Codigo/Front/docs`) e `Documentacao/` guarda
> o material acadêmico (PDF). Como esta auditoria cobre os dois módulos e o `.github/`, a raiz é o lugar neutro.
> Atenção: `sync-to-public.yml` copia tudo que não seja `.github/`, `Artefatos/Atas/` e `Divulgacao/Video/` para o
> repositório público; este documento **não** contém dados pessoais do cliente, mas vai junto na publicação.

## Convenções de leitura

- **[MEDIDO]** vem de execuções reais do GitHub Actions (IDs de run citados) ou de comando que rodei localmente.
- **[LIDO]** vem da leitura do código/configuração, com arquivo e linha.
- **[ESTIMADO]** é projeção minha; nunca foi medida.
- **[HIPÓTESE]** precisa de validação antes de agir.
- **[NÃO VERIFICADO]** não consegui checar (seção 15 lista tudo).

---

## 1. Resumo executivo

O projeto tem um CI **bom em conteúdo e fraco em controle**. Os workflows testam muito (1092 testes JUnit, ~800 casos
Vitest, 111 testes Playwright, Spotless, Biome, `tsc`, `npm audit`), rodam em dois fusos, têm cache, concorrência e
agregadores de status. O problema central não é lentidão: é que **o CI não impede nada**.

**Três achados dominam o resto:**

1. **Nada barra o merge.** Só a branch `dev` tem proteção, e ela exige um check chamado `Verificar Código e Build`
   que **não existe mais** em nenhum workflow. `prod`, `master` e `hml` não têm proteção. Na prática, os PRs vão direto
   para `prod`, e **6 dos 7 PRs de 22/12 foram mergeados 3 a 7 segundos após criados**, antes de o CI terminar
   (#510, #512, #514, #515, #516, #517). Quatro dos pushes resultantes em `prod` terminaram com `Frontend CI` em falha.
   O CI funcionou como detector (achou bugs reais), não como barreira (CI-001, CI-002).
2. **Publicação e deploy não dependem do CI.** `sync-to-public.yml` dispara em todo push na `prod`, sem `needs` nem
   `workflow_run`. Vercel e Railway fazem deploy automático a partir do repositório; **não consegui verificar** se
   esperam o CI (CI-003).
3. **O tempo de feedback é dominado por um único gargalo no back:** 82% do `mvn verify` é o Surefire (165 s de 200 s
   no job UTC do run `51655893846`) e as 10 classes mais lentas são todas testes com MySQL real via Testcontainers
   (68% do tempo de teste no job UTC; 76% no job de São Paulo). O front termina em ~4m17s; o back em ~5m10s. Reduzir
   o front sem tocar o back **não encurta o feedback do PR** (CI-007, CI-010).

**Números de referência medidos** (PR #519, runs `51655893945` front e `51655893846` back, 24/12):

| Pipeline | Tempo de parede | Job mais longo | Soma dos jobs (custo em runner) |
|---|---|---|---|
| Frontend CI | 4m17s (19:48:41 → 19:52:58) | e2e Playwright, 237 s | 498 s |
| Backend CI | ~5m10s (19:48:48 → 19:53:58) | Testes (America/Sao_Paulo), 298 s | 536 s |

**O que eu faria primeiro** (detalhe na seção 13): (a) criar rulesets em `prod`/`master` exigindo os dois checks
agregadores e PR; (b) corrigir o check obrigatório da `dev`; (c) fazer a publicação pública depender do CI verde;
(d) só depois mexer em performance, começando pelos testes MySQL do back.

---

## 2. Objetivo e escopo

**Objetivo:** entender como o fluxo de validação funciona de fato, achar falhas de confiabilidade e gargalos de
tempo, e deixar um plano que outra pessoa execute sem refazer a investigação.

**No escopo:** `.githooks/pre-commit`; `.github/workflows/{frontend-ci,backend-ci,sync-to-public}.yml`;
`Codigo/Front` (`package.json`, `vitest.config.ts`, `playwright.config.ts`, `biome.json`, `tsconfig.json`,
`scripts/check-env.mjs`, `e2e/`); `Codigo/Back` (`pom.xml`, `Dockerfile`, `docker-compose.yml`, testes); configuração
do repositório no GitHub (proteção de branch, permissões de Actions, caches) via `gh api`.

**Fora do escopo:** qualidade do código de produção, conteúdo dos testes além do necessário para entender custo e
cobertura, e a pipeline de deploy da Vercel/Railway (sem acesso, ver seção 15).

**Método:** leitura integral dos arquivos acima; `gh run list/view` e `gh api` para tempos e configuração; download
dos relatórios Surefire do run `51655893846`; extração de fases do Maven e do Next a partir dos logs do run; medição
local do back (Spotless e compilação) com JDK 25.

---

## 3. Visão geral da arquitetura atual

```
 Dev local                         GitHub                                    Entrega
 ─────────                         ──────                                    ───────
 git commit ──► .githooks/pre-commit   (único hook; sem pre-push)
                 │  Front: Biome --write → tsc → vitest related
                 │  Back : Spotless apply → mvn test (-Dtest por nome)
                 ▼
 git push ───► PR ──► Frontend CI  (4 jobs paralelos + agregador)       ┐
                 └──► Backend CI   (matriz 2 fusos paralela + agregador)│ não bloqueiam nada
                                                                        ┘
 merge ──────► push em prod/master/dev/hml ──► Frontend CI + Backend CI (de novo)
                                  └─ só prod ──► Publish Portfolio Repo ──► repo público (force-push)
                 Vercel (front) e Railway (back): deploy automático "a partir do repositório" (README) [NÃO VERIFICADO]
```

- **Ferramenta de CI:** GitHub Actions. Três workflows independentes, sem `workflow_call` nem reuso.
- **Gerenciador de hooks:** nenhum framework. É um script bash em `.githooks/`, ligado por
  `core.hooksPath` pelo script `prepare` do `package.json` do **front** (`Codigo/Front/package.json:6`).
- **Stacks:** front Next.js 16 / React 19.1 / Vitest 4 / Playwright / Biome 2; back Spring Boot 4.1.0 / Java 25 /
  Maven / JUnit 5 / Testcontainers (MySQL 8.4) / ArchUnit / JaCoCo / Spotless (google-java-format 1.28).
- **Segredos:** os workflows de CI não usam nenhum (valores `.invalid` fictícios). O único segredo é
  `PUBLIC_REPO_TOKEN` em `sync-to-public.yml:36,79`.
- **Branches:** o fluxo real é `feature → prod` (todos os 14 últimos PRs mergeados têm `base=prod`). `dev` e `hml`
  existem e disparam CI, mas não aparecem no fluxo recente.

---

## 4. Mapeamento dos workflows

### 4.1 Gatilhos

| Workflow | `pull_request` | `push` | `workflow_dispatch` | Filtro de caminho | Concorrência |
|---|---|---|---|---|---|
| Frontend CI | todos | master, dev, hml, prod | sim | **nenhum, de propósito** (`frontend-ci.yml:7-10`) | `cancel-in-progress: true` por ref (24-26) |
| Backend CI | todos | master, dev, hml, prod | sim | **nenhum, de propósito** (`backend-ci.yml:9-11`) | `cancel-in-progress: true` por ref (25-27) |
| Publish Portfolio Repo | não | só `prod` | sim | n/a | `cancel-in-progress: true` (14-16) |

`permissions: contents: read` está nos dois CIs (21-22 / 22-23). `sync-to-public.yml` **não declara `permissions`**.

### 4.2 Jobs e dependências

**Frontend CI** (`frontend-ci.yml`): `checks`, `tests` (matriz 2), `audit`, `e2e` rodam **em paralelo**; `validate`
(196-208) espera todos (`needs`, `if: always()`) e exige `success` de cada um.

| Job | Linhas | Passos | Tempo medido (run `51655893945`) |
|---|---|---|---|
| `checks` — Tipos, lint e build | 30-72 | checkout, setup-node, `npm ci`, `check-types`, `lint`, `build` | 68 s (npm ci 13, tsc 16, Biome 1, build 28) |
| `tests` — Vitest × {São Paulo, UTC} | 74-114 | checkout, setup-node, `npm ci`, `npm test` | 84 s / 81 s (npm ci 13, testes 55/54) |
| `audit` — `npm audit` | 120-144 | checkout, setup-node, `npm ci`, `npm audit` | 25 s (npm ci 12, audit 1) |
| `e2e` — Playwright | 149-192 | checkout, setup-node, `npm ci`, instalar Chrome, `test:e2e` | 237 s (npm ci 13, Chrome 25, Playwright 184) |
| `validate` | 196-208 | agrega `needs.*.result` | 3 s |

**Backend CI** (`backend-ci.yml`): `verify` (matriz `tz: [America/Sao_Paulo, UTC]`, paralela, `fail-fast: false`) e
`validate` (103-111) agregando.

| Passo | Linhas | Tempo medido (run `51655893846`) |
|---|---|---|
| setup JDK 25 + cache Maven | 52-59 | ~1 s (cache hit) |
| `spotless:check` | 65-66 | 16 s / 15 s |
| `mvn verify -Dtest.tz=…` | 70-71 | 266 s (SP) / 202 s (UTC) |
| resumo e HTML do JaCoCo (só SP) | 73-90 | 2 s |
| upload Surefire (`always`) | 92-99 | 2 s |

**Fases do `mvn verify` no job UTC** (timestamps do log): compilar main 593 arquivos **12,2 s**; compilar testes 160
arquivos **5,4 s**; **Surefire 165 s** (19:49:53 → 19:52:38); `jar` + `repackage` **2,3 s**; relatório JaCoCo **~1 s**.
Ou seja, empacotar é irrelevante; o Surefire é 82% do passo.

### 4.3 Eventos × etapas

| Evento | Front | Back | Publicação pública |
|---|---|---|---|
| PR (qualquer caminho) | tipos, lint, build, Vitest ×2, audit, e2e | Spotless + `verify` ×2 | não |
| push em master/dev/hml/prod | **idem PR** (repete) | **idem PR** (repete) | só `prod` |
| `workflow_dispatch` | idem | idem | sim |

Não há diferenciação entre PR e branch principal: a mesma bateria completa roda nos dois, e roda de novo no merge.

### 4.4 Variáveis de ambiente e segredos

- Front: `BACKEND_URL=https://backend.invalid`, `NEXT_PUBLIC_API_URL=/api`, `NEXT_PUBLIC_WS_URL=wss://backend.invalid`
  em `checks` (39-43) e `tests` (88-93); `e2e` usa os valores de `playwright.config.ts:42-47`. Corretos: nada real.
- Back: nenhuma; Testcontainers sobe `mysql:8.4` efêmero; `-Dtest.tz` seleciona o fuso (`pom.xml:44,303`).
- `check-env.mjs` valida `https`, caminho relativo e `wss` em produção (`Codigo/Front/scripts/check-env.mjs:24-50`),
  rodando via `prebuild`. O `e2e` chama `next build` direto (`playwright.config.ts:40`) e **pula** esse `prebuild`
  de propósito (comentário 37-39); a validação de ambiente de produção só acontece no job `checks`.

---

## 5. Auditoria dos hooks locais

### 5.1 O que existe

Um único hook: `.githooks/pre-commit` (149 linhas). **Não há pre-push**, `commit-msg` nem outros. Ele só vale para
quem tem `core.hooksPath=.githooks`, definido por `npm run prepare` (`Codigo/Front/package.json:6`), que roda em
`npm install`/`npm ci` dentro de `Codigo/Front`.

| Etapa | Condição de disparo | Escopo | Linhas |
|---|---|---|---|
| Biome `check --write` (front) | arquivos staged `.ts/.tsx/.js/.mjs/.json/.css` em `Codigo/Front` | só arquivos staged | 32-54 |
| Biome sem `--write` | arquivos com staging parcial (`git add -p`) | só esses | 47-54 |
| `tsc --noEmit` (front) | qualquer `.ts/.tsx` staged | **projeto inteiro** (incremental via `tsbuildinfo`) | 56-58 |
| `vitest related --run` | `.ts/.tsx` staged em `src/` | testes que importam os arquivos | 60-71 |
| Spotless `apply`/`check` (back) | `.java` staged | só arquivos staged (`-DspotlessFiles`) | 113-125 |
| `mvn test -Dtest=…` ou `test-compile` | `.java` staged | testes por **nome de classe** | 127-147 |

Decisões de projeto que estão **certas** e devem ser preservadas:

- Separa arquivos totalmente staged (corrige e re-adiciona) de arquivos com staging parcial (só verifica) — evita
  enfiar no commit hunks que a pessoa deixou de fora (19-29, 42-54, 113-125).
- Acha JDK 25 sozinho porque o Spotless quebra no JDK 27 (78-94).
- Neutraliza o `localStorage` experimental do Node ≥ 25 para o resultado bater com o CI (63-68).
- `SKIP_HOOK_TESTS=1` e `--no-verify` documentados no cabeçalho (8-9).
- Testes com Testcontainers ficam fora do hook (135).

### 5.2 Tempo

- **Front:** não medido localmente (o worktree não tinha `node_modules`; o ambiente exige Node 22). Referência do CI,
  a frio: `tsc` 10-16 s, Biome 1 s, Vitest completo 54-55 s. `vitest related` roda um subconjunto, mas qualquer
  arquivo muito importado (utilitário, cliente HTTP, tipos) arrasta quase toda a suíte. **Precisa ser medido.**
- **Back [MEDIDO, Mac do desenvolvedor, `~/.m2` aquecido, JDK 25]:** `mvn spotless:check` no projeto todo 2,7 s;
  `mvn test-compile` 7,1 s; `mvn test -Dtest=ConfigBoundaryRulesTest` 7 s de ponta a ponta. Ou seja, o hook do back
  custa na casa de 10-20 s para um commit típico, sem contar o teste de maior porte que o nome da classe selecionar.

### 5.3 Avaliação

| Pergunta | Resposta |
|---|---|
| Roda só nos arquivos modificados? | Sim para Biome e Spotless. `tsc` e `mvn` olham o projeto todo (inevitável; ambos são incrementais). |
| Há execução incremental de testes? | Sim, mas heurística (ver CI-015). |
| Há verificações repetidas no CI? | Sim: Biome/tsc/Spotless/testes rodam de novo no CI. Isso é **desejável** (o CI é o árbitro; o hook é conveniência). |
| Lint/format nos momentos certos? | Sim, no pre-commit com auto-correção. |
| Paralelismo? | Não: Biome → tsc → Vitest e Spotless → Maven são sequenciais; front e back também. Front e back só rodam juntos num commit que mexe nos dois. |
| Pre-push? | Inexistente. Toda a validação "cara" ou fica no commit (testes) ou só no CI. |

Problemas dos hooks: CI-005, CI-014, CI-015, CI-017, CI-018, CI-024.

---

## 6. Auditoria do frontend

Detalhe por etapa (todos os arquivos relativos a `Codigo/Front` salvo indicação):

| Etapa | Onde | Quando | Comando | Tempo [MEDIDO] | Redundância / observação |
|---|---|---|---|---|---|
| Instalação | `frontend-ci.yml:60,110,140,172` | 5 jobs (checks, tests×2, audit, e2e) | `npm ci` | 12-14 s por job | Repetida 5×. Cache npm acerta (`Cache hit`, restauração 2-4 s). `audit` não precisa instalar (CI-012). |
| Cache | `setup-node` com `cache: npm` | todos | chave por hash do `package-lock.json` | acerto em todos os runs vistos | Cache é do `~/.npm` (264-312 MB), não de `node_modules`. Correto. Nenhum cache de `.next/cache` nem de `tsbuildinfo`. |
| Tipos | `:63-64` | `checks` | `tsc --noEmit` | 16 s (run 519), 10 s (run 518) | **Repetido** dentro do `next build` ("Running TypeScript… 14,2 s") e de novo no build do e2e. |
| Lint + formato | `:66-67` | `checks` | `biome check` (cobre lint, formato e imports) | 1 s | Ótimo custo/benefício. |
| Build de produção | `:71-72` | `checks` | `npm run build` (inclui `prebuild`/`check-env`) | 28 s (run 519), 19 s (run 518) | Compila 11,4 s + TS 14,2 s + estáticas 0,5 s. |
| Testes unitários | `:113-114`; `vitest.config.ts` | `tests` × {SP, UTC} | `vitest run` | 54-55 s cada | Suíte duplicada por fuso, deliberado (FRONT-007). 60 arquivos de teste, jsdom. Sem relatório nem cobertura. |
| Testes de contrato | `src/test/contracts.test.ts:185` | dentro do `npm test` | lê `../Back/src/main/java` | incluído acima | Ver nota abaixo: acopla o front ao back. |
| e2e | `:149-192`; `playwright.config.ts` | `e2e` | `playwright test` | Chrome 25 s + build/start ~31 s + 111 testes em série 153 s (`19:50:11 → 19:52:44`) | `workers: 1` (16) por causa do estado em memória do mock backend; `retries: 0` (18). |
| Segurança | `:143-144` | `audit` | `npm audit` (sem `--audit-level`, sem `--omit=dev`) | 1 s + 12 s de instalação | Quebrou `prod` uma vez (run `51181832830`). CI-012. |
| Estática | Biome (domínios `next` e `react`) | `checks` | — | — | Não há SAST (CodeQL/Semgrep) nem varredura de segredos. |
| Artefatos | `:185-192` | só em falha | upload de `test-results` | — | Sem relatório em sucesso, sem relatório Vitest. |

**Nota sobre o teste de contrato (relevante para qualquer execução incremental).** `src/test/contracts.test.ts`
compara toda chamada HTTP do front com os controllers Java do back, lendo `Codigo/Back/src/main/java`
(linhas 14-16, 185-189). Ele é rodado no job de testes do front. Portanto **um PR que só altera um controller do back
pode quebrar o front**, e é o job do front que acusa. Qualquer filtro por caminho precisa tratar
`Codigo/Back/src/main/java/**` como gatilho do front também (CI-011).

**Distribuição dos testes:** PR e branches principais recebem a mesma bateria. O que a CI do front cobre bem:
datas em dois fusos, CSP/cookies/erros/sessão em Chrome real contra build de produção, arquitetura
(`architecture.test.ts`, `security.test.ts`). O histórico confirma o valor do e2e: as falhas de 22/12 foram defeitos
reais (OCR do Cartão CNPJ em Linux, `erros.spec.ts:128`), não flakiness. **Não** recomendo ligar `retries` para
"estabilizar": hoje cada falha é informativa.

---

## 7. Auditoria do backend

| Etapa | Onde | Comando | Tempo [MEDIDO] | Observação |
|---|---|---|---|---|
| Dependências + cache | `backend-ci.yml:52-59` | `setup-java` `cache: maven`, chave por `pom.xml` | ~1 s de setup | Cache de 166-168 MB acerta em `prod`. Qualquer mudança no `pom.xml` troca a chave (comportamento do `setup-java`; se há `restore-keys` de fallback não verifiquei). |
| Formato | `:65-66`; `pom.xml:327-341` | `mvn spotless:check` | 15-16 s por job | Roda 2× (uma por job da matriz). Falha rápida: acusa erro de formato em ~30 s. |
| Compilação | dentro do `verify` | — | main 12,2 s + testes 5,4 s | 2× (uma por job da matriz). |
| Testes | Surefire | `mvn verify` (sem `forkCount`, sem `parallel`) | **165 s** (UTC); soma das classes 156 s (UTC) e 210 s (SP) | Execução **serial**. 1092 testes, 149 classes, 3 ignorados. |
| Testes com banco | 10 classes | Testcontainers `mysql:8.4` | ver abaixo | As 10 classes mais lentas são todas deste tipo. |
| Arquitetura | `architecture/*` (ArchUnit) | dentro do Surefire | 2-6 s por classe | `ArchitectureDiagnosticTest` impõe tetos (Etapa 2.6); o modo `archunit.enforce` fica desligado (javadoc da classe). |
| Cobertura | `pom.xml:306-326`; `backend-ci.yml:73-90` | JaCoCo | ~1 s de relatório | Só informativa, sem limite mínimo (decisão documentada). O agente JaCoCo está **sempre** ligado (`prepare-agent` sem perfil), inclusive no hook local. |
| Build/empacotamento | dentro do `verify` | `jar` + `repackage` | 2,3 s | O JAR não é usado por nenhuma etapa seguinte; é desprezível. O Dockerfile reconstrói tudo (`Dockerfile:23`). |
| Segurança | — | — | — | **Nenhuma** análise de dependências, segredos ou SAST no back. |
| Artefatos | `:83-99` | upload JaCoCo (SP) e Surefire (todos) | 2 s | Bom: relatórios sempre publicados (`always()`). |

**Onde o tempo vai [MEDIDO, run `51655893846`].** Dez classes concentram quase todo o custo:

| Classe (testes) | UTC | SP |
|---|---|---|
| `BilletFileStorageMysqlIntegrationTest` (6) | 22,3 s | 10,5 s |
| `AuthenticationEndToEndMysqlTest` (28) | 22,0 s | 23,1 s |
| `IdempotentOperationMysqlIntegrationTest` (33) | 9,6 s | 10,9 s |
| `ApplicationStartupTest` (16) | 9,3 s | **49,0 s** |
| `CombinedScorePhotoAfterCommitMysqlIntegrationTest` (2) | 8,1 s | 10,2 s |
| `ExternalOperationMysqlIntegrationTest` (7) | 7,5 s | 11,5 s |
| `LoginProtectionServiceMysqlIntegrationTest` (7) | 7,0 s | 11,4 s |
| `InitialDataMysqlIntegrationTest` (10) | 6,9 s | 11,3 s |
| `FiscalNoteXmlCancelAfterCommitMysqlIntegrationTest` (1) | 6,8 s | 11,1 s |
| `FailureRecoveryMysqlIntegrationTest` (9) | 6,7 s | 10,2 s |
| **Soma das 10** | **106 s de 156 s (68%)** | **159 s de 210 s (76%)** |

Duas leituras:

1. **Cada classe paga o próprio MySQL.** `MysqlIntegrationSupport` declara `@Container static MySQLContainer`
   (`service/invoice/MysqlIntegrationSupport.java:53-56`) e `ApplicationStartupTest` declara o seu (`:54`); o
   `@Testcontainers` inicia/para o contêiner por classe. Os testes de 1 ou 2 métodos que levam 7-8 s indicam que o
   custo é quase só de subir MySQL + contexto. **[HIPÓTESE]** que um contêiner único por JVM (padrão *singleton
   container*) reduz muito esse total; **o ganho precisa ser medido**, e a troca exige garantir isolamento de dados
   entre classes (esquema recriado, `ddl-auto=create` em `MysqlIntegrationSupport.java:72`).
2. **A variação entre jobs é grande e não explicada.** `ApplicationStartupTest` levou 49 s em SP e 9,3 s em UTC no
   mesmo commit, e quase toda classe MySQL é mais lenta em SP. Os jobs começam com 8 s de diferença e puxam a mesma
   imagem do Docker Hub ao mesmo tempo. **[HIPÓTESE]** disputa de pull/IO do runner; medir com mais execuções.

**O que o back já faz certo:** `disabledWithoutDocker=true` poderia esconder testes sem Docker, mas o passo
`Docker disponível` (`:61-63`) derruba o job se não houver daemon, e o run mostra só 3 ignorados (os que exigem
`-Dschema.validate.url`). `ApplicationStartupTest` sobe o contexto com perfil `prod`, Flyway ligado e
`ddl-auto=validate` contra MySQL real, o que cobre o risco migrações × entidades.

---

## 8. Análise de performance

### 8.1 Caminho crítico e tempo de feedback

| O que o dev espera | Tempo [MEDIDO] | Gargalo |
|---|---|---|
| Erro de formato no back | ~30 s (Spotless é o 1º passo útil) | — |
| Erro de lint/tipos no front | ~40 s (job `checks` até o Biome) | — |
| Erro de teste unitário do front | ~1m25s | Vitest 55 s |
| Erro em e2e | ~4m | build 31 s + 111 testes seriais |
| Erro em teste do back | até ~5m | Surefire 165-210 s |
| **PR todo verde** | **~5m10s** (back) | Surefire do back, depois e2e (4m17s) |

### 8.2 Paralelismo

- Já está bom no nível de job: front tem 4 jobs paralelos; back tem a matriz de fusos paralela. O `validate`
  não adiciona latência relevante (3-4 s).
- **Não** há paralelismo **dentro** do job do back: o Surefire roda as 149 classes em série numa única JVM.
- **Não** há paralelismo dentro do e2e: `workers: 1` por causa do estado em memória do `mock-backend.mjs`.
- Front e back são independentes entre si **exceto** pelo teste de contrato (seção 6).
- Não recomendo "paralelizar tudo": a matriz de fusos já duplica compilação, Spotless e instalação; dividir mais
  multiplica o custo fixo (≈ 15-45 s por job) e só compensa onde o tempo variável é grande (Surefire e e2e).

### 8.3 Cache

| Cache | Situação |
|---|---|
| npm (`setup-node`) | Funciona (hit em 100% dos jobs vistos). Chave = hash do lockfile: invalida apenas quando deve. |
| Maven (`setup-java`) | Funciona (hit em `prod`). Chave = hash do `pom.xml`. |
| `.next/cache` | **Ausente.** O build do `checks` (28 s) e o do e2e (~31 s com start) começam sempre do zero. Cache seguro desde que a chave inclua o lockfile e os fontes (a recomendação oficial do Next). **Ganho não medido.** |
| `tsbuildinfo` / `tsc` | Ausente. Ganho provável de poucos segundos. |
| Resultados de teste | Não recomendo: um cache de "este teste passou" arrisca pular validação de código que mudou. |
| Uso do cache do repositório | 3,04 GB em 12 entradas (limite de 10 GB). Há cópias por `refs/pull/N/merge` além das de `prod`: ok hoje, mas sobe com o número de PRs. |

### 8.4 Execução incremental

- **Back** → `Codigo/Back/**` e `.github/workflows/backend-ci.yml`.
- **Front** → `Codigo/Front/**`, `.github/workflows/frontend-ci.yml` **e** `Codigo/Back/src/main/java/**` (contrato).
- Os dois workflows foram escritos **sem** `paths` por decisão registrada (`frontend-ci.yml:7-10`, `backend-ci.yml:9-11`):
  um job filtrado nunca publicaria o status obrigatório. A preocupação é correta, mas a solução não precisa ser
  "rodar tudo": dá para filtrar **dentro** do workflow, mantendo o agregador sempre executado (seção 12).
- **Custo atual desse desenho [MEDIDO]:** um PR que só toca o front gasta ~536 s de runner no back; um PR só do back
  gasta ~498 s no front. Não encurta o tempo de parede (rodam em paralelo), mas consome cota. Com a repo privada, isso
  é minuto faturável ou cota do plano **[NÃO VERIFICADO qual é o plano]**.

### 8.5 Redundâncias

| # | Redundância | Evidência | Remover sem perder verificação? |
|---|---|---|---|
| R1 | `npm ci` 5× por run | `frontend-ci.yml:60,110,140,172` | Só o `audit` dispensa instalar (usa o lockfile). Os demais precisam. |
| R2 | TypeScript 3× no mesmo run (`tsc`, `next build`, build do e2e) | log do run `51655893945` | O `tsc` explícito é redundante com o `next build` do mesmo job. Mas ele **falha antes** (16 s vs 28 s) e dá mensagem melhor; manter por feedback, não por cobertura. |
| R3 | `next build` 2× (checks e e2e) | `:71-72` e `playwright.config.ts:40` | Não são equivalentes: o do e2e usa `http://127.0.0.1` e pula o `prebuild`; o do `checks` valida `check-env` com `https`. Dá para trocar o do `checks` por `NODE_ENV=production node scripts/check-env.mjs` (1 s), mas o ganho é só de runner (o e2e é o caminho crítico). **[HIPÓTESE]** — avaliar se perder o "build de produção com BACKEND_URL https" importa. |
| R4 | Spotless 2× | matriz do back | Mover para job próprio (15 s, em vez de 2 × 15 s) e deixar a matriz só com testes. |
| R5 | Compilação 2× | matriz do back | Inevitável enquanto cada fuso for um job. Alternativa: um job compila e publica `target/` como artefato; custo de upload/download pode anular o ganho. **[HIPÓTESE]**. |
| R6 | CI rodando de novo no push pós-merge | PR #519 criado 19:48:38, merge 19:54:18, push em `prod` 19:54:21 | Manter para `prod` (rede de segurança do merge), mas ver CI-006. |
| R7 | Chrome instalado a cada run | `:177-178`, 25 s | O runner `ubuntu-latest` costuma já trazer Chrome estável; o comentário diz que não se quer depender disso. **[HIPÓTESE]**. |

### 8.6 Infraestrutura

- Runners `ubuntu-latest` padrão (2 vCPU). **[NÃO VERIFICADO]** o tamanho/CPU exato; o `cpu 341%` que medi é do Mac,
  não do runner. Não há evidência de falta de memória (nenhum OOM nos logs que li).
- Back: Surefire serial numa JVM não aproveita 2 vCPU. Não há `forkCount`/`parallel` em `pom.xml:299-305`.
- Imagens: `mysql:8.4` baixada do Docker Hub a cada job (2× por run, simultâneas). Sem cache de imagem.
- Versões flutuantes: ver CI-019.

---

## 9. Confiabilidade e segurança

| Verificação pedida | Resultado |
|---|---|
| Falhas que não interrompem a pipeline | Não achei. Os agregadores usam `test … = "success"` (`frontend-ci.yml:204-208`, `backend-ci.yml:111`) e `if: always()`. Correto: um job cancelado ou ignorado também reprova. |
| `continue-on-error` | Não há. |
| Testes ignorados | 3 no back (necessitam `-Dschema.validate.url`, nunca rodam no CI; CI-023). 1 bloco no front (`contracts.test.ts:185`, ignorado só sem a pasta do back, que o CI tem). |
| Dependências sem versionamento | Front: ranges `^` mas `npm ci` + lockfile (ok). Back: versões explícitas ou do BOM (ok). Ações: por tag major, não por SHA (CI-019). |
| Permissões excessivas | CI: `contents: read` (ok). `sync-to-public.yml` sem bloco `permissions` e o padrão do repositório é `write` com `can_approve_pull_request_reviews: true` (CI-021). |
| Exposição de segredos | `PUBLIC_REPO_TOKEN` passa por `env:` (correto), `persist-credentials: false` no checkout, mas o token vai para um `credential.helper` inline no push (88). Aceitável num runner efêmero. |
| Validação em branches importantes | **Ausente** (CI-001, CI-002). |
| Possibilidade de ignorar hooks | Sim, três formas: `--no-verify`; nunca rodar `npm ci` no front (nenhum `core.hooksPath`); JDK 25 ausente faz o back ser pulado com `exit 0` (92-94). Como o CI não bloqueia, **nada** compensa o salto (CI-001, CI-005). |
| Cenários críticos | Boa cobertura de segurança no front (CSP, cookies, sessão). Back sem SCA/SAST/segredos (CI-004). |
| Relatórios | Back: Surefire + JaCoCo sempre. Front: nenhum em sucesso (CI-020). |
| Local × CI | Divergências: Node 22 no CI vs. Node 26 local (mitigado no hook, 63-68); mvn do runner vs. `mvn` do Mac sem wrapper; JDK 27 padrão local vs. 25 (mitigado); `docker-compose.yml:3` usa `mysql:8.0` e os testes `mysql:8.4` (CI-019). |

**Segurança de cache e execução incremental.** O cache de dependências é seguro (chave = lockfile/`pom.xml`).
A execução incremental só é segura se (a) o filtro for conservador (qualquer dúvida roda tudo), (b) as branches
principais continuarem com a bateria completa e (c) o contrato front↔back for tratado como gatilho cruzado.

---

## 10. Problemas identificados

Legenda: **P** = prioridade; estado **Comprovado** (evidência direta) ou **Hipótese** (requer validação).

> Os IDs CI-013 e CI-016 foram descartados durante a auditoria (achados absorvidos por CI-009 e CI-019).

### Crítico

#### CI-001 — Nenhum gate real de merge em `prod`, `master` e `hml`
- **P:** Crítico · **Área:** CI/CD, governança · **Estado:** Comprovado
- **Local:** configuração do repositório (`gh api …/branches/{prod,master,hml}/protection` → 404 "Branch not protected").
- **Comportamento:** as três branches aceitam push e merge sem checks, sem revisão. Todos os 14 últimos PRs mergeados
  têm `base=prod`.
- **Problema:** em 22/12, os PRs #510, #512, #514, #515, #516 e #517 foram mergeados **3, 3, 7, 3, 4 e 5 s após a
  criação**, antes de o CI sequer terminar. Os pushes em `prod` de #510, #514, #515 e #517 falharam
  (`npm audit`; e2e do Cartão CNPJ ×2, causa de #514 inferida do run do PR; `erros.spec.ts:128`). Código com CI vermelho chegou a `prod`.
- **Impacto técnico:** a pipeline inteira é decorativa; qualquer defeito que ela encontre só é lido depois do merge.
  `prod` aciona deploy (Vercel/Railway) e a publicação pública.
- **Performance:** n/a (mas os 4 runs vermelhos pós-merge e as correções subsequentes custaram retrabalho e runs extras).
- **Solução:** ruleset para `prod` e `master`: exigir PR, exigir os checks **`Tipos, lint, testes e build`** e
  **`Backend (Spotless e testes)`** (os nomes dos agregadores), exigir branch atualizada (`strict`), bloquear force-push
  e exclusão, e aplicar também a administradores. Se a equipe precisa de "merge de emergência", usar *bypass* nominal,
  não ausência de regra.
- **Benefício:** transforma o CI de detector em barreira.
- **Riscos:** deixa de ser possível mergear em segundos; PRs só-front esperam o back (5 min) até CI-011 ser resolvido.
  Garantir primeiro que os nomes dos checks estejam estáveis (ver CI-002).

### Alto

#### CI-002 — Proteção da `dev` exige um check que não existe
- **P:** Alto · **Área:** governança · **Estado:** Comprovado
- **Local:** proteção de `dev` (`required_status_checks.contexts = ["Verificar Código e Build"]`, `strict: true`,
  `enforce_admins: false`). Nomes atuais: `Tipos, lint, testes e build` (`frontend-ci.yml:197`) e
  `Backend (Spotless e testes)` (`backend-ci.yml:104`).
- **Problema:** nenhum workflow publica `Verificar Código e Build`. PR para `dev` nunca satisfaz a regra; só mergeia
  por bypass de administrador. É uma regra herdada que ninguém exerce e dá falsa sensação de proteção.
- **Impacto:** `dev` está efetivamente travada ou desprotegida; confunde quem for ligar proteção em outras branches.
- **Solução:** trocar o contexto pelos dois nomes atuais (ou remover, se `dev` não é usada). Documentar que os nomes
  dos agregadores são contrato (o comentário `frontend-ci.yml:194-195` já diz isso, mas a regra não acompanhou).
- **Riscos:** nenhum além de CI-001.

#### CI-003 — Publicação pública e deploy não dependem do CI
- **P:** Alto · **Área:** CI/CD, entrega · **Estado:** Publicação **comprovada**; deploy **não verificado**
- **Local:** `sync-to-public.yml:8-12` (gatilho `push: prod`), ausência de `needs`/`workflow_run`/`if`.
- **Problema:** todo push em `prod` publica no repositório público (force-push, `:90`), mesmo com Frontend/Backend CI
  vermelhos (runs `51189480578`, `51185454834` concluíram `success` enquanto o CI do mesmo SHA falhava). O README diz
  que o front tem "build e deploy automáticos" na Vercel; Railway usa `healthcheckPath` (`railway.json`) mas nada no
  repositório indica "Wait for CI".
- **Impacto:** código reprovado pode ser publicado e implantado. A "barreira de segurança" do workflow protege dados
  do cliente, não qualidade.
- **Solução:** acionar `sync-to-public` via `workflow_run` dos dois CIs (`conclusion == 'success'`) ou convertê-lo em
  job com `needs`. Verificar no painel da Vercel ("Ignored Build Step"/"Wait for Checks") e do Railway ("Wait for CI")
  e ligar nos dois.
- **Riscos:** `workflow_run` roda no contexto da branch padrão; testar com `workflow_dispatch`.

#### CI-004 — Back sem análise de dependências, segredos ou SAST
- **P:** Alto · **Área:** backend, segurança · **Estado:** Comprovado (ausência)
- **Local:** `backend-ci.yml` inteiro; não há `.github/dependabot.yml` nem CodeQL.
- **Problema:** o front tem `npm audit`; o back (Spring Boot 4.1.0 + dezenas de bibliotecas fixadas manualmente em
  `pom.xml:20-40`: POI, PDFBox, httpclient5, AWS SDK, Google APIs) não tem nenhuma varredura. Nenhum dos dois módulos
  tem varredura de segredos, apesar de integrações reais (Sicoob/BB, Focus NFe, R2, Google) e de certificados `.pfx`
  tratados em `.gitignore`.
- **Impacto:** vulnerabilidades e vazamentos só são notados por acaso.
- **Solução:** Dependabot (maven, npm, github-actions); CodeQL para Java e TypeScript (gratuito em repositório público,
  verificar disponibilidade no privado); `gitleaks` no CI (e opcionalmente no pre-commit). Ver seção 12.
- **Riscos:** ruído inicial; começar não bloqueante e depois apertar.

### Médio

#### CI-005 — Hooks só se instalam pelo `npm ci` do front; documentação diz o contrário
- **P:** Médio · **Área:** pre-commit · **Estado:** Comprovado
- **Local:** `Codigo/Front/package.json:6`; `Codigo/Front/README.md:377` ("Não há hooks locais… A validação obrigatória
  é a CI").
- **Problema:** quem só mexe no back nunca roda `npm ci` e não recebe o hook (o `core.hooksPath` não é setado). O README
  do front está desatualizado e orienta a não esperar hooks; o hook existe desde `9b26df30`/`a20bd2c5`.
- **Impacto:** cobertura do hook é irregular entre pessoas; o back (Spotless) só reprova no CI.
- **Solução:** um instalador único (`scripts/install-hooks.sh`, `git config core.hooksPath .githooks`) citado no README
  raiz e no do back; manter o `prepare`; corrigir o README do front.
- **Riscos:** nenhum.

#### CI-006 — `cancel-in-progress: true` também em pushes de branches de deploy
- **P:** Médio · **Área:** CI/CD · **Estado:** Comprovado
- **Local:** `frontend-ci.yml:24-26`, `backend-ci.yml:25-27`.
- **Problema:** o grupo é por `github.ref`; um novo merge em `prod` cancela a verificação do merge anterior. Run
  `51184608997` (Backend CI, `prod`) terminou `cancelled`: o commit anterior ficou **sem validação pós-merge**.
- **Solução:** `cancel-in-progress: ${{ github.event_name == 'pull_request' }}` (cancela só em PR, onde o commit
  antigo é descartável).
- **Benefício:** todo commit que chega em `prod` tem veredito. **Risco:** mais runs concorrentes em rajadas de merge.

#### CI-007 — Testes MySQL do back dominam o tempo e iniciam um contêiner por classe
- **P:** Médio (feedback) / Alto (se o objetivo é tempo de PR) · **Área:** backend, testes · **Estado:** números
  **comprovados**, causa **hipótese**
- **Local:** `service/invoice/MysqlIntegrationSupport.java:53-56`; `startup/ApplicationStartupTest.java:54`;
  `pom.xml:299-305` (Surefire sem `forkCount`/`parallel`).
- **Problema:** as 10 classes mais lentas (todas com MySQL) somam 68% (UTC) e 76% (SP) do tempo de teste.
- **Solução recomendada:** (1) medir o custo de subir MySQL por classe (logs do Testcontainers com timestamps);
  (2) se for o esperado, adotar contêiner único por JVM (`static { mysql.start(); }` numa base comum) com limpeza
  de tabelas entre classes; (3) avaliar `reuse` de contexto Spring onde as configurações coincidirem.
  **Não** remover nem agrupar testes só para ganhar tempo.
- **Benefício:** [ESTIMADO] se cada classe gasta 5-8 s de startup (o que testes de 1-2 métodos sugerem), a economia
  pode ficar em dezenas de segundos por job; **medir antes de prometer.**
- **Riscos:** vazamento de estado entre classes; testes de concorrência/lock que dependem de banco limpo.

#### CI-008 — Back: matriz de fusos repete Spotless, compilação e resolução
- **P:** Médio · **Área:** backend, CI · **Estado:** Comprovado
- **Local:** `backend-ci.yml:31-71`.
- **Problema:** `spotless:check` (15-16 s) e compilação (≈ 18 s) rodam em cada job da matriz; o resultado é idêntico.
- **Solução:** job `format` separado (e paralelo) e matriz só com testes. O fuso exige reexecutar testes, não formatar.
- **Benefício:** [ESTIMADO] ~15 s de runner por run; feedback de formato não piora (hoje já falha em ~30 s).
- **Riscos:** o agregador `validate` precisa incluir o novo job.

#### CI-009 — e2e é o caminho crítico do front e não usa cache de build
- **P:** Médio · **Área:** frontend, performance · **Estado:** Comprovado (tempos), ganho **hipótese**
- **Local:** `frontend-ci.yml:149-183`; `playwright.config.ts:16-18,40`.
- **Problema:** 237 s = setup e `npm ci` ~25 s + Chrome 25 s + build/start ~31 s + 153 s de 111 testes em série (`workers: 1` porque o
  mock guarda estado em memória). `.next/cache` não é restaurado.
- **Solução (em ordem de risco):** cache de `.next/cache` (chave: lockfile + hash dos fontes); verificar se o Chrome
  do runner serve (`channel: chrome`); só então considerar *sharding* em N jobs, **cada um com seu mock backend** e
  portas próprias, ou tornar o mock isolado por worker. Sharding repete instalação+build+Chrome (~70 s fixos), então só
  vale se o tempo variável cair bem abaixo de 153 s por shard.
- **Benefício:** não encurta o PR enquanto o back (5m10s) for mais lento (seção 8.1).
- **Riscos:** vazamento de estado entre testes; flakiness por paralelismo.

#### CI-010 — O back, não o front, define o tempo de feedback do PR
- **P:** Médio · **Área:** priorização · **Estado:** Comprovado
- Registrado para evitar otimizar o lado errado: PR #519 = front 4m17s, back ~5m10s. Ver CI-007/CI-008 primeiro.

#### CI-011 — Sem execução incremental: PR de um módulo roda o outro inteiro
- **P:** Médio · **Área:** CI/CD, custo · **Estado:** Comprovado
- **Local:** comentários `frontend-ci.yml:7-10`, `backend-ci.yml:9-11`.
- **Problema:** ~500 s de runner por PR em módulo que não mudou. A decisão tem motivo válido (status obrigatório), mas
  existe forma de manter o status e filtrar.
- **Solução:** ver seção 12.3 (job `changes` + `if` nos jobs + agregador que aceita `skipped` **só** quando o filtro
  decidiu pular). **Cuidado obrigatório:** `Codigo/Back/src/main/java/**` é gatilho do front (contrato).
- **Riscos:** filtro errado deixa mudança sem validação; por isso a bateria completa permanece nos pushes das branches
  principais.

#### CI-012 — `npm audit` bloqueante, sem nível, com instalação desnecessária
- **P:** Médio · **Área:** frontend, segurança · **Estado:** Comprovado
- **Local:** `frontend-ci.yml:120-144`.
- **Problema:** falha com **qualquer** severidade, inclusive em dependências só de desenvolvimento, e depende do estado
  do registro do npm no momento: um advisory novo reprova PRs sem relação. Aconteceu em `prod` (run `51181832830`,
  corrigido por `fix-audit-parse5`). Também instala 12 s de dependências que o `npm audit` não usa (basta o lockfile).
- **Solução:** manter bloqueio para dependências de produção (`npm audit --omit=dev --audit-level=high`), mover a
  varredura completa para um agendamento diário (`schedule`) que abre issue, e remover `setup-node`+`npm ci` do job se
  o `npm audit` rodar apenas com `package.json` e lockfile.
- **Benefício:** menos reprovações por causa externa, sem perder visibilidade. **Risco:** afrouxar a política que a
  equipe adotou de propósito (`frontend-ci.yml:116-119`); decisão deve ser explícita.

#### CI-014 — O hook do back só olha `.java`
- **P:** Médio · **Área:** pre-commit · **Estado:** Comprovado
- **Local:** `.githooks/pre-commit:76`.
- **Problema:** `pom.xml`, `application*.properties` e migrações Flyway (`src/main/resources/db/migration`, 39 arquivos)
  não disparam nenhuma verificação local. Uma migração quebrada só aparece no CI (via `ApplicationStartupTest`).
- **Solução:** estender `JAVA_FILES` para `pom.xml` e `src/main/resources/**` e, para esses, ao menos `test-compile`
  (migrações exigem Docker; deixar para o pre-push). **Risco:** custo de mais commits disparando Maven.

#### CI-015 — Seleção de testes por nome é heurística
- **P:** Médio · **Área:** pre-commit · **Estado:** Comprovado (lógica), impacto **hipótese**
- **Local:** `.githooks/pre-commit:129-147`.
- **Problema:** back: `find … -name "${base}*Test.java"`; classe sem teste homônimo (entidade, repositório, DTO, config)
  só ganha `test-compile`, e testes com Testcontainers são sempre excluídos (135). Front: `vitest related` depende do
  grafo de imports; não pega dependência por `fs` como o `contracts.test.ts`.
- **Impacto:** o hook pode passar com um teste relevante vermelho. Aceitável **porque** o CI roda tudo, mas só vale se o
  CI for barreira (CI-001).
- **Solução:** documentar a limitação no cabeçalho do hook; mover a validação mais ampla para o pre-push (seção 12).

#### CI-018 — Sem pre-push; testes pesam no commit
- **P:** Médio · **Área:** pre-commit/DX · **Estado:** Hipótese (tempo não medido)
- **Problema:** `tsc` (projeto inteiro) e testes rodam a cada commit; commits pequenos e frequentes pagam o mesmo custo.
  Sem pre-push, não há ponto intermediário entre "commit" e "CI".
- **Solução:** deixar no pre-commit só o que é barato e corrige sozinho (Biome, Spotless) e mover tipos/testes afetados
  para o pre-push. **Antes**, medir 20-30 commits reais (script de tempo, seção 14). **Risco:** adiar o erro para o push
  pode irritar; compensar com mensagem clara e `SKIP_HOOK_TESTS`.

#### CI-019 — Ferramentas flutuantes e divergentes entre local, Docker e CI
- **P:** Médio · **Área:** reprodutibilidade · **Estado:** Comprovado
- **Local:** `runs-on: ubuntu-latest` (todos); `node-version: 22`; `actions/*@v4` (por tag);
  `channel: "chrome"` (Chrome estável do dia, `playwright.config.ts:24`); sem `mvnw` (o CI usa o `mvn` do runner,
  o `Dockerfile:2` usa `maven:3.9.16`); `docker-compose.yml:3` `mysql:8.0` vs testes `mysql:8.4`.
- **Impacto:** uma atualização do runner, do Chrome ou do Maven pode reprovar um PR sem mudança de código, e o
  ambiente local não é o do CI.
- **Solução:** Maven Wrapper (`mvnw`, fixa versão); `ubuntu-24.04` explícito; versões completas de Node/Java
  (`.nvmrc`/`engines`); ações por SHA com Dependabot; decidir o MySQL de referência (a versão de produção é
  **[NÃO VERIFICADA]**) e alinhar compose e testes.
- **Riscos:** manutenção de pins (Dependabot resolve).

### Baixo

#### CI-017 — Hook do back é pulado em silêncio sem JDK 25
- **Local:** `.githooks/pre-commit:92-94` (`exit` não é chamado; imprime aviso e segue). **Impacto:** Spotless só falha
  no CI. **Solução:** falhar (ou exigir `SKIP_BACK_HOOK=1` explícito) e documentar o `brew install openjdk@25`.

#### CI-020 — Poucos relatórios e nenhum limite de cobertura
- **Local:** `vitest.config.ts` (sem reporter nem cobertura); `frontend-ci.yml:185-192` (só em falha);
  `pom.xml:306` (JaCoCo "só relatório"). **Solução:** reporter JUnit/HTML do Vitest e do Playwright como artefato
  (`always()`), resumo no `GITHUB_STEP_SUMMARY`. Cobertura mínima: **não** ligar por reflexo; começar medindo a tendência.

#### CI-021 — Permissões padrão do repositório amplas
- **Local:** `gh api …/actions/permissions/workflow` → `default_workflow_permissions: write`,
  `can_approve_pull_request_reviews: true`; `sync-to-public.yml` sem `permissions`.
- **Solução:** padrão `read` no repositório; `permissions: contents: read` explícito em `sync-to-public.yml` (ele usa
  token próprio para o push) e desligar a aprovação de PR por Actions.

#### CI-022 — Resíduos e documentação desatualizada
- `Codigo/Back/bin/com/hortifruti/sl/hortifruti/mapper/UserMapperImpl.class` está versionado (artefato de IDE).
  `Codigo/Front/README.md:377` contradiz `.githooks`. `Codigo/Front/docs/frontend/DIAGNOSTICO_TECNICO_FRONTEND.md:126,563`
  ainda descreve `husky`/`lint-staged` (histórico; marcar como superado).

#### CI-023 — Três testes do back nunca rodam no CI
- **Local:** `SchemaValidationTest.java:28`, `LegacyStorageMigrationIntegrationTest.java:35`,
  `CombinedScoreStatusHistoryIntegrationTest.java:35` (`@EnabledIfSystemProperty("schema.validate.url")`).
- **Observação:** precisam de um banco com dados reais, então não pertencem ao CI padrão; o risco de esquema está
  coberto por `ApplicationStartupTest`. **Solução:** garantir que alguém os rode antes de mexer no esquema (checklist
  de PR) e fazer o CI **falhar** se o número de ignorados mudar de 3 (um teste novo "silenciado" passaria despercebido).

#### CI-024 — Detalhes do script do hook
- `xargs git add` e `xargs npx biome` sem `-0` (`.githooks/pre-commit:44-45,49,117`) quebram com nomes de arquivo com
  espaço **[HIPÓTESE; nenhum arquivo atual tem espaço]**. `package-lock.json` entra no filtro `*.json` do front (32) e
  passa pelo Biome **[HIPÓTESE]**; confirmar que `biome check` não reescreve o lockfile.

### Observação (não é defeito)

- O e2e com `retries: 0` está correto: todas as falhas de 22/12 eram bugs reais. Manter.
- A matriz de dois fusos nos dois módulos é cara em runner, mas pega uma classe de bug (datas) que já apareceu. Manter.
- JaCoCo ligado em todo `mvn test`, inclusive no hook local: custo não medido; provavelmente pequeno.

---

## 11. Resumo por prioridade

| ID | Prioridade | Área | Resumo | Estado |
|---|---|---|---|---|
| CI-001 | Crítico | Governança | Sem gate de merge em prod/master/hml; PRs mergeados em 3-7 s com CI ainda rodando | Comprovado |
| CI-002 | Alto | Governança | Check obrigatório da `dev` não existe | Comprovado |
| CI-003 | Alto | Entrega | Publicação pública (e talvez deploy) independe do CI | Parte não verificada |
| CI-004 | Alto | Segurança | Back sem SCA/SAST; nenhum módulo com varredura de segredos | Comprovado |
| CI-005 | Médio | Hooks | Hook só instala via `npm ci` do front; README do front desatualizado | Comprovado |
| CI-006 | Médio | CI | `cancel-in-progress` cancela validação pós-merge | Comprovado |
| CI-007 | Médio/Alto | Back | Testes MySQL = 68-76% do tempo; contêiner por classe | Números comprovados; causa hipótese |
| CI-008 | Médio | Back | Spotless e compilação duplicados na matriz | Comprovado |
| CI-009 | Médio | Front | e2e é o caminho crítico do front, sem cache de build | Comprovado / ganho hipótese |
| CI-010 | Médio | Priorização | Back define o feedback do PR | Comprovado |
| CI-011 | Médio | CI | Sem execução incremental; contrato front↔back precisa de gatilho cruzado | Comprovado |
| CI-012 | Médio | Front | `npm audit` frágil e com instalação desnecessária | Comprovado |
| CI-014 | Médio | Hooks | Hook do back ignora pom, properties e migrações | Comprovado |
| CI-015 | Médio | Hooks | Seleção de testes por nome é heurística | Comprovado / impacto hipótese |
| CI-018 | Médio | Hooks | Sem pre-push; custo no commit não medido | Hipótese |
| CI-019 | Médio | Reprodutibilidade | Versões flutuantes e divergência local/Docker/CI | Comprovado |
| CI-017 | Baixo | Hooks | Back pulado em silêncio sem JDK 25 | Comprovado |
| CI-020 | Baixo | Testes | Sem relatórios do front em sucesso | Comprovado |
| CI-021 | Baixo | Segurança | Permissões padrão do repo em `write` | Comprovado |
| CI-022 | Baixo | Manutenção | `.class` versionado, docs obsoletas | Comprovado |
| CI-023 | Baixo | Back | 3 testes nunca rodam no CI | Comprovado |
| CI-024 | Baixo | Hooks | `xargs` sem `-0`; lockfile no filtro do Biome | Hipótese |

---

## 12. Arquitetura recomendada

A divisão pedida cabe no projeto com ajustes. O princípio: **o CI é o árbitro; os hooks são conveniência de
feedback rápido; nada que o hook pula pode deixar de ser validado em CI.**

### 12.1 Pre-commit (meta: < 10 s típico; **medir** antes de fixar)
- Biome `check --write` nos arquivos staged (front) e Spotless `apply` nos staged (back), mantendo a separação
  total × staging parcial (já correta).
- `gitleaks protect --staged` (rápido) quando adotado (CI-004).
- Instalação única (`scripts/install-hooks.sh`), citada nos READMEs (CI-005).
- `tsc` e testes saem daqui **se** a medição de CI-018 mostrar que passam de ~10-15 s.

### 12.2 Pre-push (meta: < 60 s; pula com `--no-verify`/`SKIP_HOOK_TESTS`)
- Calcula o conjunto de arquivos do push (`merge-base` com `origin/prod` até `HEAD`), não só do último commit.
- Front: `tsc --noEmit` + `vitest related` do conjunto. Back: `mvn test` das classes afetadas (sem Testcontainers) e
  `test-compile` quando mudar `pom.xml`/migrações (CI-014).
- Reutiliza as funções de `.githooks/pre-commit` (extrair para `.githooks/lib.sh`).
- Não repete Biome/Spotless (já passaram no commit).

### 12.3 CI em Pull Requests
- **Job `changes`** (≈ 5 s): `git diff --name-only origin/<base>...HEAD` produz `front` e `back`:
  - `back` = `Codigo/Back/**` ou `backend-ci.yml`;
  - `front` = `Codigo/Front/**`, `frontend-ci.yml` **ou `Codigo/Back/src/main/java/**`** (contrato);
  - qualquer mudança em `.githooks/` ou fora dos dois módulos e de `docs/` → roda os dois (conservador).
- Jobs do front/back com `if: needs.changes.outputs.<x> == 'true'`; os agregadores `validate` passam a aceitar
  `skipped` **apenas** quando o job `changes` disse que era para pular (e continuam reprovando `failure`/`cancelled`).
  Assim o check obrigatório sempre publica resultado.
- Back: `format` (Spotless) como job próprio; matriz de fusos só com testes (CI-008).
- Front: `audit` sem instalar (CI-012); cache de `.next/cache` (CI-009).
- Relatórios (Vitest JUnit, Playwright HTML, Surefire, JaCoCo) como artefato `always()` (CI-020).

### 12.4 CI em branches principais (`prod`, `master`, `hml`, `dev`)
- **Bateria completa, sem filtro de caminho**, nos dois módulos e nos dois fusos (como hoje).
- `cancel-in-progress` desligado fora de PR (CI-006).
- `audit` completo (todas as severidades) em `schedule` diário, abrindo issue; CodeQL e `gitleaks` completos
  (CI-004).
- `sync-to-public` e o deploy só após os dois agregadores verdes (CI-003).
- Build da imagem Docker do back (`docker build`) como verificação de que o `Dockerfile` ainda fecha; hoje ele só é
  exercitado pelo Railway, depois do merge. **[HIPÓTESE]** que vale o custo; medir.

### 12.5 Quadro-resumo

| Verificação | Pre-commit | Pre-push | PR | Principais |
|---|---|---|---|---|
| Biome / Spotless (auto-correção) | ✔ (arquivos staged) | — | ✔ | ✔ |
| `tsc` | (avaliar) | ✔ | ✔ | ✔ |
| Testes afetados (Vitest / Surefire) | — | ✔ | — | — |
| Suíte completa, 2 fusos | — | — | ✔ (módulos afetados) | ✔ (tudo) |
| MySQL real (Testcontainers) | — | — | ✔ (se back) | ✔ |
| e2e Playwright | — | — | ✔ (se front/contrato) | ✔ |
| `npm audit` bloqueante (prod, ≥ high) | — | — | ✔ | ✔ |
| `npm audit` completo, CodeQL, gitleaks | — | — | — | ✔ (diário/push) |
| Build do front e check-env | — | — | ✔ | ✔ |
| Publicação / deploy | — | — | — | só com CI verde |

---

## 13. Plano de implementação priorizado

Estimativas de tempo abaixo são **[ESTIMADO]** salvo onde há medição citada. Cada fase deve começar com a medição
da seção 14 para ter linha de base.

### Fase 1 — Confiabilidade (nada de performance aqui)

| Mudança | Arquivos / local | Complex. | Risco | Benefício | Como validar |
|---|---|---|---|---|---|
| F1.1 Rulesets de `prod` e `master`: PR obrigatório, checks `Tipos, lint, testes e build` e `Backend (Spotless e testes)`, `strict`, sem force-push, inclui admins | Configuração do GitHub | Baixa | Médio (muda o hábito de merge) | CI vira barreira (CI-001) | Abrir PR com teste vermelho e verificar que o merge fica bloqueado |
| F1.2 Corrigir o contexto obrigatório da `dev` (ou removê-la) | Configuração do GitHub | Baixa | Baixo | CI-002 | PR para `dev` fica mergeável com os checks atuais |
| F1.3 `sync-to-public` via `workflow_run` dos dois CIs verdes; `permissions: contents: read` | `.github/workflows/sync-to-public.yml` | Média | Médio (contexto da branch padrão) | CI-003, CI-021 | `workflow_dispatch` em branch de teste; confirmar que não publica com CI vermelho |
| F1.4 Verificar/ligar "esperar CI" na Vercel e no Railway | Painéis (fora do repo) | Baixa | Baixo | CI-003 | Push com CI vermelho não gera deploy |
| F1.5 `cancel-in-progress` só em PR | `frontend-ci.yml:24-26`, `backend-ci.yml:25-27` | Baixa | Baixo | CI-006 | Dois merges seguidos em `prod`: ambos terminam |
| F1.6 Padrão de permissões do repositório para `read` | Configuração do GitHub | Baixa | Baixo | CI-021 | `gh api …/permissions/workflow` |
| F1.7 Dependabot (maven, npm, actions) + gitleaks (CI) + CodeQL | `.github/dependabot.yml`, novo workflow | Média | Baixo (ruído) | CI-004 | Primeiro PR do Dependabot; achado de teste do gitleaks |

### Fase 2 — Performance de baixo risco

| Mudança | Arquivos | Complex. | Risco | Benefício | Validação |
|---|---|---|---|---|---|
| F2.1 Spotless em job próprio | `backend-ci.yml` | Baixa | Baixo | −15 s de runner por run; feedback igual | Comparar duração dos jobs antes/depois |
| F2.2 `npm audit` sem `npm ci`, bloqueio só em prod ≥ high; audit completo agendado | `frontend-ci.yml:120-144` + novo agendamento | Baixa | Médio (política) | −~12 s e menos reprovações externas | Reexecutar sem `node_modules`; simular advisory |
| F2.3 Cache de `.next/cache` | `frontend-ci.yml`, `playwright.config.ts` | Baixa | Baixo | Reduz build (28 s / ~31 s) em valor a medir | Duração do passo em 5 runs |
| F2.4 Artefatos/relatórios Vitest e Playwright | `vitest.config.ts`, `frontend-ci.yml` | Baixa | Baixo | Diagnóstico mais rápido (CI-020) | Artefato presente em run verde |
| F2.5 Instrumentar tempos (seção 14) | scripts/CI | Baixa | Baixo | Linha de base | Planilha/`GITHUB_STEP_SUMMARY` |

### Fase 3 — Organização e paralelização

| Mudança | Arquivos | Complex. | Risco | Benefício | Validação |
|---|---|---|---|---|---|
| F3.1 Medir e reduzir custo dos contêineres MySQL (singleton por JVM) | `MysqlIntegrationSupport.java`, `ApplicationStartupTest.java`, testes MySQL | **Alta** | **Médio-alto** (isolamento) | Pode cortar parte dos 106-159 s [ESTIMADO, medir] | 10 execuções com `-Dtest.tz` nos dois fusos; mesma contagem de testes (1092) e 3 ignorados |
| F3.2 Dividir Surefire do back em dois shards (classes MySQL × demais) **somente se** F3.1 não bastar | `backend-ci.yml`, `pom.xml` | Média | Médio (custo fixo duplicado) | Reduz a parede; medir | Parede < baseline mesmo com setup duplicado |
| F3.3 Maven Wrapper, `ubuntu-24.04`, versões fixas, ações por SHA | `Codigo/Back/.mvn`, `mvnw`, workflows | Baixa | Baixo | Reprodutibilidade (CI-019) | Build local e CI com a mesma versão |
| F3.4 Instalador único de hooks e correção do README | `scripts/install-hooks.sh`, READMEs | Baixa | Baixo | CI-005, CI-022 | Clone limpo: hook ativo após o script |

### Fase 4 — Execução incremental e estrutura

| Mudança | Arquivos | Complex. | Risco | Benefício | Validação |
|---|---|---|---|---|---|
| F4.1 Job `changes` + filtro por módulo (contrato como gatilho cruzado) + agregadores tolerantes a `skipped` | os dois workflows | Média-alta | **Alto se mal feito** | ~500 s de runner por PR de um módulo só [MEDIDO como custo atual] | PR só-front, só-back, só-controller, só-docs, só-workflow: cada um dispara o conjunto esperado; PR com teste quebrado em cada módulo continua reprovando |
| F4.2 Pre-push com seleção por `merge-base`, reaproveitando `lib.sh` | `.githooks/pre-push`, `.githooks/lib.sh` | Média | Médio | Tira testes do commit (CI-018) | Cronometrar 20 pushes; comparar com baseline |
| F4.3 e2e em shards com mock por worker | `playwright.config.ts`, `e2e/mock-backend.mjs`, workflow | Alta | Médio-alto | Só vale se o front virar o caminho crítico | Mesma contagem (111) e resultado, tempo menor |
| F4.4 `docker build` do back em branches principais | novo job | Baixa | Baixo | Detecta quebra do `Dockerfile` antes do deploy | Falha proposital no Dockerfile |
| F4.5 Extensão do hook para `pom.xml`/migrações | `.githooks/pre-commit:76` | Baixa | Baixo | CI-014 | Commit só de migração dispara verificação |

**Ordem sugerida:** F1.* → F2.5 (medição) → F2.1-F2.4 → F3.3/F3.4 → F3.1 → F4.1 → F4.2. Itens F3.1 e F4.1 são os
que mais movem o tempo e os mais perigosos; só depois de ter o gate (F1) e a linha de base (F2.5).

---

## 14. Métricas a acompanhar

| Métrica | Como obter | Por quê |
|---|---|---|
| Duração de parede por workflow e por job (p50/p90) | `gh run list --json startedAt,updatedAt` + `gh api …/runs/{id}/jobs` | Linha de base; hoje só tenho amostra de poucos runs |
| Duração por passo (npm ci, tsc, build, Vitest, Playwright, Spotless, Surefire) | mesmo endpoint, `steps[]` | Achar regressão de tempo |
| Soma de minutos de runner por run | soma dos jobs | Custo (relevante para CI-011) |
| Tempo por classe de teste (back) e por arquivo (front) | `target/surefire-reports/TEST-*.xml`; reporter JSON do Vitest | Acompanhar CI-007; hoje os XMLs existem como artefato |
| % do tempo de teste em classes MySQL | idem | Resultado de F3.1 |
| Taxa de cache hit (npm, Maven, `.next/cache`) | logs do `setup-*` / `actions/cache` | Detectar invalidação indevida |
| Taxa de falha por causa (teste real, ambiente, rede/registro, cancelado) | classificar manualmente por 30 dias | Distinguir bug de flakiness (hoje, 22/12: bugs reais) |
| Merges com CI não verde / merges antes do CI terminar | `gh pr list` × status | Deve ir a **zero** depois de F1.1 |
| Tempo do pre-commit e do pre-push | `date +%s` no hook, gravado em arquivo local; amostra de 20-30 commits | Base para CI-018; nenhuma medida existe para o front |
| Quantidade de testes executados, ignorados e e2e | `Tests run:`, `passed`, `skipped` | Garantir que otimização não reduziu cobertura (hoje: 1092/3, 111 e2e, 60 arquivos Vitest) |
| Uso do cache do repositório | `gh api …/actions/cache/usage` | Hoje 3,04 GB / 10 GB |
| Alertas: Dependabot, CodeQL, gitleaks, audit agendado | painel de segurança | Após F1.7 |

---

## 15. O que não foi possível verificar

1. **Se Vercel e Railway esperam o CI** (CI-003): sem acesso aos painéis. O repositório não tem arquivos que
   configurem isso (`railway.json` só define o `healthcheckPath`).
2. **Plano/cota de minutos do GitHub** e se há cobrança por minuto; tamanho/CPU reais do runner.
3. **Tempo do hook no front:** o worktree não tinha `node_modules` e exige Node 22 (o Node local é 26). Só tenho os
   tempos de CI para as mesmas ferramentas.
4. **Tempo do hook completo do back:** medi Spotless, compilação e um teste isolado, não um commit real com testes
   afetados maiores.
5. **Quantos testes são flaky:** a amostra é de ~40 runs recentes (16-24/12/2026), concentrada em 22/12. Os poucos
   runs com falha eram defeitos reais, mas não há histórico longo.
6. **Causa exata da diferença de tempo entre os jobs SP e UTC do back** (ex.: 49 s × 9,3 s no `ApplicationStartupTest`).
7. **Se o `setup-java` usa `restore-keys` de fallback** para o cache do Maven quando o `pom.xml` muda.
8. **Versão do MySQL em produção** (README diz 8.0; testes usam 8.4; compose usa 8.0).
9. **Se `npm audit` roda sem `node_modules`** no projeto: é comportamento padrão do npm 7+, mas não testei neste repo.
10. **Se o Chrome do `ubuntu-latest` basta** para `channel: chrome` na versão que o Playwright 1.66 espera.
11. **Conteúdo de PDF/imagens na barreira de dados do `sync-to-public`:** o filtro verifica texto e PDF; imagens e
    arquivos compactados (docx/xlsx/zip) não são inspecionados **[HIPÓTESE de lacuna, fora do foco de CI/CD]**.
12. **Histórico antes de 16/12**: os PRs e runs listados são os 14 PRs e ~40 runs mais recentes.

---

## 16. Conclusão

A infraestrutura de validação do projeto é mais completa do que a média: dois fusos, MySQL real, build e navegador
de produção, ArchUnit e hooks que respeitam staging parcial. O que falta é **transformar essa validação em regra**.
Hoje o CI diz a verdade, mas depois do merge: seis PRs foram mergeados antes de o CI terminar, quatro deixaram `prod`
vermelha, a única branch protegida exige um check que não existe, e a publicação pública não espera ninguém.

Em performance, o diagnóstico é concentrado: o back define o tempo de feedback (~5m10s contra ~4m17s do front), e o
Surefire é 82% do seu `verify`, com as dez classes de MySQL real ocupando de 68% a 76% do tempo de teste. Esse é o
único lugar onde há ganho grande a buscar, e ele exige medir e mexer em testes de integração com cuidado. O resto são
ajustes pequenos (~15 s aqui, ~12 s ali) e redução de custo de runner por execução incremental, que é arriscada e só
deve vir depois de o gate existir.

**Sequência recomendada:** gate de merge (F1) → medição (F2.5) → ajustes baratos (F2) → testes MySQL (F3.1) →
execução incremental com o contrato front↔back como gatilho cruzado (F4.1).
