# Etapa 2 — Segurança e métricas do CI/CD: implementação

> Data: 2026-12-24 · Referência: `docs/auditoria-ci-cd.md` (CI-004, CI-012, F1.7, F2.2, F2.5, seção 14) e
> `docs/implementacao-etapa-1-confiabilidade-ci-cd.md`.
> **Estado (atualizado em 2026-12-24, 2º fechamento): IMPLEMENTADA, MERGEADA (#522, #531, #523) E VALIDADA EM EXECUÇÕES
> REAIS. AINDA NÃO CONCLUÍDA.** Faltam apenas o que **só pode ser observado em 2026-12-28** (1ª execução agendada da
> auditoria e 1ª rodada semanal de *version updates* do Dependabot) e o que **depende de acesso do responsável aos painéis**
> dos provedores (confirmar a revogação das credenciais antigas). A seção 17 traz as evidências; as seções 14 a 16 trazem o
> estado de cada pendência. Este documento não declara como feito o que só foi configurado.
> **Atenção à publicação:** `sync-to-public.yml` copia `docs/` para o repositório público. Por isso este texto traz
> contagens e categorias, **não** pacotes vulneráveis, trechos de código sensíveis nem valores de credenciais.

Convenções: **[TESTADO]** executei de verdade (local ou no GitHub Actions, dito em cada caso) · **[ESTÁTICO]** só
revisei a configuração · **[PENDENTE]** depende de merge, permissão ou decisão · **[NÃO APLICÁVEL]** não se aplica ao
projeto.

---

## 1. Objetivo da etapa

Dar ao CI/CD (a) uma camada de segurança da cadeia de dependências, de detecção de segredos e de análise estática, **sem
custo adicional**, e (b) uma base de métricas medidas (não estimadas) para decidir a Etapa 3 com dados. A Etapa 1 foi
preservada (seção 3.4).

## 2. Estado inicial encontrado

| Item | Situação encontrada (lida por mim) |
|---|---|
| Dependabot | Inexistente (`.github/dependabot.yml` ausente). Alertas e *security updates* do repositório **desabilitados** (API: `security_and_analysis`). |
| Scanner de segredos | Nenhum. *Secret scanning* do GitHub desabilitado. |
| CodeQL / SAST | Nenhum. **Code Security (GitHub Advanced Security) desabilitado** e, em repositório privado, é recurso **pago**; a API de *code scanning* responde 403. |
| `npm audit` | Job `audit` do `frontend-ci.yml`: `npm audit` cru, **qualquer severidade**, depois de `setup-node` + `npm ci` (12 s desnecessários). Já derrubou a `prod` uma vez (CI-012). |
| Backend | **Nenhuma** análise de dependências, segredos ou SAST. |
| Cache | npm (`setup-node`) e Maven (`setup-java`) com chave por lockfile/`pom.xml`; nada de cache de build. |
| Resultados de teste | Back: Surefire e JaCoCo como artefato. Front: nada em sucesso (Vitest e Playwright só com `list`). |
| Métricas | Nenhuma coleta. Só medições pontuais da auditoria. |
| Permissões | `contents: read` nos CIs; padrão do repositório `read` (Etapa 1). |
| Estrutura | 1 `pom.xml` (sem módulos), 1 `package.json` + lockfile, 3 workflows. Repositório **privado**, plano *Team*. |
| Branch padrão | `master`, **defasada** em relação à `prod` e sem os CIs (consequência para `schedule` e Dependabot, seção 14). |

## 3. Decisões de projeto

### 3.1 CodeQL: não usado; substituído por SAST gratuito (decisão pedida: sem licença paga)

CodeQL só publica alertas em repositório privado com **GitHub Code Security** (pago) e seus termos restringem o uso em
privado sem essa licença; rodá-lo "por fora" violaria os termos e ainda não daria aba *Code scanning*. Alternativas
avaliadas:

| Opção | Custo | Cobre | Veredito |
|---|---|---|---|
| CodeQL + Code Security | **Pago** | Java, TS, fluxo de dados profundo | Descartado (restrição do projeto) |
| CodeQL CLI sem licença, só SARIF | Grátis, mas fora dos termos em repo privado | idem | **Descartado** (risco jurídico, sem UI) |
| **Semgrep CE** (binário/PyPI, regras públicas `p/*`) | **Grátis**, sem login | Java **e** TS/JS/React/Next, OWASP Top 10 | **Adotado** (front e back) |
| **SpotBugs + Find Security Bugs** (Maven) | **Grátis** (LGPL) | Java: injeções, desserialização, path traversal, CSRF, criptografia, em bytecode | **Adotado** (back) |
| OWASP Dependency-Check | Grátis, lento, exige chave NVD | SCA | Descartado (o OSV-Scanner cobre SCA melhor e sem chave) |
| Regras de segurança do Biome | Grátis | só JS/TS, poucas regras | Complemento possível; não alterado nesta etapa |
| CodeQL no repositório **público** de portfólio | Grátis | só a cópia sanitizada | Não implementado (não protege a fonte da verdade) |

**Limites reais da troca (sem maquiagem):** (1) o Semgrep CE faz análise de fluxo de dados limitada ao
**arquivo/função**; o CodeQL segue o fluxo entre arquivos, então **acha menos** em injeções que atravessam camadas;
(2) não há aba *Code scanning* nem histórico de alertas no GitHub: os resultados vão ao **resumo do job** e a artefatos;
(3) as regras `p/*` vêm do registro público e **mudam** (versão do binário fixada, regras não); (4) medi na prática: as
regras TypeScript gratuitas acusam `child_process` com entrada externa e `dangerouslySetInnerHTML`, mas **não** acusaram
`eval`, `new Function`, `innerHTML` nem `md5` num fixture de teste. A cobertura do **front** é, portanto,
**mais fraca** que a do back. Mitigação existente: Biome e a CSP já testadas em e2e; ação recomendada na seção 15.

### 3.2 Por que Gitleaks e SAST ficam DENTRO dos CIs existentes

Os checks obrigatórios (Etapa 1) são só os dois agregadores `validate`. Um workflow novo seria um check **não
obrigatório** (não bloqueia merge) e mudar isso exigiria alterar as regras de branch, o que a etapa proíbe. Por isso
`segredos`, `sast` (front) e `sast` (back) são **jobs dos CIs existentes, adicionados ao `needs` dos agregadores**. Os nomes
`Tipos, lint, testes e build` e `Backend (Spotless e testes)` não mudaram; a barreira de merge e o gate de publicação
(que olha a conclusão do run) passam a cobrir segurança sem tocar em branch ou em `sync-to-public.yml`.

### 3.3 Por que as métricas são um job `metricas` no próprio CI (e não `workflow_run`)

Mesmo motivo da Etapa 1: `workflow_run` e `schedule` executam o arquivo da **branch padrão** (`master`, defasada). O job
`metricas` roda no mesmo run, **fora** dos agregadores, e o coletor nunca falha o job (lacuna vira `::warning::` e
entra em `limitacoes` no JSON). Custo: o run termina ~15 s depois (o gate de publicação espera o run inteiro).

### 3.4 O que da Etapa 1 foi preservado **[TESTADO]**

Nomes dos checks obrigatórios inalterados e verdes no PR #522; regras de branch, `sync-to-public.yml`, concorrência,
permissões (`contents: read`; `actions: read` só no job `metricas`) e a matriz de fusos intactos;
`.github/scripts/test-sync-gate.sh` (20 cenários do gate) continua **passando**. Nenhum teste removido, nenhum retry,
nenhum `continue-on-error`.

---

## 4. Arquivos criados ou modificados

| Arquivo | O que mudou | Problema que resolve |
|---|---|---|
| `.github/dependabot.yml` (novo) | maven, npm, github-actions (seção 5) | CI-004 (nada monitorava dependências) |
| `.github/scripts/gitleaks-scan.sh` (novo) | baixa Gitleaks **8.30.1 com SHA-256 fixado**; modos `range`/`full`; log redigido | detecção de segredos |
| `.gitleaksignore` (novo) | 4 impressões digitais **exatas** de falsos positivos | evitar exclusão ampla |
| `.github/scripts/semgrep-gate.py`, `.github/security/semgrep-triage.json` (novos) | gate do Semgrep + triagem justificada (6 itens) | SAST sem CodeQL |
| `Codigo/Back/pom.xml` (perfil `sast`), `spotbugs-security-{include,exclude,none}.xml` (novos) | SpotBugs + Find Security Bugs **opt-in** (`-Psast`); fora do build padrão | SAST Java |
| `.github/scripts/npm-audit-policy.py`, `.github/security/npm-audit-exceptions.json` (novos) | política por severidade/escopo, exceções com expiração | CI-012 |
| `.github/scripts/osv-gate.py`, `.github/security/osv-exceptions.json` (novos) | política do OSV (Maven) | SCA do back |
| `.github/scripts/actions-outdated.py`, `ci-history.py` (novos) | versões das Actions; histórico p50/p90 | rotina semanal, métricas |
| `.github/scripts/ci-metrics.py` (novo) | coletor por execução | métricas |
| `.github/scripts/test-*.{sh,py}` (novos, 4) | testes dos gates e do coletor | validação |
| `.github/workflows/frontend-ci.yml` | jobs `segredos` e `sast`; `audit` usa a política e **sem `npm ci`**; relatórios JUnit; `validate` agrega os novos; job `metricas` | seções 6-9 |
| `.github/workflows/backend-ci.yml` | job `sast` (Semgrep + SpotBugs); `validate` agrega; job `metricas` | seções 7, 9 |
| `.github/workflows/auditoria-semanal.yml` (novo) | rotina semanal (seção 9) | seção 6 do pedido |
| `Codigo/Front/.gitignore` | ignora `/reports/` | relatórios JUnit locais |

Não alterado: `sync-to-public.yml`, regras de branch, `apply-branch-protection.sh`, testes, caches, matriz de fusos.

---

## 5. Dependabot

**Como funciona.** Semanal (segunda 06:00 São Paulo), PRs com `target-branch: prod`, prefixos `chore(deps/back)`,
`chore(deps/front)`, `chore(deps-dev/front)`, `chore(deps/ci)`. Limites de PRs abertos: 5 (maven), 5 (npm), 3 (actions).
`cooldown` de 5 dias (14 para major) contra pacote publicado e retirado em seguida (não atrasa correção de segurança).

| Ecossistema | Diretório | Agrupamento |
|---|---|---|
| Maven | `/Codigo/Back` (único `pom.xml`, sem módulos) | `spring-boot` (minor/patch); demais minor/patch; **major nunca agrupado**; major do Spring Boot ignorado (decisão de arquitetura) |
| npm | `/Codigo/Front` | produção e desenvolvimento minor/patch em grupos separados; `react`/`react-dom` major e minor ignorados (fixados por arquitetura) |
| github-actions | `/` (cobre `.github/workflows`) | minor/patch agrupados |
| Segurança | Maven e npm | grupos `seguranca-*` (`applies-to: security-updates`), usados quando os *security updates* forem habilitados |

**Tratamento dos PRs:** passam pelos **mesmos checks obrigatórios**; sem auto-merge; major = revisão individual;
atualização de Action: ler o *changelog* (as quatro em uso estão **2 a 3 majors atrás**, seção 9).

Validação: **[TESTADO]** o arquivo valida contra o schema oficial do Dependabot (SchemaStore) e os diretórios/ecossistemas
batem com a estrutura real (`pom.xml`, `package-lock.json`, `.github/workflows`). O Dependabot só lê o
arquivo da **branch padrão**: ela era a `master` (defasada) e foi **trocada para `prod`** em 2026-12-24 (seção 17).
**[TESTADO no GitHub Actions]** após a troca os `Dependabot Updates` rodaram com sucesso e abriram o PR #523 contra a
`prod` (seção 17).

## 6. Gitleaks

**Integração.** Job `segredos` (`frontend-ci.yml`, repositório inteiro). PR: só os commits do PR (`base..head`); push: só
os do push (`before..sha`); execução manual ou base ausente: histórico inteiro. Varredura **semanal do histórico
completo** em `auditoria-semanal.yml`. Binário fixado (versão + SHA-256), `contents: read`, log com valores **redigidos**.
Sem a action oficial (exige licença paga para organizações). Reprova por padrão, sem `continue-on-error`.

**Falsos positivos.** Só por **impressão digital exata** (`commit:arquivo:regra:linha`) em `.gitleaksignore`, nunca por
caminho. Os 4 itens (JWT "canário" de teste, exemplo de chave em documentação e duas chaves de teste sintéticas) foram
abertos um a um e confirmados fictícios.

**Resultado no histórico completo [TESTADO, repositório real]:** 9 achados; 4 falsos positivos (acima) e **5 exposições
reais**: uma chave de API de serviço de clima e um arquivo de credenciais OAuth de cliente do Google, ambos de 2025,
versões antigas de arquivos de configuração e um JSON hoje removido. **Nenhum está no código atual; todos estão no
histórico do repositório privado.** A cópia pública é um commit único sem histórico, então a exposição fica restrita a
quem lê o repositório privado (organização grande). Eles **não** foram colocados na allowlist: a varredura semanal
continua reprovando até a rotação.

**Se um segredo for exposto (procedimento):** (1) **revogar/rotacionar a credencial no provedor imediatamente**; remover o
valor do arquivo **não** neutraliza uma credencial já exposta, ela continua no histórico; (2) verificar logs de uso do
provedor no período; (3) trocar o valor nos painéis (Railway/Vercel); (4) só então, se for falso positivo ou
credencial já morta, registrar a impressão digital em `.gitleaksignore` com data e motivo; (5) reescrever histórico é
opcional e secundário à rotação.

Validação: **[TESTADO]** `test-gitleaks.sh`, 10 cenários com fixtures sintéticas montadas em tempo de execução (limpo
passa; AWS e token fictícios reprovam; **valor não vaza no log nem no relatório**; segredo fora do intervalo não reprova o
PR mas reprova o histórico; remover o arquivo não neutraliza; allowlist exata libera só aquele achado e o mesmo valor em
outro arquivo continua reprovando; base zerada varre tudo). **Teste do teste:** com um scanner "sempre verde" 5
cenários falham, como deveriam. **[TESTADO no GitHub Actions]** job `Segredos (Gitleaks)` verde no PR #522 (8-12 s).

## 7. SAST (substitui o CodeQL)

**Job `SAST front (Semgrep)`** (~30 s) e **`SAST back (Semgrep e SpotBugs)`** (110-137 s, em paralelo à matriz de testes de
234-308 s; **fora do caminho crítico**). Pacotes de regras: front `p/typescript p/react p/nextjs p/javascript
p/owasp-top-ten p/security-audit`; back `p/java p/owasp-top-ten p/security-audit` + Find Security Bugs. Regras **não
desabilitadas** para passar; erro do Semgrep (regra não baixada) **reprova** em vez de passar cego.

**Política de alertas.** Todo achado reprova o job, **exceto** os triados com `status` + `motivo`:

| Classe | Tratamento |
|---|---|
| Vulnerabilidade confirmada | Corrigir no PR; nunca triar |
| Alta severidade (Semgrep `ERROR`, SpotBugs prioridade alta) | Corrigir; só triar com justificativa técnica revisada |
| Moderada/baixa | Corrigir ou triar com motivo; **todo achado novo reprova** (catraca: o passivo existente não cresce) |
| Falso positivo | `falso-positivo` + motivo (Semgrep: chave = regra + arquivo + hash do trecho; SpotBugs: padrão + classe) |
| Risco aceito | `risco-aceito` + condição de remoção |
| A investigar | `pendente-de-investigacao`: dívida declarada, listada no relatório semanal **sem** a triagem |

**Resultado no código atual [TESTADO]:**

| Ferramenta | Achados | Classificação |
|---|---|---|
| Semgrep back | 5 | 1 falso positivo (TLS fixado em 1.2/1.3 logo abaixo), 3 falsos positivos (conversão hex correta, zero reposto), 1 risco aceito (desserialização Java de blobs gravados pelo próprio serviço) |
| Semgrep front | 1 | falso positivo (servidor simulado de e2e, nunca implantado) |
| SpotBugs/FSB back | 41 (2 prioridade alta + 39 média) | 10 falsos positivos (inclui os 3 de hex, SQL só com constantes e `?`, regex linear, redirecionamento para URL de configuração, comparação de hash de payload), 2 riscos aceitos (CSRF desabilitado, compensado pela checagem de `Origin` com cookie `SameSite=None`; desserialização), **29 pendentes de investigação** (16 injeção de CRLF em logs, 13 path traversal em geração de arquivos/CSV/backup) |

**Atualização (fechamento, seção 17):** os 29 pendentes foram investigados um a um: **12 corrigidos no código** (sanitização
de CR/LF em logs) e **17 falsos positivos justificados** (4 de CRLF que só logam ids/inteiros e 13 de path traversal sem
entrada externa). **Pendentes: 0.**

Validação: **[TESTADO]** `test-semgrep-gate.sh`, 8 cenários com o Semgrep real (limpo passa; injeção de comando/SQL em Java
reprova; `child_process` e `dangerouslySetInnerHTML` reprovam; triagem exata libera só os triados; outro `exec` em outro
ponto reprova; triagem sem motivo é rejeitada; regra inexistente reprova). SpotBugs: **[TESTADO]** limpo passa (rc 0);
com injeção de SQL e de comando num arquivo temporário (removido) reprova (rc 1) e lista os achados. **[TESTADO no
GitHub Actions]** ambos os jobs verdes no PR #522. **[NÃO APLICÁVEL]** publicação no GitHub Code Scanning e check do CodeQL.

## 8. Política do `npm audit`

Investigação: o comando era `npm audit` sem opções (qualquer severidade, produção + dev), após `npm ci`. Hoje a árvore
tem **0** vulnerabilidades. Houve falhas de CI por `npm audit` (run `51181832830`, e o e2e/`audit` de 22/12).

| Escopo | critical | high | moderate | low |
|---|---|---|---|---|
| Produção (`--omit=dev`) | **reprova** | **reprova** | informa | informa |
| Só desenvolvimento | **reprova** | reprova **se há correção sem major**; senão informa | informa | informa |

* **Sem correção disponível:** critical/high de produção **continua reprovando**; a saída é uma exceção em
  `.github/security/npm-audit-exceptions.json` (advisory exato, justificativa, impacto, condição de remoção e **data de
  expiração**; vencida volta a reprovar). Sem exceções hoje.
* moderate/low nunca bloqueiam, mas aparecem no resumo do job e na auditoria semanal.
* Falha ao consultar o registro **reprova** (nunca aprova cego).
* **Redução de bloqueio, justificada:** antes qualquer severidade bloqueava (inclusive moderate/low e ferramentas só de
  desenvolvimento). Dev/moderate/low não chegam ao bundle nem ao servidor e o CI não tem segredos; o que for grave
  (critical sempre; high de produção ou com correção simples) continua barrando. Nada é silenciado: tudo vai ao resumo.
* `npm ci` removido do job: o `npm audit` lê só `package.json` + lockfile (comprovado, CI-012).

Validação: **[TESTADO]** `test-npm-audit-policy.sh`, 18 cenários: **ao vivo** (projetos-fixture com `lodash` vulnerável em
produção e `minimist` crítico em dev, contra o registro real; projeto limpo; sem lockfile ⇒ erro rc 2) e sintéticos para
todas as combinações severidade × escopo × correção, exceção válida/vencida/de outro advisory/sem justificativa.
**[TESTADO no GitHub Actions]** job `Auditoria de dependências (npm audit)` verde sem `npm ci` (9-11 s; antes ~25 s).

## 9. Auditoria recorrente de dependências

`auditoria-semanal.yml` (segunda 09:00 UTC; `workflow_dispatch`; e `pull_request` restrito aos seus próprios arquivos, só
para validá-lo). **Não atualiza nada**: mede e sinaliza; a correção vem dos PRs do Dependabot.

| Job | O que faz | Bloqueia? |
|---|---|---|
| Dependências npm | política completa + pacotes desatualizados | segue a política (seção 8) |
| Dependências Maven (OSV-Scanner 2.8.1, SHA fixado) | vulnerabilidades do `pom.xml` **com transitivas** | **critical/high** (CVSS ≥ 7) reprovam; exceções em `osv-exceptions.json` (expiração) |
| GitHub Actions | versão usada × última release; se está fixada por SHA | informativo |
| Segredos (histórico completo) | Gitleaks `full` | reprova enquanto houver credencial real não rotacionada |
| SAST back sem triagem | SpotBugs sem filtro, com o status de cada achado | informativo (a barreira é o `sast` do CI) |
| Histórico de métricas | p50/p90/falhas/cancelamentos (seções 10 e 12) | não |
| Sinalizar | abre/atualiza **uma** issue quando algum job reprova | n/a |

**Resultado real [TESTADO no GitHub Actions, PR #522]:** o job Maven **reprovou como deveria**: **53 advisories
distintos nas dependências do backend: 12 critical, 16 high e 25 medium** (CVSS máximo do advisory; inclui
transitivas do Spring/Tomcat/Netty/Jackson e outras). **O backend nunca havia sido varrido.** Atenção: é presença de versão
vulnerável, **não prova de explorabilidade** (não avaliei alcançabilidade). O job de segredos reprovou pelas 5 exposições
(seção 6). Os demais ficaram verdes e informam: `npm` 0 vulnerabilidades e **19 pacotes desatualizados**; as **4 Actions
em uso estão 2 a 3 majors atrás** e **nenhuma está fixada por SHA**.

Frequência semanal: o OSV leva ~1,5-2 min e o resto é curto; diário seria ruído sem ganho.

## 10. Instrumentação de métricas

**Fontes (nada estimado):**

| Dado | Fonte | Observação |
|---|---|---|
| Duração do run, dos jobs e dos passos | API do Actions (`runs/{id}/jobs`) | instalação de dependências, build, tipos, lint, testes, Playwright, `npm audit`, Maven `verify`, Spotless, Gitleaks, Semgrep, SpotBugs, via **nome do passo** |
| Fila (criado → iniciado) | API | por job |
| Testes (executados/aprovados/falhos/ignorados) | **relatórios JUnit dos próprios frameworks**: Surefire (já existia), Vitest e Playwright (reporter `junit` **acrescentado** à linha de comando, mesmos testes) | conta **casos**, não arquivos |
| Cache (hit/miss, taxa, tamanho, tempo de restauração) | **texto real do log** de `setup-node`/`setup-java` (`Cache hit for`, `Cache not found`, `maven cache is not found`, `Cache Size`, `Cache restored`, `Cache saved`) | restauração = diferença entre carimbos do log; tempo de salvamento = duração do passo `Post Configurar *` |
| Falhas | job/passo que falhou, classificado **pelo nome do passo** | `teste`, `build`, `tipos`, `formatacao-lint`, `analise-de-seguranca`, `instalacao-de-dependencias`, `preparacao-do-ambiente`, `cancelado`, `nao-classificado`. **Nunca** "infraestrutura" por palpite |
| Resultado geral | `needs` do próprio run | `sucesso` / `falha` / `cancelado` (cancelado **não** vira falha) |

**Armazenamento e consulta.** (a) **Resumo do job** (`GITHUB_STEP_SUMMARY`) em cada run; (b) artefato
`ci-metrics-frontend`/`ci-metrics-backend` (JSON, **90 dias**) com workflow, run, tentativa, evento, branch, SHA,
resultado, jobs, passos, cache, testes, falhas e `limitacoes`; (c) histórico agregado por `ci-history.py` (p50, p90, média,
mín., máx., variação CV, contagem de sucesso/falha/cancelado), **separado por workflow, evento e job**, calculado só sobre
execuções **bem-sucedidas e de 1ª tentativa** para tempo (as demais entram nas contagens). Sem banco, sem infraestrutura
externa. Dados sensíveis: nenhum (só nomes de jobs/passos, tempos e contagens).

**Limitações assumidas:** (1) execuções **canceladas** costumam não rodar o job `metricas`; elas aparecem no histórico
(API) e não como artefato por execução; (2) duração do run = fim do último job de validação (não inclui o `metricas`);
(3) o nome de alguns jobs mudou ao longo da história (`Backend (Spotless e testes)` era um job de testes antes de virar o
agregador; `publish` virou `Publicar no repositório público`), então linhas antigas e novas com o mesmo nome **se
misturam** na janela histórica; (4) a retenção de artefatos é de 90 dias; (5) a classificação por nome de passo
depende de os nomes dos passos não mudarem **e diz onde a falha apareceu, não a causa raiz** (caso real: 403 do Maven
Central classificado como `formatacao-lint`, seção 12); (6) o coletor não mede o tempo do contêiner MySQL/Testcontainers por
classe (isso exigiria instrumentar os testes e é escopo da Etapa 3); a duração do `Maven verify` e os tempos por
classe de teste do Surefire (`time` no XML) são o que existe.

## 11. Resultados dos testes

| Recurso | Teste | Resultado |
|---|---|---|
| Dependabot | schema oficial | **[TESTADO]** válido |
| Gitleaks | `test-gitleaks.sh` (+ teste do teste) | **[TESTADO]** 10/10; 5/10 falham com scanner sempre-verde |
| Semgrep | `test-semgrep-gate.sh` (Semgrep real) | **[TESTADO]** 8/8 |
| SpotBugs/FSB | Java 25, código limpo e injeção temporária | **[TESTADO]** rc 0 / rc 1 |
| npm audit | `test-npm-audit-policy.sh` | **[TESTADO]** 18/18 (inclui registro real) |
| OSV | gate com JSON real, baixo, vazio, ilegível | **[TESTADO]** reprova/aprova/aprova/erro; execução real no Actions |
| Coletor de métricas | `test-ci-metrics.py` + execuções contra runs reais + Actions | **[TESTADO]** 8 testes unitários; contagens batem (abaixo) |
| Workflows | `actionlint` + `shellcheck` | **[TESTADO]** limpo nos arquivos desta etapa* |
| Etapa 1 | `test-sync-gate.sh` | **[TESTADO]** todos os cenários passam |
| Build padrão do back | `spotless:check`, `test-compile` | **[TESTADO]** inalterados (perfil `sast` inativo por padrão) |

\* O `actionlint`+`shellcheck` aponta 2 avisos em `sync-to-public.yml` (Etapa 1: SC2337 e SC2016, estilo). **Não alterei** esse arquivo.

**Contagem de testes comparada com os relatórios originais:** Vitest 912 (local e no Actions, ambos os fusos); Playwright
111 (local e no Actions); Surefire 1089 executados + 3 ignorados = **1092**, igual ao da auditoria. **[TESTADO]**

## 12. Evidências de execuções reais (GitHub Actions)

PR **#522** (rascunho), runs `51675203456` (Frontend CI), `51675203466` (Backend CI), `51674241140` (Auditoria semanal):

* Checks obrigatórios **verdes**: `Tipos, lint, testes e build` (3 s) e `Backend (Spotless e testes)` (4 s).
* `Segredos (Gitleaks)` 8-12 s; `SAST front (Semgrep)` 30 s; `SAST back (Semgrep e SpotBugs)` 110-137 s (Semgrep ~16 s, SpotBugs 70-97 s).
* `Auditoria de dependências (npm audit)` 9-11 s.
* **Um defeito meu foi pego pelo próprio PR:** o 1º push publicava o relatório do Vitest com nome `…-America/Sao_Paulo`
  (barra é inválida em artefato) e, por estar com `if: always()`, **derrubou o job de testes e o check obrigatório** com
  os 912 testes verdes. Corrigido (`frontend-vitest-junit-sao-paulo`) e revalidado. Lição registrada: passo auxiliar
  com `always()` também pode reprovar o job.
* **Métricas reais (Backend, run `51675203466`):** total 328 s; `Testes (UTC)` 308 s e `Testes (America/Sao_Paulo)` 234 s
  (Maven `verify` 276 s e 209 s; Spotless 15 s e 9 s); cache Maven **3 hits / 0 misses**, restauração 2,1-3,2 s;
  testes 1089 + 3 ignorados em cada fuso. **Frontend, run `51675203456`:** total 259 s; Playwright 243 s (Chrome 34 s,
  testes 180 s); `npm ci` 13-15 s; Vitest 68 s; cache npm **4 hits / 0 misses**, restauração 2,0-5,4 s; 912 + 912 + 111 testes.
  Na primeira execução (com `pom.xml` alterado) o Maven foi **miss** (`maven cache is not found`): isso expôs uma variação
  do texto do log, tratada e coberta por teste.
* **Falha real dentro do Actions [TESTADO]:** num push posterior (só documentação, mesmo `pom.xml`), `Testes (UTC)` do back
  falhou no passo `Spotless (formatação)` porque o **Maven Central respondeu 403 aos metadados de plugin** naquele runner
  (o job irmão, no mesmo commit, passou). O coletor registrou a falha (`resultado: falha`, job e passo corretos) e a
  classificou pelo nome do passo como `formatacao-lint`, **embora a causa raiz fosse de rede**: é exatamente a limitação da
  classificação por passo (seção 13). O agregador foi registrado como `agregador-consequencia-de-outro-job`. Reexecutei só os
  jobs que falharam (sem alterar código nem adicionar retry) e o run terminou verde. A evidência (403 do Central + job irmão
  verde) é o que me permite chamar de instabilidade externa aqui; o coletor não faz essa inferência sozinho.
* **Falhas e cancelamento [TESTADO contra execuções históricas reais]:** o coletor rodado sobre um
  run real do `Frontend CI` que falhou classificou `Playwright` como **teste** e o agregador como consequência; sobre um
  run real **cancelado** do `Backend CI` registrou **cancelado**, não falha.

**Linha de base histórica real (`ci-history.py`, últimas 60 execuções por workflow, 24/12/2026):**

| Workflow / evento | Exec. | Sucesso | Falha | Cancel. | p50 | p90 | CV |
|---|---|---|---|---|---|---|---|
| Frontend CI / pull_request | 16 | 11 | 4 | 1 | 231 s | 260 s | 0,27 |
| Frontend CI / push | 16 | 12 | 4 | 0 | 201 s | 227 s | 0,29 |
| Backend CI / pull_request | 14 | 12 | 1 | 1 | 306 s | 335 s | 0,09 |
| Backend CI / push | 12 | 11 | 0 | 1 | 302 s | 343 s | 0,14 |
| Job Playwright (front) | 26 | 18 | **7** | 1 | 199 s | 239 s | 0,19 |

Leitura: o back define o tempo de feedback (p50 ~5 min); o job de e2e concentra as falhas do front (7 de 26 execuções no
período, causas não classificadas por mim; inclui defeitos reais já documentados, como a corrida corrigida no #521). Impacto da Etapa 2 no
tempo: os jobs novos rodam em paralelo e não estão no caminho crítico; o `metricas` soma ~15-20 s ao fim do run. Não é
possível atribuir variações de poucos segundos entre execuções (CV de 9-29 %) à mudança.

## 13. Limitações encontradas

1. **SAST sem aba Code Scanning**, análise menos profunda que CodeQL e cobertura de TypeScript mais fraca (seção 3.1).
2. Regras do Semgrep vêm do registro e **podem mudar**: um achado novo pode aparecer sem alteração de código (reprovará o
   job até ser triado). Mitigação: versão do binário fixada; revisão da triagem a cada atualização.
3. ~~29 achados do SpotBugs sem investigação e 53 advisories em dependências do back~~ **resolvido no fechamento
   (seção 17):** SpotBugs 0 pendentes; OSV 0 critical/high (restam 6 medium, informativos). A catraca continua valendo.
4. O OSV-Scanner informa versão vulnerável, não alcançabilidade; falso positivo de alcançabilidade é esperado.
   O Find Security Bugs só considera contaminados alguns tipos de origem (ex.: parâmetros vindos do controller): um
   `getMessage()` ou texto de DTO logado sem sanitizar **não** é apontado por ele. A sanitização foi aplicada mesmo assim
   (defesa em profundidade), mas a catraca do SpotBugs não cobre esse caso.
5. `schedule`, `workflow_dispatch` e Dependabot só valem na branch padrão, hoje `prod` (seção 17).
6. O coletor depende de formatos de log e de nomes de passo (cobertos por testes, mas frágeis a mudanças de *action*).
7. Cancelados não geram artefato por execução (seção 10).
8. Segredo/SAST agora bloqueiam merge **porque** estão nos agregadores; um problema do ambiente (ex.: registro de regras
   do Semgrep fora do ar) também bloqueia merge, por escolha (fail-closed).
9. Janela histórica mistura versões de nomes de jobs (seção 10).
10. Não foi testado no Actions o caso **vermelho** de Gitleaks/SAST (exigiria um commit com segredo/vulnerabilidade em PR
    real); está coberto pelos testes locais com as mesmas ferramentas e scripts.

## 14. Pendências: estado real de cada uma (2026-12-24, após os merges)

| # | Pendência | Estado | Evidência / o que falta |
|---|---|---|---|
| P1 | Rotacionar as 5 exposições do histórico | **Feito: rotação e verificação das credenciais antigas CONFIRMADAS pelo responsável (2026-12-25)** | Gitleaks verde (impressões digitais registradas com data). Não usei nem testei os valores antigos. A confirmação é **declaração do responsável**, sem captura de painel anexada (seção 17.6) |
| P2 | Mergear #522 e fazer Dependabot/auditoria valerem | **Feito** | #522 mergeado; branch padrão `master` -> `prod`; Dependabot rodando; `workflow_dispatch` verde |
| P3 | Dependabot alerts e security updates | **Feito** | habilitados; alertas abertos **25 -> 0** (todos `fixed`) |
| P4 | Secret scanning / push protection | **[NÃO APLICÁVEL]** | recurso pago em repositório privado; não contratado |
| P5 | Code Scanning/CodeQL | **[NÃO APLICÁVEL]** | pago; substituído por Semgrep + SpotBugs/FSB |
| P6 | Triar os 29 do SpotBugs e tratar OSV critical/high | **Feito e mergeado** | #531 (`f917d4d4`): SpotBugs 0 pendentes; OSV 0 critical/high |
| P7 | Gitleaks/SAST como check obrigatório separado | **Decidido: NÃO separar; manter os agregadores como únicos checks obrigatórios** | análise e justificativa na seção 17.7 |
| P8 | PR do Dependabot #523 (`org.json`) | **Feito e mergeado** | `01b4445d`; corrige GHSA-ghc9-756g-vrcv (corrigido na 20260719); alerta fechado |
| P9 | Job "Sinalizar pendências" no caminho de falha | **Validado em branch descartável** (17.3) | 1ª execução abriu a issue; 2ª comentou na mesma; issue fechada e branch apagada |
| P10 | 1ª execução **agendada** da auditoria | **PENDENTE, só observável em 2026-12-28 09:00 UTC** | não antecipada nem simulada |
| P11 | 1ª rodada semanal de *version updates* do Dependabot | **PENDENTE, prevista para segunda 2026-12-28** | não antecipada nem simulada |
| P12 | Teste intermitente `AdminBootstrapPasswordTest.falhasNaoVazam` | **Fora do escopo; registrado separadamente (issue #533)** | Etapa 1; teste não alterado |

## 15. Riscos remanescentes

* **Os valores antigos das credenciais continuam no histórico git** (rotacionados; presentes). Reescrever o histórico não foi
  feito (destrutivo, há PRs e espelho público). **A revogação ainda precisa de confirmação humana** (17.4).
* A **execução agendada** e a **rodada semanal do Dependabot** ainda não ocorreram (2026-12-28).
* O job "Sinalizar" só foi exercitado por uma falha **simulada** em branch descartável; a falha real de segunda será a
  primeira vez em produção.
* Cobertura de SAST do front limitada (seção 3.1). O Find Security Bugs só marca como contaminadas algumas origens, então um
  `getMessage()`/texto de DTO logado sem sanitizar não é apontado (seção 13, item 4).
* Teste intermitente pré-existente reprova o check obrigatório de vez em quando (issue #533).
* Documentação em `docs/` é publicada no repositório público: este arquivo evita detalhes sensíveis; manter assim.
* A `master` não foi alterada nem avaliada nesta etapa; qualquer decisão sobre ela é separada.

## 16. Critérios de conclusão

| Critério | Estado |
|---|---|
| Dependabot Maven / npm / Actions | 🟡 **[TESTADO]** opera na `prod` (runs verdes; #523 aberto, testado e mergeado); **[PENDENTE]** 1ª rodada semanal (2026-12-28) |
| Dependabot alerts e security updates | ✅ habilitados; alertas **25 -> 0** |
| Gitleaks | ✅ histórico verde; ⚠ revogação das credenciais **não confirmada** |
| CodeQL | ⛔ **[NÃO APLICÁVEL]** por custo; substituído por Semgrep + SpotBugs/FSB |
| SpotBugs / Semgrep | ✅ 0 pendentes, em `prod` (#531), job verde no push |
| Vulnerabilidades OSV | ✅ critical/high 28 -> 0; 6 medium informativos |
| Política `npm audit` | ✅ |
| Auditoria recorrente | 🟡 `workflow_dispatch` verde; **[PENDENTE]** 1ª execução por `schedule` (2026-12-28) |
| Sinalizar pendências | ✅ falha simulada exercitada com segurança; ⚠ 1ª falha real ainda não ocorreu |
| Duração/falhas/cache/testes/histórico de métricas | ✅ (seções 10 a 12) |
| Publicação (gate) | ✅ **[TESTADO]** após os merges de #522, #531 e #523 |
| Documentação | ✅ este arquivo |
| Etapa 1 | ✅ preservada (nada alterado; 1095 testes) |

**Conclusão:** a etapa **ainda não está concluída**. Pendem apenas P10 e P11 (1ª execução agendada da auditoria e 1ª rodada
de *version updates* do Dependabot, só observáveis em 2026-12-28). P1 foi confirmada pelo responsável e P7 foi decidido
(seção 17.7). Só depois de conferir P10 e P11 cabe declarar a etapa concluída.

## 17. Fechamento da etapa: o que foi feito e as evidências (2026-12-24)

**Credenciais (P1).** Serviços envolvidos: API de clima e OAuth de cliente do Google (Drive). O dono das contas
rotacionou ambos. O código atual já lê a chave de variável de ambiente e o arquivo de credenciais não é mais versionado
(`.gitignore`). As 5 impressões digitais exatas foram registradas em `.gitleaksignore` com data (commit `b3df9bd9`).
**[TESTADO]** Gitleaks local no histórico completo (1215 commits): `no leaks found`; no Actions: `Segredos no histórico
completo` verde no PR #522 e na auditoria na `prod` (run `51684669824`).

**Vulnerabilidades OSV (P6).** 28 critical/high -> 0. Spring Boot 4.1.0 -> 4.1.4 (resolve as do Spring, Tomcat, Netty e Jackson, que ele
gerencia), `httpclient5` 5.6.1 -> 5.6.6 (correção na 5.6.4) e Guava fixado em 33.8.0-jre (correção na 33.7.2). Nenhuma exceção em
`osv-exceptions.json` foi necessária. **[TESTADO]** OSV-Scanner 2.8.1 local + `osv-gate.py` (saída 0), suíte do back
verde (1092 testes na época) e Maven verde no Actions (PR #522 e run `51684669824`). Restam 6 medium (informativos).

**SpotBugs/Find Security Bugs (P6), 29 -> 0 pendentes.**
* **16 injeções de CRLF em logs:** 12 reais (texto de origem externa, como justificativa/usuário do admin, `ref` e mensagens
  de API/exceção) **corrigidos** com `LogSanitizer.safe` (`util/`, com `LogSanitizerTest`); 4 falsos positivos (só logam `Long`/`int`).
* **13 path traversal:** todos falsos positivos (caminho = `java.io.tmpdir`/propriedade de configuração + nome fixo,
  `LocalDate` tipado ou UUID; nenhum trecho vem de requisição).
* O sanitizador foi declarado ao Find Security Bugs em `spotbugs-taint-custom.txt` (só ele, com teste). Nenhum `Match` genérico
  foi criado; cada falso positivo tem motivo no `spotbugs-security-exclude.xml`.
* **[TESTADO] catraca preservada:** com um id logado sem sanitizar o job **reprova** (saída 1); sanitizado, passa (0 bugs).
* **[TESTADO]** suíte do back: **1095 testes** (+3 do sanitizador), Spotless ok. No Actions, PR #531: `SAST back (Semgrep e
  SpotBugs)`, `Testes` (UTC e America/Sao_Paulo), Gitleaks e demais verdes.

**Configuração do repositório (P2, P3).** `vulnerability-alerts` e `automated-security-fixes` habilitados (API devolve `enabled`).
Branch padrão: `master` -> `prod` (a `master` estava 41 commits atrás e sem o `dependabot.yml` e a auditoria). Antes da troca, os 25
alertas vinham dos manifests antigos da `master`; depois, **25 -> 1**.

**Dependabot (P2).** Antes da troca ele abriu 8 PRs contra a `master` (security updates). Depois, os `Dependabot Updates`
rodaram contra a `prod`, **fecharam sozinhos os 7 PRs** que a `prod` já tinha superado e **abriram o #523** contra a `prod`
(`org.json`, corrige o último alerta). Os CIs da Etapa 1 rodam nesse PR.

**Auditoria semanal (P2).** **[TESTADO]** `gh workflow run auditoria-semanal.yml --ref prod` (run `51684669824`,
`workflow_dispatch`): npm, Maven, Actions, Gitleaks histórico, SpotBugs sem triagem e histórico de métricas **verdes**;
"Sinalizar pendências" pulado (nada reprovou). **[PENDENTE]** o gatilho `schedule` só será observável na segunda 2026-12-28.

**Publicação (gate da Etapa 1).** **[TESTADO]** merge do #522 em `prod` (run `51682348104`): `Aguardar CI verde do mesmo commit`
e `Publicar no repositório público` com sucesso.

**CI do PR do Dependabot (#523) [TESTADO]:** todos os checks verdes. A 1ª tentativa do `Backend CI` reprovou em um teste
**instável já existente**, sem relação com a dependência: `AdminBootstrapPasswordTest.falhasNaoVazam` falha quando uma thread
de manutenção do pool Hikari de um teste anterior escreve no stdout durante a captura dele; passou na 2ª tentativa
(`gh run rerun --failed`). Não alterei o teste (é Etapa 1 e fora do escopo); fica registrado como defeito de confiabilidade.
No mesmo PR, runs antigos foram cancelados pela regra de concorrência após o rebase do Dependabot (comportamento esperado).

**Não validado (dito com todas as letras):** execução por `schedule`; abertura de issue pelo job "Sinalizar" numa falha real;
rodada semanal de *version updates* do Dependabot (npm/Actions/Maven não urgentes); revogação das credenciais nos provedores;
gate de publicação após o merge do #531.

### 17.1 Merges (2º fechamento, 2026-12-24)

| PR | O quê | Verificação antes do merge | Merge | Checks no push em `prod` |
|---|---|---|---|---|
| #531 | triagem do SpotBugs + `LogSanitizer` | 14 checks verdes; triagem conferida (27 falsos positivos justificados, 2 riscos aceitos, **0 pendentes**) | `f917d4d4` | Backend CI `51687460908`, Frontend CI `51687460942`, Publish `51687461002`: sucesso |
| #523 | `org.json` 20260522 -> 20260719 | versão corrige o advisory (faixa afetada termina antes da 20260719); 14 checks verdes após rebase automático sobre a `prod` | `01b4445d` | Backend CI `51688505588`, Frontend CI `51688505631`, Publish `51688505585`: sucesso |

Depois do #523: **0 alertas do Dependabot abertos (25 `fixed`)**. No #523 a 1ª tentativa do `Backend CI` reprovou no teste
intermitente da issue #533 e passou na 2ª; nenhum teste foi alterado.

### 17.2 Gate de publicação e integração dos workflows

**[TESTADO]** nos merges de #522, #531 e #523: `Aguardar CI verde do mesmo commit` e `Publicar no repositório público`
com sucesso (ex.: `51687461002`); `auditoria-semanal.yml` e `dependabot.yml` ativos na branch padrão (`prod`).

### 17.3 Job "Sinalizar pendências", caminho de falha

O job só roda fora de `pull_request` e quando algum job do `needs` falha; por isso nunca havia agido. Validação **sem tocar na
`prod` e sem alterar o fluxo real**: branch descartável a partir da `prod` com um job que falha de propósito e o título da issue
com prefixo `[TESTE]` (para não se confundir com uma issue real), disparada por `workflow_dispatch` nessa branch.
* Execução `51687810438`: job falhou como previsto; **"Sinalizar" abriu a issue** (#532).
* Execução `51688071407`: **"Sinalizar" comentou na mesma issue**, sem abrir outra (1 issue, 1 comentário).
* Limpeza: issue #532 fechada, branch remota e local apagadas. Nada disso entrou na `prod`.
**Limite:** foi uma falha *simulada*; a primeira falha real de produção ainda não ocorreu.

### 17.4 Credenciais: serviços e como conferir a revogação (sem valores)

| Serviço | Onde estava no histórico | Hoje |
|---|---|---|
| API de clima (chave de API) | 2 arquivos de configuração do back, em 2 commits antigos (4 achados) | o código lê de variável de ambiente |
| Google, cliente OAuth (credencial do Drive) | 1 arquivo de credenciais em 1 commit antigo (1 achado), hoje fora do versionamento | gerado a partir de variável de ambiente |

Procedimento para o responsável (nenhum valor antigo precisa ser digitado ou colado em lugar nenhum):
1. **API de clima:** entrar na conta do provedor, abrir a página de chaves de API e confirmar que a chave antiga **não está
   listada como ativa** (foi excluída ou desativada), e que a chave em uso hoje é a nova. Opcional: pedir ao dono da conta
   para testar a chave antiga e confirmar que a resposta é de **não autorizado**; não registrar o valor.
2. **Google:** no Google Cloud Console (APIs e serviços > Credenciais), abrir o **cliente OAuth** correspondente e conferir
   que o *segredo do cliente* antigo está **desativado ou excluído** (o painel mostra o estado de cada segredo) e que só o novo
   está ativo; se o cliente tiver sido **excluído e recriado**, isso já invalida os antigos. O identificador (`client_id`)
   para localizar o cliente está no arquivo local de credenciais, que não é segredo; **não** copiar o segredo.
3. **Tokens já emitidos:** em "Contas do Google > Segurança > Acesso de terceiros", revogar o acesso do app às contas usadas
   (invalida os *refresh tokens* gravados no banco) e refazer a autorização do backup do Drive.
4. **Funcional:** conferir que as variáveis de ambiente de **produção** já têm os valores novos (backup do Drive e previsão do
   tempo funcionando); do contrário, a rotação quebra esses recursos.
5. Responder confirmando cada item; só então a revogação passa a constar como confirmada.

**Estado inicial (2026-12-24):** rotação informada; revogação ainda não confirmada. Atualizado na seção 17.6.

### 17.5 Mantido como pendente de propósito

* 1ª execução **agendada** da auditoria semanal: segunda **2026-12-28 09:00 UTC** (não antecipada nem simulada).
* 1ª rodada semanal de *version updates* do Dependabot: **2026-12-28** (idem).
* Fora de escopo, registrado à parte: teste intermitente (issue #533).

### 17.6 Credenciais: confirmação do responsável (2026-12-25)

O responsável informou que **já conferiu as credenciais antigas** conforme o procedimento da seção 17.4. Registro:

* P1 passa a **concluída**, com base na **declaração do responsável**. Não há captura de painel anexada (e não deve haver
  valores no repositório); a evidência técnica independente é o Gitleaks verde, que só garante que nada novo vaza.
* Nenhum valor antigo foi usado, testado ou exibido por esta implementação.
* As 5 impressões digitais seguem em `.gitleaksignore` porque o histórico não foi reescrito; elas permanecem inofensivas
  enquanto as credenciais antigas estiverem inválidas.

### 17.7 Decisão P7: Gitleaks e SAST como checks obrigatórios independentes

**Decisão: não separar.** Os únicos checks obrigatórios da `prod` continuam sendo os dois agregadores
("Tipos, lint, testes e build" e "Backend (Spotless e testes)").

**Arquitetura atual (verificada nos workflows):**
* `frontend-ci.yml`: `validate` depende de `checks, tests, audit, e2e, segredos, sast` e só passa se **todos** forem `success`.
  `backend-ci.yml`: `validate` depende de `verify, sast` com a mesma regra. Gitleaks (`segredos`) e Semgrep/SpotBugs (`sast`)
  **já bloqueiam o merge**, e `if: always()` faz job cancelado, pulado ou ausente contar como falha.
* Nenhum dos dois workflows tem filtro de `paths`, de propósito (Etapa 1): o agregador sempre publica um resultado.
* Proteção da `prod`: `strict: true`, os dois contextos acima, 0 reviews.

**Benefícios de separar:** o nome do check que falhou apareceria na lista de obrigatórios; granularidade na proteção.

**Riscos e custos de separar:**
1. **Redundância sem ganho de segurança:** o bloqueio já existe; um segundo check obrigatório exigiria o mesmo resultado.
2. **Fragilidade da proteção:** o contexto obrigatório é casado **pelo nome**. Renomear um job, ou mudar a matriz, deixaria o
   check "esperando para sempre" (PR bloqueado) ou, pior, a proteção apontando para um nome que não roda mais. Hoje existe um
   ponto único de contrato (o agregador) para cada workflow; separar multiplica esses pontos.
3. **Manutenção:** novas ferramentas exigiriam editar a proteção de branch (fora do código, sem revisão), em vez de apenas
   incluir o job em `needs` do agregador (versionado e revisado em PR).
4. O Gitleaks roda hoje no workflow do frontend e o SAST do back no workflow do back; tornar todos obrigatórios
   individualmente acopla a proteção à estrutura interna dos workflows.

**Mitigação já existente:** cada job tem nome próprio e aparece individualmente na lista de checks do PR, então o motivo de
uma reprovação é identificável mesmo sem ser obrigatório isoladamente.

**Nenhuma alteração de código ou de proteção de branch foi necessária.** Limite honesto: o caso vermelho de Gitleaks/SAST
no Actions não foi exercitado em PR real (item 10 da seção 13); a garantia vem da leitura dos agregadores e dos testes
locais. Reavaliar se um novo workflow de segurança for criado fora dos agregadores.

### 17.8 Merge do #534 e publicação (2026-12-25)

* PR #534 conferido: só `docs/implementacao-etapa-2-seguranca-observabilidade-ci-cd.md` alterado; 14 checks verdes;
  sem valores secretos nem dados pessoais no texto; sync público apenas copia (exclui `.github/`).
* Merge `15c36968`. No `push` em `prod`: Backend CI `51847133997`, Frontend CI `51847134091` e Publish Portfolio Repo
  `51847134034` terminaram com `success` (gate e publicação). O repositório público recebeu um novo commit logo após
  (2026-12-25 21:05:59Z).

### 17.9 Estado final e pendências

* **Pendente, intocado e não simulado:** P10 (1ª execução agendada da auditoria, 2026-12-28 09:00 UTC) e P11 (1ª rodada de
  *version updates* do Dependabot, 2026-12-28). Em 28/12 conferir: a run `schedule` da auditoria e seus jobs; PRs/atividade do
  Dependabot contra `prod`.
* Fora de escopo: issue #533 (teste intermitente, Etapa 1). `master` não foi tocada. Etapa 3 não iniciada.
* **A Etapa 2 NÃO é declarada concluída** até a conferência de 28/12.
