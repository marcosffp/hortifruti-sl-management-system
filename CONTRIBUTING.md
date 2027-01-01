# Ambiente de desenvolvimento

Este é o documento de referência para preparar a máquina e rodar as mesmas validações do CI. Os READMEs de
[`Codigo/Back`](Codigo/Back/README.md) e [`Codigo/Front`](Codigo/Front/README.md) descrevem cada subprojeto
(variáveis de ambiente, módulos, deploy) e apontam para cá em vez de repetir versões e comandos. Pipelines: [`Documentacao/ci-cd.md`](Documentacao/ci-cd.md). Branches, PRs, versões, tags e releases: [`Documentacao/gcs.md`](Documentacao/gcs.md).

## 1. Versões adotadas

| Ferramenta | Versão | Onde está definida (fonte única) | Observação |
|---|---|---|---|
| JDK | **25** (Temurin) | `Codigo/Back/pom.xml` (`java.version`) | O `maven-enforcer-plugin` **falha o build** fora do JDK 25: o Spotless (google-java-format 1.28) quebra no JDK 27. CI e Dockerfile usam Temurin 25. |
| Maven | **3.10.3** | `Codigo/Back/.mvn/wrapper/maven-wrapper.properties` | Use sempre `./mvnw` (`mvnw.cmd` no Windows). A distribuição é verificada por SHA-256. Não há Maven global a instalar. |
| Node.js | **24** (LTS) | `Codigo/Front/.nvmrc` e `engines` do `package.json` (`>=24.0.0 <25`) | O CI lê o `.nvmrc`. Next 16, Vitest 4 e `--env-file-if-exists` exigem ≥ 22.12; o Node 24 é a referência desde o Grupo 4. |
| npm | **11** | acompanha o Node 24 (`engines`: `>=11 <12`) | O `package-lock.json` é a fonte das dependências: use `npm ci`. |
| MySQL | **9.7.4.1** (imagem fixa) | `BancoMysql.IMAGEM` (testes), `Codigo/Back/docker-compose.yml` (local), `docker pull` no `backend-ci.yml` | Testes, Compose e CI usam a mesma imagem. Produção declara a linha **9.7** (não verificada pelo repositório; `Documentacao/ci-cd.md`, seção 9). |
| Docker | qualquer recente, em execução | — | Obrigatório para os testes do backend com MySQL real (Testcontainers). |
| Playwright | **1.66.x** | `Codigo/Front/package-lock.json` | Os testes usam o **Google Chrome instalado** (`channel: "chrome"`), não um navegador baixado pelo Playwright. |
| Google Chrome | estável | máquina local / runner | Local: a versão que você tem; CI: a do runner (a versão usada aparece no resumo do job). Diferença intencional e sem efeito nos testes. |
| Runner do CI | `ubuntu-26.04` | `.github/workflows/*.yml` | Fixado (antes `ubuntu-latest`). Trocar de imagem é uma decisão, não um acidente. |
| GitHub Actions | `actions/*` fixadas por **SHA** | `.github/workflows/*.yml` (comentário `# vX.Y.Z`) | O Dependabot (`github-actions`) atualiza SHA e comentário. |

**Diferenças locais × CI, todas intencionais:** o Node ≥ 25 só é tolerado nos *hooks* (com
`--no-experimental-webstorage`, porque o `localStorage` experimental derruba testes de tela); o CI roda a suíte do
backend em **dois fusos** (`America/Sao_Paulo` e `UTC`); testes E2E no CI usam o Chrome do runner.

## 2. Pré-requisitos por sistema

**JDK 25**

```bash
# macOS (Homebrew)
brew install openjdk@25
export JAVA_HOME="$(/usr/libexec/java_home -v 25)"      # coloque no ~/.zshrc
# Linux (Debian/Ubuntu): instale o pacote temurin-25-jdk (repositório Adoptium) e aponte JAVA_HOME para ele
# Windows: instale o Temurin 25 (MSI do Adoptium, marcando "Set JAVA_HOME") e use o Git Bash para os scripts .sh
```

**Node 24** (qualquer gerenciador que leia o `.nvmrc`)

```bash
cd Codigo/Front
nvm install && nvm use        # ou: fnm use --install-if-missing
node -v                        # v24.x    |    npm -v   # 11.x
```

**Docker** em execução (`docker info` deve responder) e, para os testes E2E, o **Google Chrome** instalado
(se faltar: `cd Codigo/Front && npx playwright install chrome`).

## 3. Primeira configuração (clone novo)

```bash
git clone https://github.com/ICEI-PUC-Minas-PPLES-TI/plf-es-2025-2-ti4-1247100-hortifruti-sl.git
cd plf-es-2025-2-ti4-1247100-hortifruti-sl
(cd Codigo/Front && npm ci)         # dependências do front (use a versão certa do Node)
bash scripts/instalar-hooks.sh      # hooks do Git + diagnóstico do ambiente
```

O instalador é **único e idempotente**: configura `core.hooksPath=.githooks` neste clone, confere a permissão de
execução e mostra o que existe (`[ok]`) e o que falta (`[FALTA]`). Não sobrescreve hooks próprios nem outro
`core.hooksPath`: se houver, ele para e explica; `--forcar` assume o controle conscientemente.

## 4. Backend (`Codigo/Back`)

```bash
cd Codigo/Back
./mvnw spotless:apply                 # formata (google-java-format); `./mvnw spotless:check` só confere
./mvnw test                           # testes; os *MysqlIntegration* sobem MySQL 9.7 em Docker
./mvnw verify                         # o que o CI roda (compila, testes, JaCoCo); ≈ 1.098 testes
./mvnw verify -Dtest.tz=UTC           # a mesma suíte no fuso do servidor (o CI roda os dois)
./mvnw -Psast -DskipTests -Djacoco.skip=true compile com.github.spotbugs:spotbugs-maven-plugin:check   # SpotBugs
```

Rodar a aplicação localmente exige o `.env` (ver [`Codigo/Back/README.md`](Codigo/Back/README.md)) e um MySQL:

```bash
cd Codigo/Back
docker compose up -d mysql            # MySQL 9.7 com as variáveis LOCAL_MYSQL* do .env
./mvnw spring-boot:run                # http://localhost:8080 (perfil local)
```

> **Volume local antigo (MySQL 8.4).** Até a Etapa 5 o Compose subia o MySQL 8.4. Abrir o volume `hortifruti_mysql_data` com a imagem 9.7.4.1 faz um **upgrade no local, que preserva os dados** (testado em volume descartável: 8.4.13 → 9.7.4) mas é **irreversível**: depois dele, a 8.4 se recusa a abrir o volume (`Cannot downgrade from 90704 to 80413`). Se os dados locais importam, **faça backup antes** de subir a nova imagem, com o container antigo ainda de pé (`docker exec hortifruti-mysql mysqldump -uroot -p --all-databases > backup.sql`). Se não importam, recrie o volume por conta própria: `docker compose down -v` apaga os dados locais, e nada neste repositório faz isso por você.

## 5. Frontend (`Codigo/Front`)

```bash
cd Codigo/Front
npm ci                                # instala exatamente o que está no package-lock.json
npm run check-types                   # tsc --noEmit
npm run lint                          # Biome (`npm run lint:fix` corrige)
npm test                              # Vitest, execução única
TEST_TZ=UTC npm test                  # o CI roda também em UTC
BACKEND_URL=https://backend.invalid NEXT_PUBLIC_API_URL=/api npm run build   # valores fictícios bastam
```

## 6. Testes E2E (Playwright, 111 testes)

```bash
cd Codigo/Front
npm run test:e2e                      # build de produção + backend simulado + Chrome, em duas fases
E2E_WORKERS=1 npm run test:e2e        # (opcional) fase paralela com 1 worker
```

Roda contra o **backend simulado** (`e2e/mock-backend.mjs`): não precisa de MySQL nem do backend real. Os arquivos que
usam o estado do simulado rodam em série; os demais, em paralelo (`playwright.config.ts`).

## 7. Hooks do Git (`.githooks/pre-commit`)

Rodam só nos arquivos do commit e corrigem o que for auto-corrigível:

| Você alterou | O hook faz |
|---|---|
| `Codigo/Front/**/*.{ts,tsx,js,mjs,json,css}` | Biome (corrige) → `tsc` → Vitest dos testes afetados |
| `Codigo/Back/**/*.java` | Spotless (corrige) → compila → testes relacionados (sem Testcontainers) |
| `pom.xml`, `.mvn/`, `lombok.config`, `mvnw`, `src/*/resources/**` | `./mvnw test-compile` (inclui o enforcer do JDK) |
| `src/main/resources/db/migration/*.sql` | nome `V<n>__descricao.sql` e versão única + compilação |
| `.sh`, `.githooks/**`, `.github/scripts/**` | `bash -n`; se tocar o gate/hook, roda `test-sync-gate.sh` / `test-hooks.sh` |

**Ferramenta necessária ausente = o commit é bloqueado com a explicação** (nada é pulado em silêncio). Emergência
(o CI roda tudo): `git commit --no-verify`. Só sem os testes: `SKIP_HOOK_TESTS=1 git commit ...`. JDK em lugar
fora do padrão: `HOOK_JDK_DIRS=/caminho/do/jdk25 git commit ...`.
O que **não** roda no hook (lento): `next build`, Playwright, `npm audit`, `./mvnw verify`, testes com MySQL/Docker.

## 8. Mesmas validações do CI

| Job do CI (nome no Actions) | Comando local |
|---|---|
| Back · formatação (Spotless) | `cd Codigo/Back && ./mvnw spotless:check` |
| Back · testes (Sao_Paulo / UTC) | `./mvnw verify` / `./mvnw verify -Dtest.tz=UTC` |
| Back · SAST (SpotBugs e Semgrep) | `./mvnw -Psast ...` (SpotBugs, acima); Semgrep: `.github/scripts/semgrep-gate.py back` |
| Front · tipos, lint e build | `npm run check-types && npm run lint && npm run build` |
| Front · testes (Sao_Paulo / UTC) | `npm test` / `TEST_TZ=UTC npm test` |
| Front · testes E2E (Playwright) | `npm run test:e2e` |
| Front · dependências (npm audit) | `python3 .github/scripts/npm-audit-policy.py --dir Codigo/Front` (consulta o registro do npm; exceções em `.github/security/npm-audit-exceptions.json`) |
| Front · segredos (Gitleaks) | `.github/scripts/gitleaks-scan.sh range origin/prod HEAD` |
| Back · imagem Docker | `docker build Codigo/Back` |
| Front · testes dos scripts de CI e release | `bash .github/scripts/test-sync-gate.sh && bash .github/scripts/test-hooks.sh` |

## 9. Solução de problemas

| Sintoma | Causa e solução |
|---|---|
| `JDK 25 é obrigatório (encontrado: 27...)` ao rodar o Maven | `JAVA_HOME` aponta para outro JDK. `export JAVA_HOME="$(/usr/libexec/java_home -v 25)"`. |
| `JDK 25 não encontrado` no commit | Instale o JDK 25 (seção 2) ou use `HOOK_JDK_DIRS`. É um bloqueio proposital. |
| `npm ci` avisa `EBADENGINE` / testes de tela falham com `getItem` | Node diferente de 24. Use `nvm use` (o `.nvmrc` fixa o 24). |
| `Codigo/Front/node_modules não existe` no commit | `cd Codigo/Front && npm ci`. |
| Testes `*MysqlIntegration*` ignorados | Docker não está em execução (`@Testcontainers(disabledWithoutDocker = true)`). Inicie o Docker. |
| E2E: `Executable doesn't exist ... chrome` | Instale o Chrome ou `npx playwright install chrome`. |
| `Failed to validate Maven distribution SHA-256` | Download corrompido/proxy. Apague `~/.m2/wrapper` e rode `./mvnw -v`. |
| Hook não roda | `git config core.hooksPath` deve ser `.githooks`: `bash scripts/instalar-hooks.sh`. |

## 10. Onde mudar uma versão

| Mudar | Edite (e só isto) |
|---|---|
| Maven | `Codigo/Back/.mvn/wrapper/maven-wrapper.properties` (`distributionUrl` **e** `distributionSha256Sum`) |
| JDK | `pom.xml` (`java.version` e a faixa do enforcer), `Dockerfile` (`FROM eclipse-temurin`), `java-version` nos workflows, `JDK_EXIGIDO` em `.githooks/lib/ambiente.sh` |
| Node | `Codigo/Front/.nvmrc` e `engines` do `package.json` (+ `package-lock.json`) |
| MySQL dos testes | `BancoMysql.IMAGEM`, `docker pull` no `backend-ci.yml` e `docker-compose.yml` (as três com a mesma tag) |
| Runner / Actions | `.github/workflows/*.yml` (o Dependabot propõe as Actions) |
