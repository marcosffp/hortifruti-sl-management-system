# Como trabalhamos: mudanças, versões e releases (GCS)

Este documento explica, na prática, como o projeto organiza o código e as configurações, como uma mudança chega à `prod`, como sabemos qual versão é qual e quem pode fazer o quê. É a parte de **Gerência de Configuração de Software (GCS)** do projeto. Os termos da disciplina aparecem no glossário (seção 8).

Os pipelines que fazem parte destas regras estão em [`ci-cd.md`](ci-cd.md). Ambiente local e hooks, em [`../CONTRIBUTING.md`](../CONTRIBUTING.md). Este documento é sincronizado com o repositório público: não contém credenciais nem dados de clientes.

**Como ler.** Cada regra tem uma etiqueta que diz quem a garante:

| Etiqueta | Significa |
|---|---|
| `[automático]` | O GitHub ou um workflow **bloqueia** o desvio (proteção de branch, regra de tags, gate) |
| `[combinado]` | Acordo da equipe; nada impede tecnicamente o desvio |
| `[admin]` | Depende de decisão ou permissão de administrador do repositório |
| `[externo]` | Depende de serviço fora do GitHub (Railway, Vercel) e não é verificável pelo repositório |

## 1. Visão geral

1. Tudo vive em **um repositório**, com **uma única linha de integração: a branch `prod`**.
2. Cada mudança nasce numa **branch curta**, vira um **PR**, passa pelos **mesmos checks** e é integrada com *merge commit*.
3. A cada merge, os CIs rodam de novo na `prod` e, se ficarem verdes, o **espelho público** é atualizado.
4. Uma **versão** é uma tag `vX.Y.Z` criada pelo workflow de release sobre um commit da `prod` com os CIs verdes. Hoje a publicação real está **congelada** até o responsável autorizar; a simulação está liberada.
5. **O merge na `prod` é o deploy do back.** Nenhum workflow implanta, mas a Railway implanta automaticamente a cópia pública que o espelho publica após os CIs verdes (`ci-cd.md`, seções 6 e 9); o front (Vercel) não é verificável pelo repositório (`[externo]`). A tag de release é só registro.

**O que versionamos e como cada coisa é identificada:**

| O quê | Identificação |
|---|---|
| Código do back e do front, e os testes | Commit (SHA) na `prod`; a versão do produto é a tag `vX.Y.Z` |
| Migrações do banco (Flyway) | `V<n>__<descrição>.sql`; só para frente e nunca editadas depois de aplicadas (o checksum do Flyway quebra a inicialização) |
| Dependências | `pom.xml` e `package-lock.json`, atualizados por PR do Dependabot |
| Pipelines, scripts e exceções de segurança | `.github/`, revisados por PR como o código |
| Imagem de produção | `Codigo/Back/Dockerfile`; o JAR é identificado pelo SHA-256 (reproduzível) |
| Documentação | `README.md`, `CONTRIBUTING.md`, `CHANGELOG.md`, `Documentacao/ci-cd.md`, `Documentacao/gcs.md` |

Fora do alcance do repositório: variáveis e secrets de cada ambiente, banco de produção e configurações da Railway e da Vercel (`[externo]`).

## 2. A vida de uma mudança

| Passo | O que acontece | Onde fica o registro |
|---|---|---|
| 1. Pedido | Issue pelo formulário **Solicitação de mudança** (`.github/ISSUE_TEMPLATE/solicitacao-de-mudanca.yml`): tipo, urgência, o quê e por quê, critério de aceite, impacto | Issue |
| 2. Triagem | Quem for implementar confere se o pedido é válido e não duplicado; se não for, fecha a issue com o motivo | Issue |
| 3. Trabalho | Branch curta a partir da `prod`; commits no padrão abaixo | Git |
| 4. PR | Modelo `.github/pull_request_template.md` (por quê, impacto, risco, validação, reversão); `Closes #N` | PR |
| 5. Checks | Os checks obrigatórios, mais segredos, SAST e imagem Docker (ver `ci-cd.md`) `[automático]` | Checks do PR |
| 6. Revisão | Seção 5 | PR |
| 7. Merge | *Merge commit* na `prod`; a branch é apagada | Git |

- **Tipos de mudança.** *Padrão* (dependência, formatação, documentação): passos 3 a 7, sem issue (escreva `nenhuma` no PR). *Normal*: todos os passos. *Emergencial*: seção 6. `[combinado]`
- **Padrão de commit e de título de PR:** `tipo(escopo): descrição`, com `tipo` em `feat`, `fix`, `perf`, `docs`, `ci`, `chore`, `refactor`, `test`, `build`. Um `!` depois do tipo marca mudança incompatível (`feat(api)!:`). `[combinado]`
- **Método de merge:** *merge commit*. Ele grava `Merge pull request #N` com o título do PR, e é daí que o release monta a lista de mudanças. *Squash* é tolerado se o título terminar com `(#N)`. *Rebase* não, porque perde a ligação entre commit e PR. O GitHub permite os três métodos, então a restrição é `[combinado]`.
- **Quando integrar:** a pessoa que mantém a `prod` decide, com o dono do negócio, olhando a consequência de não fazer, o benefício, quantos usuários são afetados e o custo. `[combinado]`
- **Migrações de banco:** só para frente e compatíveis com a versão anterior do código (permite reverter o deploy sem reverter o banco). Nunca editar uma migração já aplicada: o checksum do Flyway quebra a inicialização. `[combinado]`
- **Rastreabilidade:** issue (`Closes #N`) → PR → merge commit (`Merge pull request #N`) → tag `vX.Y.Z` → Release (lista de PRs, SHA do commit, execução do workflow, SHA-256 do JAR, SBOMs). O Release registra quem acionou o workflow.

## 3. Branches e proteção da `prod`

- **`prod` é a única linha de integração** e a branch padrão. O espelho público é publicado a partir dela. Não existem outras branches de longa duração; não recriar `dev`, `hml` ou `master`. (`hml` continua sendo perfil Spring e ambiente de homologação do back, sem relação com branch.)
- Trabalho em **branch curta** nomeada `<autor>/<tipo>-<assunto>` (ex.: `marcosffp/fix-nfe-icms`), apagada depois do merge. `[combinado]` O GitHub não apaga sozinho (`delete_branch_on_merge` está desligado; ligar é decisão `[admin]`).
- A `prod` exige: PR, os dois checks verdes (`Tipos, lint, testes e build` e `Backend (Spotless e testes)`), branch atualizada com a `prod` (`strict`), sem force-push, sem exclusão, **valendo também para administradores**. Exige 0 aprovações (seção 5). `[automático]` Aplicada por `.github/scripts/apply-branch-protection.sh` (seção 7).
- Esses dois nomes são o **resumo** de cada CI (um job que exige todos os outros verdes). **Não os renomeie**: um check obrigatório com nome novo fica "Expected — Waiting" e trava todos os merges. Se for preciso renomear, atualize o script e a proteção no mesmo PR.

## 4. Versões e releases

### Como numeramos

Uma versão para o produto inteiro (back, front e migrações), em **SemVer 2.0.0** `MAJOR.MINOR.PATCH[-pré]`, registrada pela **tag `vX.Y.Z`**. `0.0.1-SNAPSHOT` (pom) e `0.1.0` (package.json) **não** são a versão do produto: nenhum processo as lê. `[combinado]`

| Sobe | Quando | Sinal no PR |
|---|---|---|
| **MAJOR** | Mudança incompatível: remove ou renomeia endpoint, campo ou contrato front↔back; muda formato persistido de modo que o código anterior não leia; exige variável de ambiente nova **sem valor padrão**; remove funcionalidade usada | `!` no título |
| **MINOR** | Funcionalidade nova compatível, inclusive migração só para frente que o código anterior tolera | `feat` |
| **PATCH** | Correção compatível, desempenho, ajuste de dado de produto | `fix`, `perf` |
| (nenhuma) | Só documentação, CI, refatoração, testes, build | `docs`, `ci`, `chore`, `refactor`, `test`, `build` |

Pré-lançamento (`1.2.0-rc.1`) ensaia uma versão e sai marcado como *pre-release*. Uma versão publicada nunca é movida nem reutilizada.

- `[automático]` no workflow de release: SemVer válido e versão **maior** que a maior tag `vX.Y.Z`. O **nível** (major, minor, patch) é decisão humana pela tabela; nenhum script o verifica. `[combinado]`
- **Tags imutáveis.** A regra `Tags de release v* (imutáveis)` (sem exceções) bloqueia **exclusão e alteração** de tags `v*`, para todos, administradores incluídos. `[automático]` Foi verificada tentando mover uma tag existente (rejeitada). Para remover uma tag criada por engano, um administrador precisa desativar a regra.
- **Criação** de tag `v*` não é restrita: o job de publicação cria a tag com o `GITHUB_TOKEN` e quem tem escrita também consegue. Uma tag mais alta criada fora do fluxo passaria a ser a base do release seguinte. Recomendação `[admin]`: acrescentar a regra de criação à mesma regra de tags, com o app *GitHub Actions* como única exceção. Só se comprova com uma publicação real, por isso não foi aplicada.
- **Versões antigas** (`v0.0.1`, `v0.0.2`, `v0.0.2-r`, `v1.0.0`): ficaram num histórico órfão, sem ancestral comum com a `prod`. A tabela de correspondência (tag → commit equivalente, de árvore idêntica) está em [`../CHANGELOG.md`](../CHANGELOG.md).

### O que é uma versão publicada

É a tag `vX.Y.Z` (imutável) sobre um commit da `prod` com os dois CIs verdes, mais os SBOMs CycloneDX do back e do front e a proveniência no corpo do Release (commit, execução, quem acionou, SHA-256 do JAR). O release **não anexa o JAR**: prova que o commit é reconstruível (dois builds do Dockerfile de produção, sem cache, geram o mesmo SHA-256).

### Como publicar

Estado: **publicação real congelada** até decisão do responsável; a simulação está liberada.

1. Escolher a versão pela tabela acima.
2. Rodar `gh workflow run release.yml --ref prod -f versao=X.Y.Z -f dry_run=true` (mecânica em `ci-cd.md`, seção 7). Os avisos da simulação viram **erros** no release real. Conferir a lista de PRs das notas.
3. Só com autorização do responsável: repetir com `dry_run=false`. O workflow cria a tag no SHA validado e o Release.

`[automático]` antes de publicar: SemVer, versão maior que a maior tag, tag inexistente, SHA = ponta da `prod`, dois CIs verdes **do mesmo SHA**, JAR reproduzido, ao menos um PR nas notas, execução só na `prod` por `workflow_dispatch`, ambiente `release` restrito à `prod`. Falha da API do GitHub bloqueia o release real.

### Limites das travas

- O script que impõe as travas é o do **próprio commit** que será lançado: quem altera o `release.yml` ou o `release-governanca.py` pode remover as travas, porque a `prod` não exige revisão. A defesa é detectiva (o Release registra quem acionou; o histórico do workflow fica no GitHub).
- Não há aprovação de segunda pessoa imposta (seção 5).
- **Fora da versão publicada** (`[externo]`): variáveis e secrets por ambiente, versão do MySQL de produção e a imagem final construída pela plataforma. Reconstruir a produção de uma versão depende disso.
- A reprodutibilidade do JAR é provada na mesma execução; a imagem base não é fixada por digest (ver `ci-cd.md`, seção 4).

## 5. Revisão, responsabilidades e permissões

O plano atual do GitHub não permite exigir revisor sem travar quem trabalha sozinho (o autor não aprova o próprio PR) e há uma única pessoa ativa. Por isso:

| Situação | Regra | Tipo |
|---|---|---|
| Qualquer PR | O autor relê o próprio diff antes do merge e preenche o modelo | `[combinado]` |
| PR que toca `.github/workflows/`, `.github/security/`, autenticação, migração de banco ou **dado fiscal/financeiro** | Pedir revisão de uma segunda pessoa. Sem ela, escrever no PR "sem revisor independente: <motivo>" e, para dado fiscal, quem confirmou a regra com o negócio | `[combinado]` |
| Release real | Outra pessoa confere a simulação e a lista de PRs antes (o plano Team não oferece revisor de ambiente em repositório privado) | `[combinado]` |
| Proteções, permissões, secrets, ambientes | Só com autorização registrada de quem administra; nunca para facilitar um teste | `[combinado]` / `[admin]` |

| Papel | Pode | Estado hoje |
|---|---|---|
| Autor | Criar branch, abrir PR, integrar o próprio PR | 6 pessoas no time, 1 ativa |
| Revisor independente | Conferir simulação e PR sensível | Qualquer colaborador que não seja o autor |
| Responsável pela `prod` | Autorizar release real e mudança de proteção | **A definir pela equipe**; enquanto não houver, o release real segue congelado |
| Administração | Alterar proteções, secrets, ambientes e regras de tag | **64 contas com papel admin** (`collaborators?affiliation=all`; o time `hortifruti-sl` tem permissão admin) |

**Não há aprovação independente imposta em nenhum ponto:** a `prod` exige 0 aprovações, não há `CODEOWNERS` (apontaria para o próprio autor) e, com 64 administradores, nenhuma exigência de segunda pessoa seria uma trava real. Reduzir administradores e definir o responsável pela `prod` são decisões `[admin]`. Quando houver duas ou mais pessoas ativas, o passo seguinte é exigir 1 aprovação na `prod` e criar `CODEOWNERS` para os caminhos sensíveis. Reavaliar (registrando em issue) no primeiro destes: uma segunda pessoa com 3 ou mais PRs mesclados em 30 dias; a véspera da primeira publicação real; 26/03/2027.

## 6. Quando algo dá errado

**Emergência** = produção parada, falha de segurança ou dado fiscal/financeiro errado em uso. Muda a velocidade e a ordem dos passos; **não** muda checks obrigatórios, branch protegida nem PR. `[combinado]`

1. Issue com urgência **Emergência** (ou o PR descreve e a issue vem em seguida).
2. Branch `<autor>/hotfix-<assunto>` a partir da `prod`, com a menor correção possível.
3. PR com checks verdes (nunca `--no-verify` nem desativar verificação); sem revisor independente, registrar o motivo.
4. Merge. Em até 1 dia útil: issue de acompanhamento (teste faltante, causa raiz, documentação) e, se for dado fiscal, confirmação com o dono do negócio.
5. A correção entra no próximo release ou num patch `X.Y.(Z+1)`. O release é registro, não implantação.

| Situação | Ação |
|---|---|
| Merge quebrou a `prod` | PR com `git revert -m 1 <merge>`, pelos mesmos checks |
| Deploy ruim do back | Reverter o merge na `prod` (o espelho republica e a Railway implanta de novo) ou restaurar o deployment anterior saudável no painel (confirmar `/actuator/health`). Procedimento de plataforma, **não ensaiado neste projeto** `[externo]` |
| Deploy ruim do front | Restaurar o deployment anterior no painel da Vercel `[externo]` |
| Migração de banco problemática | Flyway é só para frente: nova migração corretiva. Restaurar backup é decisão do responsável pelo banco |
| Cópia pública errada | `gh workflow run sync-to-public.yml --ref prod -f republicar=true` |
| Check obrigatório renomeado ou perdido | Voltar o nome no workflow; reaplicar a proteção com `apply-branch-protection.sh --apply` (administrador) |
| Release real publicado por engano | A tag é imutável: não reutilizar a versão. Publicar um patch seguinte. Apagar o Release (não a tag) e a tag só com um administrador desativando a regra de tags, registrando o motivo |

## 7. Limites conhecidos e scripts

| Tema | Situação |
|---|---|
| Aprovação independente (PR e release) | Não imposta (seção 5) |
| Número de administradores | 64; reduzir é decisão `[admin]` |
| Criação restrita de tags | Recomendada, não aplicada (seção 4) |
| Primeiro release real | Congelado até autorização do responsável |
| Secrets `API_BASE_URL` e `API_TOKEN` | Sem consumidor no GitHub; excluir é decisão `[admin]` (não mexer nas variáveis de mesmo nome na Railway) |
| Serviço, branch e commit em produção; MySQL de produção; migração V40 aplicada | Dependem dos painéis Railway e Vercel `[externo]` |
| Segredo e varredura nativos do GitHub | Indisponíveis no plano (compensados por Gitleaks, Semgrep e SpotBugs) |

| Script | Para quê |
|---|---|
| `.github/scripts/apply-branch-protection.sh` | Dry-run por padrão; `--apply` (exige administrador e `gh` autenticado) aplica, de forma idempotente: proteção da `prod` (checks obrigatórios com `app_id` 15368, `strict`, administradores incluídos), regra de tags `v*` (exclusão e alteração) e permissões padrão do `GITHUB_TOKEN` somente leitura, sem aprovação de PR por workflows |
| `.github/scripts/release-governanca.py` (+ teste) | Regras de versão e notas do release |
| `scripts/instalar-hooks.sh`, `.githooks/` | Hook de pré-commit local |

Versões de JDK (25), Node (24), npm (11), MySQL (9.7.4.1) e Maven, e onde alterá-las: [`../CONTRIBUTING.md`](../CONTRIBUTING.md), seções 1, 2 e 10. Exceções de segurança ficam versionadas, com motivo (`ci-cd.md`, seção 5).

## 8. Glossário: a disciplina e o que fazemos

Para quem conhece a teoria de Gerência de Configuração, onde cada conceito aparece na prática:

| Conceito | No projeto |
|---|---|
| Item de configuração | Tudo o que está na tabela da seção 1 |
| Baseline (linha de base) | Versão publicada: tag `vX.Y.Z` imutável + CIs verdes + SBOMs + proveniência (seção 4) |
| Controle de mudanças, solicitação de mudança | Issue com o formulário + PR (seção 2); "comitê" = a pessoa que mantém a `prod`, com o dono do negócio |
| Mudança padrão, normal e emergencial | Seção 2 e seção 6 |
| Controle de versão e ramificação | Git; modelo de uma branch única (`prod`) com branches curtas e PR, o chamado *GitHub Flow* |
| Contabilidade de status (o que mudou, quando, por quem) | Histórico Git, `Merge pull request #N`, lista de PRs e proveniência em cada Release, SBOMs, `gh pr list` e `gh run list` |
| Auditoria funcional (o produto faz o que se pede) | Testes unitários, de integração e de navegador nos dois CIs, a cada PR e a cada merge |
| Auditoria física (o artefato é o que o commit descreve) | `BUILD_ID` = commit no front; JAR reproduzido em dois builds e SBOMs no release |
| Construção e integração contínua | Os dois CIs (`ci-cd.md`); build por comando único (`./mvnw`, `npm ci`) com versões fixadas |
| Gerência de releases | Seção 4 e workflow `Release · baseline` |
| Papéis e responsabilidades | Seção 5 |
