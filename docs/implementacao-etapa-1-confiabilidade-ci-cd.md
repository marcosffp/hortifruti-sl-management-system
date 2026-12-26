# Etapa 1 — Confiabilidade do CI/CD: implementação

> Data: 2026-12-24 · Referência: `docs/auditoria-ci-cd.md` (itens CI-001, CI-002, CI-003, CI-006, CI-021)
> **Estado: NÃO concluída.** Faltam o merge em `prod` e a verificação final
> (seção 9). Nada foi commitado nem enviado: as alterações de arquivo estão só no working tree.

Convenções: **[APLICADO]** já vale no GitHub e foi conferido lendo a API de volta;
**[NO ARQUIVO]** está no repositório mas só vale depois do merge em `prod`; **[PENDENTE]** depende de painel
externo ou de decisão; **[TESTADO]** executei de verdade; **[ESTÁTICO]** só revisei a configuração.

---

## 1. Problemas da auditoria tratados nesta etapa

| ID | Problema | Tratamento |
|---|---|---|
| CI-001 | Sem gate de merge em `prod`/`master`/`hml`; PRs mergeados em 3-7 s | Proteção de branch **[APLICADO]** |
| CI-002 | `dev` exigia check inexistente | Substituído pelos checks reais **[APLICADO]** |
| CI-003 | Publicação pública e deploy independem do CI | Publicação **[NO ARQUIVO]**; deploy **[PENDENTE]** |
| CI-006 | `cancel-in-progress` cancelava validação pós-merge | **[NO ARQUIVO]** |
| CI-021 | Permissões amplas | Padrão do repositório **[APLICADO]**; workflows **[NO ARQUIVO]** |

Itens de outras etapas (CI-004 varredura de segurança, CI-007..012 performance, CI-014 em diante hooks, CI-019
versões flutuantes) **não foram tocados**.

## 2. Confirmado durante a inspeção

1. **Os checks reais** de um commit da `prod` são publicados pelo app GitHub Actions (`app_id 15368`): os
   agregadores `Tipos, lint, testes e build` e `Backend (Spotless e testes)` (ambos `if: always()`, reprovam com
   qualquer resultado diferente de `success`) mais os jobs internos. O check `Verificar Código e Build`, exigido
   pela `dev`, **não existe** em nenhum run.
2. **`master`, `dev` e `hml` estão atrás da `prod`** (a `prod` tem 28 commits que a `master` não tem) e **não têm
   `frontend-ci.yml` nem `backend-ci.yml`**; só uma cópia antiga do `sync-to-public.yml`. A `master` é a branch
   padrão. O fluxo real é `feature → prod`: os 14 últimos PRs mergeados têm `base=prod`.
3. **Consequência para o desenho do gate:** `workflow_run` executa a versão do workflow que está na **branch
   padrão** (`master`), que não tem os CIs e está defasada. Por isso não foi usado (seção 6).
4. **Deploys:** a API do GitHub lista 78 *deployments* do app `railway-app[bot]` (ambiente `zonal-victory /
   production`), todos entre 2025-11-09 e 2025-11-27, com SHAs que já não pertencem a nenhuma branch remota. Não há
   statuses, comentários nem check-runs de Vercel nos commits/PRs recentes. O repositório não tem `vercel.json`;
   `Codigo/Back/railway.json` só define `healthcheckPath`. O `railway` CLI local está logado, mas só vê um projeto
   pessoal, não o de produção. **Não consegui verificar** se Vercel ou Railway esperam o CI.
5. **Permissões:** o padrão do repositório era `write`, com aprovação de PR por workflow liberada;
   `sync-to-public.yml` não declarava `permissions`.
6. **Repositório de organização com muitos administradores**, então `enforce_admins` atinge todos eles.

## 3. Arquivos modificados / criados

| Arquivo | Mudança |
|---|---|
| `.github/workflows/frontend-ci.yml` | bloco `concurrency` |
| `.github/workflows/backend-ci.yml` | bloco `concurrency` |
| `.github/workflows/sync-to-public.yml` | novo gatilho, gate de CI e permissões; passos de sanitização e publicação **inalterados** |
| `.github/scripts/apply-branch-protection.sh` (novo) | aplica/reaplica proteções e permissões do repo (`--apply`; sem a flag é dry-run) |
| `.github/scripts/test-sync-gate.sh` (novo) | testa o gate de CI do `sync-to-public` com `gh` simulado |
| `docs/implementacao-etapa-1-confiabilidade-ci-cd.md` (novo) | este relatório |

Nenhum teste, regra de negócio, `continue-on-error` ou retry foi adicionado ou removido. Os dois CIs rodam
exatamente as mesmas verificações de antes.

## 4. Alterações em cada workflow

**`frontend-ci.yml` e `backend-ci.yml`:** só `concurrency` (seção 7). Jobs, passos e nomes dos checks iguais. Já
tinham `permissions: contents: read`.

**`sync-to-public.yml`:** agora são dois jobs.
- `aguardar-ci` (`contents: read`, `actions: read`; sem segredo): espera o veredito dos CIs (seção 6).
- `publish` (`contents: read`; `needs: aguardar-ci`; `if: publicar == 'true'`): faz checkout do **SHA validado**
  (antes era `ref: prod`, que pode ter avançado), reconfirma que o SHA ainda é a ponta da `prod` e segue com os
  mesmos passos de antes (secret, cópia sanitizada, barreira de dados pessoais, push). O `GITHUB_TOKEN` fica
  só-leitura; a escrita é no repositório **público**, com `PUBLIC_REPO_TOKEN`.

## 5. Regras de proteção por branch **[APLICADO]**

Aplicadas por `.github/scripts/apply-branch-protection.sh --apply` e **conferidas lendo a API de volta**.

| Regra | `prod` | `master` | `hml` | `dev` |
|---|---|---|---|---|
| PR obrigatório | sim | sim | sim | sim |
| Aprovações humanas exigidas | 0 | 0 | 0 | 0 |
| Checks obrigatórios (app Actions) | `Tipos, lint, testes e build` + `Backend (Spotless e testes)` | idem | idem | idem |
| Branch atualizada (`strict`) | **sim** | **sim** | não | não |
| Vale para administradores | **sim** | **sim** | não | não |
| Force-push | bloqueado | bloqueado | bloqueado | bloqueado |
| Exclusão da branch | bloqueada | bloqueada | bloqueada | bloqueada |

Decisões e diferenças:
- **0 aprovações humanas:** o pedido foi PR + checks; com 1 aprovação, quem abre o PR não conseguiria mergear o
  próprio trabalho. Pode ser elevado depois.
- **`hml` e `dev` sem `strict` e sem `enforce_admins`:** estão defasadas em relação à `prod` e não são o caminho de
  entrega; exigir branch atualizada e valer para administradores poderia travar uma promoção/homologação que não
  conheço. Mantêm PR, checks e bloqueio de force-push/exclusão. Se `hml` virar rota obrigatória, trocar para
  `protect hml true true` no script e reaplicar.
- **`dev`:** o contexto obsoleto `Verificar Código e Build` foi **substituído**, não removido.
- Os contextos têm `app_id 15368`: só o GitHub Actions satisfaz a regra (um status externo com o mesmo nome não).
- Os agregadores `validate` reprovam em `failure`, `cancelled` e `skipped`; um check **pendente** também bloqueia
  o merge (comportamento padrão de check obrigatório).
- Um PR criado a partir de `master`/`dev`/`hml` antigas não terá os workflows e **não poderá ser mergeado**: é o
  comportamento desejado, mas surpreende. Branches devem partir da `prod`.
- Também **[APLICADO]**: `default_workflow_permissions = read` e `can_approve_pull_request_reviews = false`.

## 6. Dependência entre frontend, backend e publicação **[NO ARQUIVO]**

```
push em prod ─┬─► Frontend CI (evento push, SHA X)
              ├─► Backend  CI (evento push, SHA X)
              └─► Publish Portfolio Repo (SHA X)
                    job aguardar-ci  (consulta a cada 30 s)
                      • SHA X ainda é a ponta da prod?  não → publicar=false (obsoleto, sem erro)
                      • último run do front para (SHA X, push, prod, este repo) = success?
                      • último run do back  para (SHA X, push, prod, este repo) = success?
                      • algum terminou diferente de success (falha, cancelado, ignorado, timed_out) → job falha
                      • 40 min sem os dois verdes → job falha
                    job publish (só se publicar=true)
                      • checkout do SHA X; reconfirma que X ainda é a ponta da prod; publica
```

| Requisito | Mecanismo |
|---|---|
| Não publicar só por causa do push | Gate `aguardar-ci`; `publish` tem `needs` + `if` |
| Cancelado não é sucesso | Só `conclusion == "success"` vale; o resto vira `falha:*` |
| Mesmo commit | A consulta filtra `head_sha`, `head_branch=prod`, `event=push` e repositório de origem |
| Execução antiga não sobrescreve a nova | Checagem da ponta da `prod` no gate **e** de novo no `publish`; `publish` serializado (`group: publish-portfolio`, sem cancelar) |
| Evento/branch/repositório esperados | `on.push.branches: prod`; os jobs só rodam com `github.repository == '<org>/<repo>'` e `github.ref == refs/heads/prod` (vale também para `workflow_dispatch`) |
| Permissões mínimas | `contents: read` em tudo; `actions: read` só no job que consulta os runs |
| Continua publicando | Passos de sanitização e push idênticos aos anteriores |

**Por que não `workflow_run`:** (1) executa o arquivo da branch padrão (`master`), que não contém os CIs; (2) roda
com segredos num contexto disparado por outro workflow e, combinado com checkout de `head_sha`, é o caminho clássico
para executar código não confiável com privilégio. A alternativa roda no `push` da própria `prod` (protegida), não
executa nenhum script do repositório (só `cp`, `grep`, `sed`, `git`, `jq`) e não aceita PR nem fork.

**Trade-offs:**
- `aguardar-ci` fica ocioso até o CI acabar (~5 min por push em `prod`): custo de runner aceito, pois velocidade
  não é objetivo desta etapa.
- Para publicar depois de um CI vermelho: corrigir, deixar os dois CIs verdes **no mesmo commit** e usar "Re-run all
  jobs" na execução de publicação (ou `workflow_dispatch` na `prod`; ele passa pelo mesmo gate, não há atalho).
- Dois pushes quase simultâneos: o mais antigo termina como obsoleto e só o mais novo publica.
- Falha transitória da API do GitHub derruba o gate (`set -e`): falha fechada, nunca publica por engano.

## 7. `cancel-in-progress` **[NO ARQUIVO]**

Nos dois CIs:

```yaml
concurrency:
  group: <ci>-${{ github.event_name == 'pull_request' && format('pr-{0}', github.event.pull_request.number) || github.sha }}
  cancel-in-progress: ${{ github.event_name == 'pull_request' }}
```

| Evento | Grupo | Cancela? | Efeito |
|---|---|---|---|
| `pull_request` | `pr-<número>` | **sim** | Novo commit no PR substitui a validação anterior do mesmo PR |
| `push` em prod/master/dev/hml | `<SHA>` | **não** | Todo commit recebe veredito completo |
| `workflow_dispatch` | `<SHA>` | não | idem |

Agrupar por SHA (e não por branch) também evita o efeito do `concurrency` com `cancel-in-progress: false`, em que uma
execução **pendente** é descartada quando chega outra: com SHAs distintos nada compete pelo mesmo grupo.
`sync-to-public.yml` não tem `concurrency` no nível do workflow; só o job `publish` serializa publicações, sem cancelar.

## 8. Permissões

| Onde | Antes | Depois | Justificativa |
|---|---|---|---|
| Padrão do repositório | `write`; Actions podia aprovar PR | **`read`**; não aprova PR **[APLICADO]** | Menor privilégio |
| `frontend-ci.yml`, `backend-ci.yml` | `contents: read` | igual | Já era o mínimo; o upload de artefatos usa o runtime do Actions |
| `sync-to-public.yml` (workflow) | não declarado (herdava `write`) | `contents: read` | Mínimo |
| job `aguardar-ci` | — | `contents: read`, **`actions: read`** | `actions: read` é o necessário para listar runs de workflows; não escreve nada |
| job `publish` | — | `contents: read` | A escrita é no repositório público, com `PUBLIC_REPO_TOKEN` |

`PUBLIC_REPO_TOKEN` só aparece nos passos "Verificar secret" e "Publicar no repositório público"; nenhum código do
repositório é executado em passo algum.

## 9. Pendências externas e impeditivas

| # | Pendência | Onde / como | Por que importa |
|---|---|---|---|
| **P1** | **Mergear estas alterações em `prod`** | PR com base `prod` contendo `.github/**` e `docs/**` | Até o merge, a **versão antiga do `sync-to-public.yml` continua em `prod` e publica sem gate**. As proteções já impõem PR + checks para esse merge. |
| P2 | **Vercel: sem bloqueio próprio de deploy (decisão: risco aceito)** | Nenhuma ação. O plano Hobby não tem *Deployment Checks*; optou-se por não reconfigurar a Vercel. | A Vercel implanta a `prod`, que só recebe commits via PR com os dois checks verdes e branch atualizada (proteção aplicada, vale para administradores). Risco residual: administrador desligar a proteção, ou deploy nos minutos entre o merge e o CI pós-merge. Se isso virar problema, reavaliar uma branch `release` movida só pelo workflow. |
| **P3** | **Railway: Wait for CI** | **Feito pelo usuário no painel.** Eu não consegui ver o painel, então **não verifiquei**. Confirmar uma vez com um commit de CI vermelho (ver abaixo). | Impede deploy do back sem check suites verdes. Lembrar que ele também espera o `Publish Portfolio Repo`: se a publicação falhar, o deploy do back pode ficar bloqueado. |
| P4 | Confirmar que a `prod` é a branch que o Railway observa (e a Vercel) | mesmos painéis | Se observarem `master`, proteções e gate precisam acompanhar |
| P5 | Decidir se `hml` é rota obrigatória de promoção | equipe | Se for, endurecer `hml` como `prod` (seção 5) |
| P6 | Alinhar `master`, `dev` e `hml` com a `prod`, ou aposentá-las | equipe | Estão defasadas e sem CI; PRs a partir delas não terão os checks |

## 10. Testes realizados

### 10.1 Gate de publicação **[TESTADO]**
`.github/scripts/test-sync-gate.sh` extrai o **mesmo bloco `run:`** que o Actions executará e o roda contra um `gh`
simulado. 20 cenários, todos PASS:

| Cenário pedido | Cobertura | Resultado |
|---|---|---|
| Ambos aprovados, mesmo commit | "front ok + back ok" | publica |
| Front reprovado / back reprovado | 2 casos | **não** publica |
| Front/back cancelado | 2 casos (+ `skipped` e `timed_out`) | **não** publica |
| CI pendente (`in_progress`, `queued`) ou sem run | 3 casos, até estourar o prazo | **não** publica |
| Pendente que depois fica verde | espera e publica | publica |
| CI verde de **outro commit**, **outra branch**, **evento PR**, **outro repositório** | 4 casos | **não** publica |
| Run antigo falho + novo verde / antigo verde + novo falho | vale o mais novo | publica / **não** |
| Re-run (attempt 2) verde após falha / falho após verde | vale a última tentativa | publica / **não** |
| Execução antiga depois de uma nova (`prod` avançou) | commit obsoleto | **não** publica (sem erro) |

**Teste do teste:** injetei 3 defeitos (aceitar `cancelled` como sucesso; remover o filtro de SHA; remover a
checagem de obsolescência). O harness reprovou exatamente os cenários correspondentes em cada caso.

### 10.2 Validação estática **[ESTÁTICO]**
- Os 3 YAMLs carregam sem erro (Ruby/YAML) e mantêm seus jobs; `bash -n` nos scripts.
- `actionlint` e `shellcheck` **não estão instalados**; não rodei. As expressões de `concurrency` e o novo YAML do
  `sync-to-public.yml` só são validados de fato pelo GitHub na primeira execução.
- Proteção de branch: configuração lida de volta da API nas 4 branches (seção 5).

### 10.3 O que **não** consegui executar de verdade
| Cenário | Situação |
|---|---|
| Merge permitido com ambos verdes; bloqueado com front/back reprovado, pendente ou cancelado | **[ESTÁTICO]**: regra aplicada e lida de volta; falta exercitar com um PR real |
| Push direto em `prod`/`master` rejeitado | **[ESTÁTICO]**; para provar, tentar o push (não tentei: seria uma escrita real na branch) |
| Novo push em PR cancela a validação anterior; push em `prod` não cancela | **[ESTÁTICO]**; exige 2 pushes seguidos num PR e 2 merges seguidos |
| `sync-to-public` ponta a ponta com o novo YAML | Só após P1: `workflow_dispatch` na `prod` com CIs verdes e depois com um CI forçado a falhar |
| Vercel/Railway não implantam commit reprovado | **Não verificado**; depende de P2/P3 |

## 11. Limitações e riscos remanescentes
- **Até P1, a publicação pública continua sem gate** (workflow antigo em `prod`).
- **A Vercel não espera o CI** (plano Hobby; risco aceito). A garantia é indireta: `prod` só recebe PR com CI verde. O Railway depende do Wait for CI, que não verifiquei.
- Com 0 aprovações, quem abre um PR verde pode mergeá-lo sozinho; não há revisão humana obrigatória.
- `hml` e `dev` aceitam bypass de administrador (seção 5).
- O gate consome minutos de runner e depende da API do GitHub.
- Os nomes dos agregadores `validate` agora são contrato com as regras de proteção: renomeá-los sem reaplicar o
  script deixa os PRs sem poder mergear.
- Restante da auditoria (varredura de segurança, hooks, performance) fica para as próximas etapas.

## 12. Critérios de conclusão

| Critério | Estado |
|---|---|
| `prod` e `master` protegidas por PR + checks obrigatórios | ✅ aplicado e conferido |
| `dev` usa os checks corretos | ✅ |
| `hml` com proteção compatível | ✅ (diferenças documentadas) |
| Front e back obrigatórios nas branches protegidas | ✅ |
| Workflows com permissões mínimas | 🟡 repositório ✅ aplicado; workflows no arquivo, valem após P1 |
| Cancelamento não interrompe validações importantes | 🟡 no arquivo, vale após P1 |
| `sync-to-public` depende dos dois CIs do mesmo commit | 🟡 no arquivo e testado offline, vale após P1 |
| Cenários críticos validados | 🟡 gate testado; merge e cancelamento só estáticos |
| Railway não implanta commit inválido | 🟡 configurado pelo usuário, **não verificado por mim** |
| Vercel não implanta commit inválido | 🟡 **risco aceito**: sem bloqueio na Vercel; a garantia é o merge só com CI verde (seção 9, P2) |
| Pendências externas identificadas e documentadas | ✅ seção 9 |

**Verificação final (obrigatória):** (a) push em `prod` com CIs verdes → a cópia pública é publicada; (b) commit com CI
vermelho → a cópia pública **não** muda e o Railway não implanta (a Vercel não é bloqueada: risco aceito). Só então a Etapa 1 pode ser dada como concluída.
