# CI/CD

Referência operacional única dos pipelines do repositório. Regras de branch, PR, versionamento, tags e release (o lado de gestão): [`gcs.md`](gcs.md). Ambiente local, versões e hooks: [`../CONTRIBUTING.md`](../CONTRIBUTING.md).
Este documento descreve o que existe em `.github/` na `prod`. É sincronizado com o repositório público: não contém credenciais nem dados de clientes.

## 1. Visão geral

| Workflow (nome no Actions) | Quando roda | O que decide |
|---|---|---|
| **CI · Frontend** | Todo PR e todo push na `prod` | Se o front compila, passa nos testes (2 fusos e navegador), não tem dependência vulnerável, segredo nem padrão inseguro |
| **CI · Backend** | Todo PR e todo push na `prod` | Se o back passa nos testes (2 fusos, MySQL real), na formatação e no SAST, e se a imagem Docker constrói |
| **Publicação · espelho público** | Quando um CI termina na `prod` | Se a `prod` pode ser copiada, sanitizada, para o repositório público. **É esta cópia que a Railway implanta** (seção 6) |
| **Release · baseline** | Manual (e em simulação em PR que mexe no release) | Se um commit pode virar versão `vX.Y.Z` |
| **Auditoria · dependências (semanal)** | Segunda 09:00 UTC | Se há dependência com vulnerabilidade critical/high (abre issue) |

```
feature ──PR──▶ prod        proteção: 2 checks obrigatórios, branch atualizada (strict), vale para administradores
                 │
   PR ─┬─ CI · Frontend   tipos · lint · build (BUILD_ID = commit) · testes (2 fusos) · E2E · npm audit · Gitleaks · Semgrep · scripts
       └─ CI · Backend    testes (2 fusos, MySQL real) · Spotless · SAST (Semgrep, SpotBugs) · imagem Docker
                 │ merge
   push prod ─┬─ CI · Frontend + CI · Backend   (a mesma bateria, sobre o commit integrado)
              └─ Publicação · espelho público   espera os dois CIs do MESMO commit → cópia sanitizada ao repositório público
                                                 └─ Railway (back) implanta a cópia pública: merge verde = deploy em produção

segunda 09:00 UTC ─ Auditoria · dependências (OSV-Scanner; abre issue se critical/high)
decisão humana   ─ Release · baseline, workflow_dispatch na prod: validar → empacotar → publicar
```

**Nomes no Actions.** Workflow = `<momento> · <assunto>`. Job = `<área> · <o que verifica>` (`Front ·`, `Back ·`, `Publicação ·`, `Release ·`, `Auditoria ·`), para que o check seja identificável mesmo na lista de checks, onde só o nome do job aparece. Os dois checks **obrigatórios** da `prod` são os resumos de cada CI e **mantêm o nome antigo de propósito**: `Tipos, lint, testes e build` (front) e `Backend (Spotless e testes)` (back). Na lista de checks de um PR, o job `Front · tipos, lint e build` é só uma das verificações do front; o resumo é o outro, de nome parecido.

| Arquivo | Função |
|---|---|
| `.github/workflows/frontend-ci.yml`, `backend-ci.yml` | CIs; rodam em todo `pull_request`, em `push` na `prod` e em `workflow_dispatch` |
| `.github/workflows/sync-to-public.yml` | Publicação do repositório público |
| `.github/workflows/release.yml` | Release · baseline |
| `.github/workflows/auditoria-semanal.yml` | OSV-Scanner semanal |
| `.github/scripts/` | Gates e seus testes (`test-*.sh`/`test-*.py`); `apply-branch-protection.sh` aplica a proteção da `prod` e o ruleset de tags |
| `.github/security/` | Exceções e triagens versionadas |
| `.github/dependabot.yml` | Atualizações de dependências |
| `.githooks/`, `scripts/instalar-hooks.sh` | Hook de pré-commit local (ver `CONTRIBUTING.md`, seção 7) |

Padrões de todos os workflows: Actions fixadas por SHA completo (comentário `# vX.Y.Z`; o Dependabot as atualiza); `permissions: contents: read` por padrão e escrita só onde necessária; runner `ubuntu-26.04`; `persist-credentials: false` no checkout; CIs com `concurrency` por PR (um push novo cancela a execução anterior do mesmo PR) e por SHA em `push` (sem cancelamento).

## 2. Fluxo de PR e integração

1. Branch curta a partir da `prod`; PR para a `prod` com o modelo `.github/pull_request_template.md`.
2. Os dois checks obrigatórios precisam estar verdes **e** a branch atualizada com a `prod` (se a `prod` andou, atualize a branch e espere o CI de novo): `Tipos, lint, testes e build` e `Backend (Spotless e testes)`.
3. Merge na `prod` (convenções em [`gcs.md`](gcs.md), seção 2). O push roda os dois CIs de novo e dispara `Publicação · espelho público`.

Vários PRs abertos: cada merge deixa os demais desatualizados (`strict`); use `gh pr update-branch <n>` e espere os checks. Os dois checks obrigatórios são **agregadores** (job `validate` de cada CI): reprovam em qualquer resultado diferente de `success` (falha, cancelado, ignorado), então um só check por módulo cobre os jobs internos. **Não os renomeie**: um check obrigatório com nome novo fica "Expected — Waiting" para sempre. Se renomear, atualize `apply-branch-protection.sh` e a proteção no mesmo PR.

## 3. CI · Frontend

Todo PR, sem filtro de caminhos (assim o check existe também em PRs só do backend). Node do `.nvmrc` (24).

| Job | O que faz | Falha típica |
|---|---|---|
| Front · tipos, lint e build | `npm ci`, `tsc`, Biome, `next build` com valores fictícios (`*.invalid`); confere `.next/BUILD_ID` = SHA do commit (`generateBuildId` em `next.config.ts`) | `use client` fora do topo; regressão do `generateBuildId` |
| Front · testes (America/Sao_Paulo e UTC) | Vitest nos dois fusos: o servidor roda em UTC, o negócio em São Paulo | Defeito de "um dia a mais/menos" |
| Front · dependências (npm audit) | `npm-audit-policy.py`: critical/high em produção reprovam; em desenvolvimento reprovam critical e high com correção sem major; moderate/low só informam; falha ao consultar o registro reprova | Dependência vulnerável |
| Front · segredos (Gitleaks) | `gitleaks-scan.sh range`: varre os commits do PR/push, binário fixado por SHA-256, valores redigidos | Segredo no diff |
| Front · SAST (Semgrep) | `semgrep-gate.py front`: achado não triado reprova | Padrão inseguro |
| Front · testes E2E (Playwright) | Fluxos reais no Chrome do runner contra o build de produção e um backend simulado (`e2e/mock-backend.mjs`); nenhum serviço real | Regressão de tela/fluxo, CSP, cookies |
| Front · testes dos scripts de CI e release | `test-sync-gate.sh`, `test-hooks.sh`, `test-release-governanca.py` (os demais testes de gate **não** rodam no CI: seção 8) | Script alterado sem teste |
| **Tipos, lint, testes e build** (agregador, obrigatório) | Exige todos os acima verdes | Qualquer um deles |

## 4. CI · Backend

Todo PR, sem filtro de caminhos. JDK 25 (Temurin); o `maven-enforcer-plugin` falha o build em outro JDK.

| Job | O que faz | Falha típica |
|---|---|---|
| Back · testes (America/Sao_Paulo e UTC) | `./mvnw verify -Dtest.tz=<fuso>`; testes de integração com **MySQL 9.7.4.1 real via Testcontainers** (a imagem de `BancoMysql.IMAGEM` é baixada em paralelo à compilação); JaCoCo só informa (sem mínimo), relatório como artefato de 7 dias | Teste; Docker indisponível; fuso |
| Back · formatação e SAST (Spotless, Semgrep, SpotBugs) | `semgrep-gate.py back`; `spotless:check`; SpotBugs com Find Security Bugs (perfil Maven `sast`); achado não triado reprova; relatório SpotBugs como artefato | Formatação; padrão inseguro |
| Back · imagem Docker | Constrói o `Dockerfile` de produção, confere usuário não root e `/app/app.jar` presente, **escaneia a imagem com o Trivy 0.77.0 (fixado por digest)** e imprime o SHA-256 do JAR no resumo do job. Política do scan: reprova HIGH/CRITICAL **com correção publicada** (`--ignore-unfixed`); as sem correção só aparecem no resumo; sem `.trivyignore` | Erro no Dockerfile antes do deploy; vulnerabilidade corrigível na base ou no JAR |
| **Backend (Spotless e testes)** (agregador, obrigatório) | Exige todos os acima verdes | Qualquer um deles |

O build do JAR é **reproduzível** (`project.build.outputTimestamp` no `pom.xml`): o mesmo commit gera o mesmo SHA-256 (provado no `release.yml` com dois builds na mesma execução; a imagem base `eclipse-temurin:25` não é fixada por digest, então um rebuild meses depois pode usar outro patch do JDK). Testes, Compose e CI usam `mysql:9.7.4.1` (a mesma linha 9.7 da produção; a tag da Railway é móvel, ver seção 9).

## 5. Segurança e exceções

| Controle | Onde bloqueia | Exceção (versionada, com motivo) |
|---|---|---|
| npm audit | PR e push | `.github/security/npm-audit-exceptions.json` (advisory, justificativa, impacto, condição de remoção, **vencimento**; vencida volta a reprovar) |
| Gitleaks | PR e push | `.gitleaksignore` (impressão digital exata de falso positivo confirmado) |
| Semgrep (front e back) | PR e push | `.github/security/semgrep-triage.json` (cada entrada exige status e motivo) |
| SpotBugs / Find Security Bugs | PR e push | `Codigo/Back/config/spotbugs/spotbugs-security-exclude.xml` (proibido excluir por pacote inteiro ou categoria) |
| OSV-Scanner (Maven com transitivas + `package-lock.json`) | Auditoria semanal (OSV) | `.github/security/osv-exceptions.json` (com vencimento) |

- **Auditoria semanal** (`auditoria-semanal.yml`, segunda 09:00 UTC, também `workflow_dispatch` e em PR que altere o workflow ou `osv-gate.py`): `osv-gate.py` classifica pelo maior CVSS (≥ 9 critical, ≥ 7 high, ≥ 4 medium); critical/high **reprovam** e abrem ou atualizam **uma issue**; medium/low só aparecem no resumo; advisory sem CVSS reprova. O `schedule` vale para o arquivo da branch padrão (`prod`). Tratar um achado = atualizar a dependência (PR do Dependabot) ou registrar exceção com motivo e vencimento.
- **Dependabot** (`dependabot.yml`): Maven (`/Codigo/Back`), npm (`/Codigo/Front`), Docker (`/Codigo/Back`, digests das imagens `eclipse-temurin`; major bloqueado), Docker Compose (`/Codigo/Back`, imagem `mysql`; major bloqueado) e GitHub Actions, semanal (segunda, 06:00 America/Sao_Paulo), PRs para a `prod`, *cooldown* de 5 dias no Maven, Docker, Compose e Actions e de **7 dias no npm** (14 para major no Maven e no npm), PRs agrupados (segurança, minor/patch). `spring-boot` major e `react`/`react-dom` major e minor são ignorados de propósito (upgrade manual), e o `pdfjs-dist` tem uma faixa vulnerável (`>= 5.6.83, < 6.2.108`) vetada. Alertas e atualizações de segurança do GitHub estão ativos.
- **Versões de ferramentas e quem as monitora.** Fonte única: SpotBugs e o plugin CycloneDX Maven vêm do Maven (versão do `pom.xml`/BOM do Spring Boot; os workflows não repetem o número); CycloneDX npm é `devDependency` exata do front (lockfile); Semgrep fica em `.github/requirements/semgrep.txt` (sem hashes por enquanto). **Sem monitoramento automático do Dependabot** (revisão periódica manual, todos com versão fixada e SHA-256/digest, exceto Semgrep): Trivy, OSV-Scanner, Gitleaks e Semgrep. **Limitação:** a imagem `mysql:9.7.4.1` também existe em `BancoMysql.IMAGEM` (testes) e no `docker pull` do `backend-ci.yml`; o Dependabot só enxerga o Compose, então uma PR dele exige atualizar essas duas cópias na mesma PR.
- **Secret scanning nativo** do GitHub está desligado (pago em repositório privado); por isso o Gitleaks. O repositório também não tem *code scanning* nativo (por isso Semgrep e SpotBugs).
- **Varredura completa do histórico** (Gitleaks) não é recorrente: `.github/scripts/gitleaks-scan.sh full`, ao trocar a versão do Gitleaks.

## 6. Publicação do repositório público

`Publicação · espelho público` roda quando o `CI · Frontend` ou o `CI · Backend` termina na `prod` (`workflow_run`, só `push` neste repositório) e publica **uma cópia sanitizada em um único commit** (sem histórico) no repositório público, com o secret `PUBLIC_REPO_TOKEN`.

- **Gate por SHA:** o job `verificar-ci` consulta os dois CIs do **mesmo** `head_sha`. Os dois `success`, a `prod` ainda apontando para esse SHA e a cópia ainda não nele → publica. Outro CI pendente → termina sem publicar (o término do outro dispara de novo). Falha, cancelamento, `skipped` ou ausência → erro. `prod` já adiante → commit obsoleto, não publica.
- **Concorrência:** `concurrency: publish-portfolio` (fila, sem cancelar). Se os dois CIs terminam quase juntos, as duas verificações aprovam, mas a segunda confere, **dentro da fila**, se a cópia pública já está no commit (`Portfolio snapshot from <sha7>`) e pula. Se a consulta ao repositório público falhar, publica (o seguro é publicar de novo).
- **Recuperação:** `gh workflow run sync-to-public.yml --ref prod -f republicar=true` (verifica o commit atual e ignora a conferência de "já publicado").
- Testes do gate: `.github/scripts/test-sync-gate.sh`.
- **Consequência: a publicação é o gatilho do deploy do back.** Na Railway, o serviço de produção acompanha a branch `main` do repositório público e implanta cada novo commit (verificado em 30/12/2026, ~5 min depois do merge). Portanto **todo merge na `prod` com os dois CIs verdes vai para produção**; o release `vX.Y.Z` é só registro (seção 7). Rollback: `git revert -m 1 <merge>` na `prod` (o espelho republica) ou restaurar o deployment anterior no painel da Railway.

## 7. Release · baseline

A política (versão, tag, aprovação) está em [`gcs.md`](gcs.md), seção 4. Mecânica do `release.yml` (`workflow_dispatch` na `prod`; em PR que altere o workflow ou o Dockerfile roda sempre como simulação, com versão sintética `0.0.0-pr.N`):

```bash
gh workflow run release.yml --ref prod -f versao=X.Y.Z -f dry_run=true     # simulação (padrão)
gh workflow run release.yml --ref prod -f versao=X.Y.Z -f dry_run=false    # real: só com autorização do responsável
```

| Job | O que faz |
|---|---|
| `validar` | SemVer válido (`release-governanca.py`); versão maior que a maior tag `vX.Y.Z`; tag inédita; commit = ponta da `prod`; `CI · Frontend` e `CI · Backend` verdes **do mesmo commit**. Em simulação, a violação vira aviso |
| `empacotar` | Constrói o Dockerfile de produção **duas vezes sem cache** e exige JARs idênticos (SHA-256); gera os SBOMs CycloneDX (`sbom-backend.cdx.json`, `sbom-frontend.cdx.json`); monta as notas: PRs integrados na `prod` desde o commit da baseline anterior (por **data de merge**, via `gh pr list`) + proveniência (tag, commit, execução, SHA-256 do JAR). Exige ao menos um PR |
| `publicar` | Só com `dry_run=false`, na `prod`, por `workflow_dispatch`; ambiente `release` (restrito à `prod`, sem revisores): cria a tag no commit validado (`--target <sha>`) e o Release com as notas e os dois SBOMs. Único job com `contents: write`; não executa código do repositório |

O release **não anexa o JAR**: ele prova que o commit é reconstruível. Em simulação o artefato `release-<tag>` pesa ≈ 140 KB (retenção de 30 dias). A lista de PRs usa data de merge porque as tags antigas estão em histórico órfão e a geração nativa de notas do GitHub trunca (72 de 135 PRs no teste). Falha ou resposta inesperada da API do GitHub bloqueia o release real e vira aviso na simulação.

## 8. Investigar e recuperar

```bash
gh run list --branch prod --limit 5                  # execuções recentes
gh pr checks <n>                                     # checks de um PR
gh run view <id> --log-failed                        # só os passos que falharam
gh run rerun <id> --failed                           # repete só o que falhou
gh run list --workflow auditoria-semanal.yml --event schedule   # execuções agendadas da auditoria
bash .github/scripts/test-sync-gate.sh && bash .github/scripts/test-hooks.sh   # testes dos gates (local; os dois rodam também no CI)
bash .github/scripts/test-npm-audit-policy.sh      # só local: usa a rede. Idem test-semgrep-gate.sh (exige `semgrep`) e test-gitleaks.sh (exige o binário)
.github/scripts/apply-branch-protection.sh          # dry-run da proteção (--apply aplica; exige administrador)
```

| Sintoma | Causa provável | Ação |
|---|---|---|
| `Back · testes` falha só no CI | Fuso (UTC × São Paulo) ou versão do MySQL diferente da de produção (9.7) | Reproduzir com o fuso do job (`CONTRIBUTING.md`, seção 8) |
| Teste do back intermitente | Issue #533 (`AdminBootstrapPasswordTest.falhasNaoVazam`) | Reexecutar; não desativar teste |
| Gitleaks reprova | Segredo real ou falso positivo | Real: **revogar e rotacionar**. Falso positivo confirmado: impressão digital em `.gitleaksignore` |
| SAST reprova | Achado novo | Corrigir; só triar com justificativa |
| npm audit reprova | Vulnerabilidade com correção | Atualizar a dependência (Dependabot) |
| `Back · imagem Docker` reprova | Dockerfile, JDK, Maven Wrapper **ou Trivy (CVE HIGH/CRITICAL corrigível)** | `docker build Codigo/Back` local; atualizar o digest da base ou o pacote indicado (o banco do Trivy muda todo dia) |
| Check obrigatório "Expected — Waiting" | Nome do check mudou | Voltar o nome (seção 2) |
| `Publicação · espelho público` não publica | CI pendente, reprovado ou commit obsoleto | Esperar, ou `republicar=true` (seção 6) |
| `release` falha em `validar` | Versão ≤ última tag, tag existe, commit não é a ponta da `prod`, CI do commit não verde | A mensagem do passo diz qual |
| `release` falha em "Reprodutibilidade do JAR" | JAR diferente entre dois builds | Conferir `project.build.outputTimestamp` e a imagem base |
| Runner descontinuado | Rótulo `ubuntu-26.04` | Trocar `runs-on` nos workflows e revalidar |

Os três testes "só local" validam os gates de npm audit, Semgrep e Gitleaks com fixtures vulneráveis fictícias; rode-os ao alterar o gate correspondente (em PR o próprio gate roda, mas uma regressão no gate só seria notada pelo teste). Recuperação de mudança e de ambiente (revert, rollback, cópia pública): [`gcs.md`](gcs.md), seção 6.

## 9. Dependências externas e limitações

- **Railway (back):** a cadeia de deploy está descrita na seção 6 (espelho público → deploy automático do serviço de produção). Os serviços antigos da Railway seguiam um repositório anterior, hoje bloqueado pelo GitHub, e estão sem deploy; **não há backend de HML em execução**. O que o repositório **não** prova e só os painéis confirmam: variáveis de cada ambiente, a opção "Wait for CI" da Railway e a tag do MySQL (abaixo).
- **Vercel (front):** o repositório **não prova** qual branch ou commit está em produção nem se há deploy automático (nenhum workflow faz deploy do front). O plano Hobby não tem *Deployment Checks*.
- **GitHub, plano Team** (repositório privado): sem revisor obrigatório de ambiente, sem *code scanning* e sem *secret scanning* nativos; `GITHUB_TOKEN` padrão somente leitura.
- **Secrets do repositório:** `PUBLIC_REPO_TOKEN` (publicação). `API_BASE_URL` e `API_TOKEN` existem mas **nenhum workflow nem script os lê** (resíduo; o `API_TOKEN` do back é variável da Railway, outra coisa). Excluí-los é decisão administrativa.
- **Ambientes do GitHub:** `release` (restrito à `prod`), `copilot` e o criado pela Railway.
- **Rede no build:** `next/font/google` baixa fontes do Google Fonts; o Maven e o Docker baixam dependências e imagens.
- **MySQL:** testes, Compose e CI em `mysql:9.7.4.1` (fixa). Produção em 9.7, com a imagem `mysql:9` da Railway (**tag móvel**; fixá-la é pendência). O Flyway 12.11 registra o aviso `MySQL 9.7 is newer than the version Flyway has been verified with (9.4)`: é só aviso e já ocorre em produção.
- **Banco e migrações:** a V40 está aplicada em produção (41 migrações, verificado nos logs de 30–31/12/2026). `prod` e `hml` usam `ddl-auto=validate` (o schema só muda por migração) e `prod` tem `baseline-on-migrate=false`; só o perfil `local` usa `update`. As migrações **sozinhas não constroem um banco vazio** (a V23 altera uma tabela que elas não criam): o caminho suportado é carregar o dump `Codigo/Back/src/test/resources/schema/schema-producao-2026-12-15.sql` e aplicar o restante com baseline 27 (README, seção de banco; coberto por `EmptyDatabaseBootstrapMysqlTest`). Pendências: TLS `VERIFY_CA` no JDBC de produção e validar o schema de HML antes de recriar o ambiente.
- **Agendamento da auditoria:** execução em PR e manual prova o OSV, mas só uma execução `schedule` prova o gatilho agendado (conferir com o comando da seção 8).
- **Teste intermitente** #533 aberto; **Windows** (`mvnw.cmd`) nunca exercitado.
- **Controles que o plano e a equipe não permitem impor** (aprovação independente, bypass de tags): [`gcs.md`](gcs.md), seção 7.
