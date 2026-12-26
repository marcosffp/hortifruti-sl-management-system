# Diagnóstico Técnico do Frontend — Hortifruti SL

| Item | Valor |
| --- | --- |
| Data | 2026-12-17 |
| Módulo | `Codigo/Front` |
| Natureza | **Somente diagnóstico.** Nenhum código, configuração, dependência ou comportamento foi alterado. |
| Documento anterior | `Codigo/Front/docs/auditoria-frontend.md` (2026-10-09, IDs `FE-xxx`). Foi preservado. Este documento revalida o que ele afirmava contra o código atual (seção 14.1) e usa IDs novos `FRONT-xxx`. |
| Documentos irmãos | `Codigo/Back/docs/auditoria-backend.md` e `Codigo/Back/docs/ANALISE_ARQUITETURAL_BACKEND_HORTIFRUTI.md`. |

> **Rótulos de confiança usados neste documento**
> - **Comprovado**: lido no código ou reproduzido por comando executado (arquivo:linha ou saída citada).
> - **Suspeita**: decorre do código, mas depende de comportamento de navegador, infraestrutura ou dados que não foram observados.
> - **Não investigado / não verificado**: sem evidência disponível neste repositório.

> **Atualização pós-Etapa 0 (2026-12-17).** Este documento descreve o estado em `b9c001e2`, **antes** da Etapa 0 (rede de segurança). O texto original foi mantido como registro histórico; as seções 3, 4, 10, 11, 13 e 15 a 17 continuam descrevendo o baseline. A Etapa 0 tratou apenas **FRONT-004** e **FRONT-005** (ver "Status pós-Etapa 0" nesses dois achados e em 11.4). Todos os demais achados seguem **abertos**, com a mesma classificação. A Etapa 0 já foi publicada na `prod` (`e44143a7`); a CI **ainda não foi executada no GitHub**. A **Etapa 2** (contratos Frontend/Backend, seção 20) está implementada **localmente, sem commit**; a **Etapa 2.1** (fechamento de pendências, seção 21) também.

> **Atualização pós-Etapa 3 (2026-12-17).** As Etapas 2 e 2.1 foram commitadas em `d938be83`. A **Etapa 3** (datas, integridade dos dados e confirmação de sessão; seção 22) está implementada **localmente, sem commit**: trata `FRONT-007`, `FRONT-014` e `FRONT-019` e mais cinco defeitos de dados achados durante a investigação. Ver "Status pós-Etapa 3" nesses três achados.

> **Atualização pós-Etapa 5 (2026-12-18).** A **Etapa 5** (segurança, dependências e endurecimento; seção 26) está implementada **localmente, sem commit**: `next` 16.2.11 → 16.5.3 (`npm audit` de 4 para **0**), CSP e headers revistos (FRONT-006 corrigido e confirmado em Chrome), Server Actions endurecidas, nova violação de CSP do `react-toastify` corrigida. Ver "Status pós-Etapa 5" em FRONT-001, FRONT-003, FRONT-006 e FRONT-012. **Pendências de infraestrutura/decisão humana** em 26.9.

> **Atualização pós-Etapa 5.1 (2026-12-18).** A **Etapa 5.1** (seção 27) fecha o que era tecnicamente possível das pendências P-01 a P-09, **sem commit**: logout/novo login com requisições em andamento (P-05), auditoria dos `console.*` e do `sanitizeErrorMessage` (P-07), CSP sem `unsafe-inline` (P-06), dependências sem uso removidas (P-09/FRONT-012), `mvn verify` completo com MySQL real (P-08). **Dependem de decisão ou de infraestrutura e NÃO estão resolvidas:** P-01 (limite de uso e chave Google), P-02 (OSRM), P-03 (painel de hospedagem), P-04 (`SameSite`).

> **Atualização pós-Etapa 5.2 (2026-12-18).** A **Etapa 5.2** (seção 28) fecha o que o código permite: o problema do rate limit compartilhado (P-01) foi **reproduzido e corrigido** movendo autocomplete, detalhes e rota para o **backend** (`/maps/*`, com cota por usuário) e **removendo as Server Actions** do frontend; FRONT-008 corrigido (páginas de erro sob a CSP); CI completa no repositório (frontend + backend + Playwright + `npm audit`), **não executada no GitHub**. O que depende de painel, Google Cloud, decisão de negócio ou homologação continua **pendente e listado em 28.10**. Mudanças nas seções anteriores: as Server Actions descritas em 26.3 **não existem mais**.

---

## 1. Objetivo e escopo

Documentar o estado atual do frontend: arquitetura, integração com o backend, segurança, qualidade, testes, desempenho, dependências e infraestrutura. O documento serve de base para etapas posteriores de correção.

**Dentro do escopo:** `Codigo/Front` inteiro (`src/`, `next.config.ts`, `package.json`, `package-lock.json`, `biome.json`, `tsconfig.json`, `scripts/`, `.env.example`, `README.md`, `public/`). O backend (`Codigo/Back`) foi lido **apenas** para comparar contratos, regras de segurança e CORS.

**Fora do escopo:** correções, atualização de dependências, deploy, commit/push/PR, chamadas a APIs reais, acesso a painéis de hospedagem, testes em navegador real, auditoria de acessibilidade com leitor de tela.

**Método.** Leitura integral dos arquivos de infraestrutura (`authService`, `AuthContext`, `fetchInterceptor`, `httpUtils`, `sanitizeErrorMessage`, `useRealtimeSocket`, `actions/*`, `proxy.ts`, layouts e guardas). Amostras representativas de hooks, services, páginas e modais. O restante foi coberto por varreduras com `grep` e contagens. Verificações automatizadas rodaram numa **cópia** do módulo no scratchpad (seção 19), porque o worktree não tem `node_modules`.

---

## 2. Estado inicial do Git

Registrado antes de qualquer análise.

| Item | Valor |
| --- | --- |
| Raiz do repositório | `/Users/marcos/orca/workspaces/plf-es-2025-2-ti4-1247100-hortifruti-sl/dogfish` (git worktree) |
| Branch (no primeiro comando) | `marcosffp/docs-diagnostico-frontend` |
| Branch informada no snapshot do início da sessão | `marcosffp/dogfish`. O snapshot divergia do estado real. O `HEAD` é o mesmo nos dois casos, e a árvore estava limpa em ambos. |
| HEAD | `b9c001e263beaec39b7891e14da47eaec2faacc7` (`Merge pull request #504 … investigar-conciliacao-fiscal`, 2026-12-17 10:25 -0300) |
| `git status --porcelain -b` | `## marcosffp/docs-diagnostico-frontend`, sem nenhuma linha de arquivo |
| Modificados / staged / não rastreados | nenhum / nenhum / nenhum |
| `core.hooksPath` | vazio (ver FRONT-005) |

Não havia alterações preexistentes a preservar. A única alteração desta atividade é a criação deste arquivo (seção 19.4).

---

## 3. Resumo executivo

### 3.1 Situação geral

O frontend é uma aplicação **Next.js 16 (App Router) + React 19.1 + TypeScript 5.9 strict + Tailwind 4**. Tem 240 arquivos `.ts/.tsx` e ~33,9 mil linhas em `src/`. A aplicação roda quase toda no cliente (116 arquivos `"use client"`), conversa com o backend por um *rewrite* same-origin (`/api/*` → `BACKEND_URL`) e autentica por cookie `HttpOnly` gerenciado pelo backend.

Verificações executadas na cópia do módulo:

| Verificação | Resultado |
| --- | --- |
| `tsc --noEmit` | **passa** (exit 0) |
| `next build` (variáveis fictícias) | **passa** (exit 0), 26 rotas |
| `biome check` | **falha: 5 erros** (2 de formatação, 1 de ordem de imports, 1 `useExhaustiveDependencies`, 1 a11y) |
| `npm audit` | **6 vulnerabilidades: 1 crítica, 3 altas, 2 moderadas**. A crítica e a maioria das demais vêm do `next@16.2.11` fixado no lockfile. |
| Testes | **não existem** (0 arquivos de teste, 0 runner, 0 CI do frontend) |

### 3.2 Principais conclusões

1. **A base é sólida.** O controle de sessão é bem pensado, com estados `authenticated`/`unauthenticated`/`unavailable`. O backend continua responsável pela autorização real. A CSP usa *nonce*. Não há `any`, `@ts-ignore` nem `dangerouslySetInnerHTML`, e não há token em `localStorage`.
2. **Não há rede de segurança.** Sem testes e sem CI, o único portão de qualidade seria o *hook* de pré-commit, mas ele **não existe no repositório** (FRONT-005). `biome check` está vermelho no HEAD.
3. **Contrato incompleto com o backend.** O backend bloqueia com 403 `PASSWORD_CHANGE_REQUIRED` qualquer conta com senha temporária. O frontend não conhece esse campo nem esse erro (FRONT-002).
4. **Superfície pública com custo.** As Server Actions de Google Places não verificam sessão e usam a chave paga `GOOGLE_MAPS_KEY` (FRONT-003).
5. **Dependência com advisories.** O lockfile fixa `next@16.2.11`. Existe `16.5.3` dentro do mesmo intervalo `^16`, que o `npm outdated` aponta como "wanted" (FRONT-001).
6. **Dívida estrutural** (não bloqueante): camada HTTP duplicada, hooks sem memoização compensados por 11 supressões do Biome, páginas de até 979 linhas.

### 3.3 Números

| Métrica | Valor | Como foi medido |
| --- | --- | --- |
| Arquivos `.ts/.tsx` / linhas (`src`) | 240 / 33.886 | `find` + `wc -l` |
| Arquivos com `"use client"` | 116 | `grep -rl` |
| Services / hooks / modais | 26 / 23 / 24 | `ls` |
| Ocorrências de `fetch(` | 141 (31 arquivos) | `grep -rn` |
| `!response.ok` | 126 | `grep -rn` |
| `any` / `@ts-ignore` | 0 / 0 | `grep -rnE` |
| `biome-ignore` | 31 (11 `useExhaustiveDependencies`, 11 `noArrayIndexKey`) | `grep -rn` |
| `console.*` / `alert()` | 157 / 3 | `grep -rn` |
| `useCallback` / `useMemo` / `memo` | 112 / 10 / 0 | `grep -rn` |
| `AbortController` / `next/dynamic` / `lazy` | 2 / 0 / 0 | `grep -rn` |
| Arquivos de teste | **0** | `find` |
| Achados | **27** (P0: 0 · P1: 4 · P2: 8 · P3: 15) | seção 15 |

### 3.4 Pontos positivos (resumo)

Sessão e interceptor bem projetados, CSP com *nonce*, cabeçalhos de segurança, `check-env.mjs` que falha o build em configuração insegura, TypeScript estrito, nenhum `any`, validação de CPF/CNPJ/IE, WebSocket com *ticket* de uso único e *backoff*. Detalhes na seção 14.

---

## 4. Tecnologias utilizadas

| Categoria | Tecnologia | Versão (declarada → instalada no lockfile) | Fonte |
| --- | --- | --- | --- |
| Framework | Next.js (App Router, Turbopack) | `^16.2.10` → **16.2.11** | `package.json`, `npm ci` |
| UI | React / React DOM | `19.1.0` (fixo) | `package.json` |
| Linguagem | TypeScript (`strict: true`, `target: ES2017`) | `^5` → 5.9.3 | `tsconfig.json` |
| Estilo | Tailwind CSS 4 + `@tailwindcss/postcss` | `^4` → 4.3.2 | `postcss.config.mjs` |
| Lint/format | Biome (`recommended`, domínios `next` e `react`) | `^2.2.0` → 2.5.2 | `biome.json` |
| Gerenciador | npm (`package-lock.json`) | npm 11.20 / Node 26.13 (ambiente da verificação) | |
| Gráficos | `chart.js` + `react-chartjs-2` | 4.5.1 / 5.3.1 | |
| Mapas | `leaflet` + `react-leaflet` | 1.9.4 / 5.0.0 (em `devDependencies`, ver FRONT-012) | |
| Ícones | `lucide-react` (83 imports), `react-icons` (4 imports) | | |
| Notificações | `react-toastify` | 11.1.0 | |
| QR Code | `qrcode` | 1.5.4 (1 uso) | |
| Declaradas sem uso | `@mui/material`, `@emotion/react`, `@emotion/styled` | 0 imports em `src` | FRONT-012 |
| Estado | React Context (`AuthContext`) + `useState` locais | sem Redux/Zustand/SWR/React Query | |
| Testes | **nenhuma** | | FRONT-004 |
| Docker / CI do frontend | **nenhum** | | seção 13 |

Scripts (`package.json`): `dev`, `prebuild` (roda `scripts/check-env.mjs`), `build`, `start`, `lint` (`biome check`), `lint:fix`, `format`, `check-types` (`tsc --noEmit`), `prepare` (configura `core.hooksPath` para `.husky`).

---

## 5. Arquitetura atual

### 5.1 Visão geral

```
Navegador
  │  páginas "use client" (maioria) ── hooks de domínio ── services (fetch)
  │                                                          │ credentials: "include"
  │  window.fetch sobrescrito por fetchInterceptor           ▼
  │  (retry de GET em falha de rede; 401 → /auth/refresh → repete 1x)
  │
  ├── /api/*  ──(rewrite do Next, server→server)──►  BACKEND_URL (Spring Boot)
  ├── WebSocket direto ──► NEXT_PUBLIC_WS_URL/ws/realtime?ticket=…
  │       (ticket de uso único via POST /api/realtime/ws-ticket)
  └── Server Actions (únicas execuções no servidor Next):
          getPlacesAutocomplete / getPlaceDetails ──► Google Places (GOOGLE_MAPS_KEY)
          getRoute ──► router.project-osrm.org (servidor demo público)
  Cliente direto: https://viacep.com.br (CEP)
```

Fluxo típico: **página → hook (estado de carregamento/erro) → service (`fetch`) → `/api/*` → backend.**

### 5.2 Camadas reais

| Camada | Conteúdo | Observação |
| --- | --- | --- |
| `app/` | Grupo `(shell)` autenticado: dashboard, lançamentos, comércio (boletos, clientes, compras, frete, recomendações, capturar-nota, tabela de preço, conversão caixa, nota-fiscal-xml), notificações, acesso, backup, admin, perfil, recebimentos-cartão. Públicas: `/login`, `/landing`, `/acesso-negado`, `/dispositivo/vincular`. | O guarda de sessão fica no layout `(shell)`. O guarda de papel (`RoleGuard`/`GestorOnly`) fica em cada página. |
| `components/` | `ui` (10), `modals` (24 + subpastas), `modules` (cartões, filas, tabelas, mapa, câmera, gráficos), `forms`, `layout`, `auth`, `landing`, `acesso` | Subpastas por domínio (`nota-revisao/`, `cash-flow/`, `combined-scores/`, …) |
| `hooks/` | 23 hooks de domínio | 10 não usam `useCallback` (FRONT-010) |
| `services/` | 26 módulos (objetos/classes) com `fetch` | Sem cliente HTTP único (FRONT-009) |
| `actions/` | 2 arquivos de Server Actions | FRONT-003, FRONT-024 |
| `contexts/` | `AuthContext` | único contexto global |
| `types/` | 16 arquivos de tipos/DTOs | Tipos de domínio centralizados |
| `utils/` | formatadores, validações, `fetchInterceptor`, `httpUtils`, `sanitizeErrorMessage` | |
| `config/` | `api.ts` (URLs), `publicPages.ts` | |
| `proxy.ts` | CSP com *nonce* (convenção Next 16 para o antigo `middleware`) | |

Não existem *interceptors* no sentido Angular, nem *pipes*, *diretivas*, *guards* de rota nativos do framework ou *route handlers* (`route.ts`). Os equivalentes são `fetchInterceptor`, `AuthGuard` e `RoleGuard`.

### 5.3 Rotas

26 rotas, todas **dinâmicas** (`ƒ`) na saída do `next build`, inclusive `/login` e `/landing` (FRONT-026). Não há `loading.tsx`, `error.tsx` nem `not-found.tsx` customizados (FRONT-008). Existe só o `/_not-found` padrão do Next.

### 5.4 Gerenciamento de estado

- **Global:** apenas `AuthContext` (`isAuthenticated`, `isLoading`, `userName`, `userRoles`, `environment`, `login`, `logout`, `hasRole`).
- **Servidor/cache:** nenhuma biblioteca (SWR, React Query). Cada tela busca e guarda o resultado em `useState`, sem cache nem deduplicação entre telas.
- **Persistência local:** `localStorage` em 6 arquivos (preferência de visualização, favoritos de endereço, clientes recentes, flag de recarga) e `sessionStorage` para o rascunho de notificação. **Nenhum token.**

### 5.5 Dependências entre módulos e acoplamento

- Não foi encontrada dependência circular nos arquivos lidos. **Nenhuma ferramenta de detecção foi executada.** Os imports observados fluem página → componentes/hooks → services → `config`/`utils`/`types`.
- Acoplamento relevante:
  - **services ↔ forma do erro do backend.** Cada *service* interpreta o corpo de erro à sua maneira (FRONT-009).
  - **`config/api.ts` ↔ prefixo `/api` duplicado** (`API_BASE_URL_WITH_API_PREFIX`). Alguns controllers do backend já têm `/api` no mapeamento. A repetição é documentada no código e deve ser preservada em qualquer refatoração.
  - **`proxy.ts` ↔ `app/layout.tsx`.** O `await headers()` no layout raiz torna todas as rotas dinâmicas. Isso é necessário para o *nonce* da CSP chegar ao HTML (FRONT-026).

---

## 6. Estrutura de diretórios

```
Codigo/Front
├── docs/                         auditoria-frontend.md (anterior) + frontend/ (este documento)
├── public/                       logo/icon, 5 capturas de tela (landing), leaflet/ (3 ícones)
├── scripts/check-env.mjs         validação de variáveis no prebuild
├── src/
│   ├── actions/                  placesActions.ts, routeActions.ts   ("use server")
│   ├── app/
│   │   ├── (shell)/              layout com AuthGuard + Header + Sidebar; 20 páginas protegidas
│   │   ├── acesso-negado/  dispositivo/  landing/  login/  page.tsx
│   │   ├── layout.tsx            fontes, bootstrap-icons (CDN), AuthProvider, ToastContainer
│   │   └── globals.css
│   ├── components/ {acesso,auth,forms,landing,layout,modals,modules,ui,img}
│   ├── config/ contexts/ hooks/ services/ types/ utils/
│   └── proxy.ts
├── biome.json  next.config.ts  tsconfig.json  postcss.config.mjs
├── package.json  package-lock.json  .env.example  README.md
```

Maiores arquivos: `lancamentos/page.tsx` 979 linhas, `notificacoes/page.tsx` 960, `recomendacoes/page.tsx` 776, `acesso/page.tsx` 745, `NfSemBoletoTab.tsx` 602, `CombinedScoresCards.tsx` 593, `SendGroupingDocumentsModal.tsx` 580, `BoletosAbertosTab.tsx` 573.

---

## 7. Análise por área: arquitetura e organização

| Aspecto | Avaliação | Evidência |
| --- | --- | --- |
| Separação apresentação × regra | **Parcial.** As páginas grandes misturam estado, regra (período, composição de dados) e JSX. Há extrações boas em `nota-revisao/`, `combined-scores/`, `cash-flow/`, `client-form/`. | FRONT-011 |
| Responsabilidade dos services | **Inconsistente.** Cada método repete `try/fetch/!ok/throw/console.error`. Não existe cliente HTTP único. `getAuthHeaders()` só devolve `Content-Type`. `fetchWithAuth` só acrescenta `credentials`. Nenhum dos dois trata autenticação. | FRONT-009 |
| Reutilização | Download de *blob* via `<a download>` reimplementado em vários pontos (24 usos de `createObjectURL`). `window.open(blobUrl)` para impressão em 3 modais. | FRONT-027 |
| Padronização de nomes | Mistura de português e inglês (`CombinedScore`, `Recomendacoes`, `NotasPendentesFila`). Sufixos `*Type.ts` e `*Types.ts`. Não afeta o funcionamento. | — |
| Tipos | Centralizados em `types/`. Respostas HTTP tipadas na maioria dos services. | positivo |
| Código morto | Confirmado em FRONT-017. | |
| Dependências circulares | Nenhuma encontrada nos arquivos lidos; varredura automática não executada. | **não verificado** por ferramenta |

---

## 8. Integração com o backend

### 8.1 Organização

- **Base:** `API_BASE_URL = NEXT_PUBLIC_API_URL || "http://localhost:8080"`. Em produção o `check-env.mjs` exige caminho relativo (`/api`), então tudo passa pelo *rewrite* same-origin. O *fallback* `localhost:8080` só vale se a variável faltar (o build falha antes disso).
- **Proxy:** `next.config.ts` faz *rewrite* `/api/:path*` → `${BACKEND_URL}/:path*`, com `experimental.proxyTimeout = 300_000` (5 min) e `compress: false` (comentário cita SSE; a captura de notas já usa WebSocket).
- **Timeout no cliente:** não há. Só 2 usos de `AbortController` (`CashFlow.tsx`, `useBankBalance.ts`). Quem encerra a requisição é o proxy, em 5 min (FRONT-022).

### 8.2 Autenticação, sessão e logout

| Tema | Como é feito | Avaliação |
| --- | --- | --- |
| Armazenamento | Cookie `HttpOnly` emitido pelo backend. O frontend nunca lê nem guarda token. O cookie é first-party por causa do *rewrite*. | **Bom** |
| Envio | `credentials: "include"` em cada `fetch`. | Bom |
| Verificação | `GET /auth/me`: 200 com usuário, 200 com `null`, ou 401. | Bom |
| Renovação | Reativa: o interceptor trata 401 com `POST /auth/refresh` e repete a requisição **uma vez**. Periódica: refresh silencioso a cada 15 min (`SILENT_REFRESH_INTERVAL_MS`). Deduplicada: `pendingMeRequest` e `pendingRefreshRequest`. | **Bom** |
| Indisponibilidade | O estado `unavailable` (5xx, 429, rede) nunca desloga. A checagem tenta de novo em 2 s, 5 s e 10 s. | **Bom** |
| Logout | `POST /auth/logout` e depois `window.location.href = "/"`. Em falha de rede o logout local acontece mesmo assim. | Aceitável |
| 403 | O interceptor não reage a 403 (correto: é "sem permissão"). | Bom |
| **Troca de senha obrigatória** | **Não tratada.** | **FRONT-002** |

### 8.3 Controle de permissões

- O frontend usa `RoleGuard`/`GestorOnly` em 20 das 21 páginas do `(shell)` e filtra o menu no `Sidebar` por papel (`MANAGER`, `EMPLOYEE`). A exceção é `comercio/boletos/page.tsx`, sem guarda de papel.
- **Isso é só UX.** A proteção real está no backend, e a comparação mostrou **consistência**:
  - `SecurityConfig` aplica `hasRole("MANAGER")` a `/users/**`, `/products/**`, `/api/recommendations/**`, `/api/recebimentos-cartao/**`, `/external-operations/**` e `/api/notifications/test/**`. O restante exige `EMPLOYEE` ou `MANAGER`.
  - `@PreAuthorize("hasRole('MANAGER')")` está presente em `TransactionController` (10), `StatementController` (7), `BankBalanceController`, `BackupController`, `DashboardController`, `UserController`, `DistanceController`, `ConversaoCaixaController`, `InvoiceProductController`, `PurchaseController` (7) e outros.
  - `BilletController`, `CombinedScoreController` e `CombinedScoreCancellationController` **não** têm `@PreAuthorize`. Pelo `anyRequest()`, `EMPLOYEE` também acessa. Isso é coerente com a página `boletos` sem `RoleGuard`. **Se a intenção de negócio for restringir cobranças ao gestor, o ajuste é no backend.** Decisão de negócio (seção 16.3).

### 8.4 Endpoints utilizados × contratos do backend

Foram extraídos todos os `${API_BASE_URL}…` do frontend e comparados com os `@*Mapping` do backend.

| Resultado | Quantidade | Detalhe |
| --- | --- | --- |
| Rotas do frontend com correspondência no backend (por caminho) | quase todas | Prefixos, incluindo o `/api` duplicado onde o backend o exige, conferem. **Os verbos HTTP e os corpos de requisição/resposta não foram comparados um a um.** |
| **Incompatibilidade comprovada** | 3 rotas | `GET /api/notifications/test` (`bulkNotificationService.ts:248-255`). O backend só tem `POST /api/notifications/test/database-storage-alert`. `POST /acesso` e `POST /acesso/restore` (`userAdminService.ts`, `performBackup`/`restoreBackup`) também não existem, e o backend usa `/backup`. Os três métodos não têm chamadores, então **não há erro em runtime**, só código enganoso (FRONT-017). |
| **Incompatibilidade comprovada (contrato incompleto)** | 1 | `mustChangePassword` / `PASSWORD_CHANGE_REQUIRED` (FRONT-002). |
| **Suspeita** | 1 | `GET /billet/generate/{id}` emite boleto por `GET` (verbo não idempotente). É decisão do backend, e o frontend acompanha. Se o backend migrar para `POST`, a chamada quebra. Ver `auditoria-backend.md` (AUD-016). |
| **Não investigado** | — | Formato de erro por endpoint; paginação além do tipo `Page<T>` (`types/PagesType.ts`); *download* de arquivos grandes. |

### 8.5 Tratamento de erros, paginação, arquivos

- **Erros:** quatro estilos coexistem: mensagem do corpo (`message`/`error`/`erro`), mensagem com status HTTP, mensagem fixa e mensagem sanitizada. `sanitizeErrorMessage` só é usada em `authService` e `billetService`. Em 31 `throw new Error(...)` a mensagem inclui `response.status`. Detalhes em FRONT-009.
- **Paginação:** tipo `Page<T>` em `types/PagesType.ts`. Lançamentos pagina no servidor. Outras telas (usuários, clientes) trazem tudo e filtram no cliente (**suspeita** de problema em volume alto, não medido).
- **Upload:** `accept` e validação de tamanho existem em vários pontos (10 MB por arquivo, 50 MB no total em `SendGroupingDocumentsModal`, constante duplicada em `useUpload`, `validationUtils` e `notificacoes`). A validação real depende do backend.
- **Download:** `Blob` + `<a download>` repetido (FRONT-027).
- **Falhas de conexão:** `fetchWithNetworkRetry` repete **apenas GET** (500 ms e 1,5 s). Escritas nunca são repetidas, o que é correto.

---

## 9. Segurança

### 9.1 Quadro geral

| Controle | Estado | Evidência |
| --- | --- | --- |
| Token em `localStorage`/`sessionStorage` | **Não há** | `grep`: 26 usos de storage, nenhum de credencial. `device_token` e `auth_token` são cookies `HttpOnly`. |
| XSS (`dangerouslySetInnerHTML`, `innerHTML`, `eval`) | **Nenhum uso** | `grep` vazio (a única ocorrência de `eval` é um comentário em `proxy.ts`). |
| CSP | **Presente**, com *nonce* e `strict-dynamic` | `src/proxy.ts` |
| Cabeçalhos | HSTS (2 anos, `preload`), `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `frame-ancestors 'none'` | `next.config.ts`, `proxy.ts` |
| Segredos no código | **Nenhum** encontrado. `GOOGLE_MAPS_KEY` só é lida no servidor. Variáveis `NEXT_PUBLIC_*` são URLs. | `grep` |
| `.env` versionado | Não. Só `.env.example`. | `.gitignore` |
| Guards de rota | Existem, mas são UX (8.3) | |
| Sanitização de mensagens do backend | Parcial (`sanitizeErrorMessage` descarta HTML, stack trace e texto acima de 300 caracteres), mas só aplicada em 2 services | FRONT-009 |
| CORS | O backend permite `backendUrl` e `frontendUrl` com `allowCredentials(true)`. No fluxo `/api` o CORS não é exercido (same-origin). O WebSocket é cross-origin e usa ticket. | `SecurityConfig.java` |
| Cookie em produção | `SameSite=None` + `Secure` (hml/prod) | `application-*.properties` |
| CSRF | Desabilitado no backend (API stateless). O backend compensa com checagem de `Origin`. | `SecurityFilter.java` |
| Validação de entrada | CPF, CNPJ alfanumérico e IE com dígitos verificadores em `validationUtils`. A validação real é do backend. | positivo |

### 9.2 Problemas

- **FRONT-001**: `next@16.2.11` com advisories (inclui DoS em Server Actions, que o app usa).
- **FRONT-003**: Server Actions sem autenticação e com `placeId` não codificado.
- **FRONT-002**: conta com senha temporária fica sem caminho na UI (impacta o primeiro acesso).
- **FRONT-006**: CSP provavelmente bloqueia os tiles do mapa (**suspeita**: não observado em navegador).
- **FRONT-012** (parte de segurança): `bootstrap-icons` carregado de CDN (`layout.tsx`, com SRI), mas **nenhuma classe `bi-` é usada**. Isso alarga a CSP (`style-src-elem` e `font-src` para `cdn.jsdelivr.net`) sem benefício.

### 9.3 Observação sobre esconder UI

`RoleGuard` e o filtro do `Sidebar` não protegem dados. Os dados só ficam protegidos porque o backend os restringe (8.3). Este diagnóstico não encontrou **nenhum** caso em que o frontend seja a única barreira.

---

## 10. Qualidade e manutenção

| Aspecto | Resultado |
| --- | --- |
| Lint/format | Biome 2.5.2 configurado e funcional. **Falha no HEAD com 5 erros** (FRONT-005). |
| TypeScript | `strict: true`. `tsc --noEmit` limpo. **0 `any`, 0 `@ts-ignore`**. |
| Tipagem das respostas | Boa em geral (`types/`). `response.json()` é tipado por asserção, sem validação em runtime (sem `zod` ou similar). |
| Tratamento de erros | Heterogêneo (FRONT-009). Sem *error boundaries* (FRONT-008). |
| Efeitos e ciclo de vida | `useRealtimeSocket` limpa corretamente no *unmount*. O interceptor e o `AuthContext` usam geração para descartar respostas obsoletas. Em `useRealtimeSocket.ts:43`, `onEventRef.current = onEvent` é atribuído **durante o render**, prática que a documentação do React desaconselha. O efeito prático é pequeno. |
| Subscriptions / memory leaks | `setInterval` em 8 pontos. `acesso/page.tsx:88` usa `setInterval(checkReloadFlag, 500)` (FRONT-021). Balanço de `createObjectURL` (24) × `revokeObjectURL` (25): **sem indício de vazamento sistemático**. O vazamento afirmado na auditoria anterior (`NotasPendentesFila`) **não se reproduziu** (14.1). |
| Hooks sem memoização | FRONT-010 |
| Componentes grandes | FRONT-011 |
| Duplicação | Camada HTTP (FRONT-009), download de *blob* (FRONT-027), limite de 10 MB repetido |
| Comentários desatualizados | README (FRONT-016) e `next.config.ts` (menciona SSE de notas, hoje substituído por WebSocket) |
| `console.*` | 157 ocorrências; `alert()` em 3 (FRONT-020) |
| Código não utilizado | FRONT-017 |

---

## 11. Testes

### 11.1 Levantamento

| Tipo | Existe? |
| --- | --- |
| Unitários, componentes, services, integração, E2E | **Nenhum.** `find` não retornou `*.test.*` nem `*.spec.*`. Não há `vitest`, `jest`, `playwright` nem `cypress` em `package.json`. |
| CI do frontend | **Nenhum.** O único workflow do repositório é `.github/workflows/sync-to-public.yml`, que publica uma cópia sanitizada da `prod`. |
| Gate local | `lint-staged` está configurado, mas o *hook* que o chamaria não existe (FRONT-005). |
| Cobertura | **Não medida e não mensurável** (sem testes). Nenhum percentual é afirmado. |

### 11.2 Funcionalidades críticas sem teste

Sessão (`authService`, `AuthContext`, `fetchInterceptor`), validações de CPF/CNPJ/IE, formatação de datas e períodos, `sanitizeErrorMessage`, fluxo de emissão de NF/boleto, captura de notas via WebSocket, guardas por papel. Os defeitos FRONT-002 e FRONT-007 são do tipo que testes de contrato ou de unidade pegariam.

### 11.3 Verificações locais executadas (resultados reais)

Ver seção 19. Em resumo: `tsc` ok, `next build` ok, `biome check` com 5 erros, `npm audit` com 6 vulnerabilidades.

### 11.4 Status pós-Etapa 0

A Etapa 0 criou a infraestrutura de testes (Vitest + React Testing Library), 127 testes de caracterização nos cinco módulos listados em 11.2 como prioritários de sessão/validação/datas, e o workflow de CI do frontend. As seções 11.1 a 11.3 acima descrevem o baseline. Detalhes, limitações e pendências em FRONT-004. Cobertura continua **não medida**.

---

## 12. Performance e experiência de uso

> Distinção usada: **medido** = observado em comando executado; **oportunidade** = inferido do código, sem medição.

| Tema | Achado | Tipo |
| --- | --- | --- |
| Bundles | `next build` na cópia gerou 47 arquivos em `.next/static/chunks`, **≈ 1,9 MB de JS não comprimido no total (todas as rotas)**. Maior chunk: 227 KB. CSS principal: 73 KB. O tamanho do primeiro carregamento **por rota não foi medido** (o Turbopack deste build não imprime a tabela). | **medido** (parcial) |
| *Code splitting* | O Next divide por rota. Não há `next/dynamic` nem `lazy`. Leaflet (`Map.tsx`) e Chart.js (`cash-flow/*`) entram nos chunks das páginas que os importam. Não foi medido o ganho de carregá-los sob demanda. | oportunidade |
| Renderização | **Todas as 26 rotas são dinâmicas**, incluindo `/login` e `/landing`. Consequência de `await headers()` no layout raiz (necessário para o *nonce* da CSP). Troca consciente de segurança por cache estático, mas não há medição do custo. | **medido** (build) + oportunidade |
| Imagens | `next/image` em login, landing, vínculo de dispositivo e overlay. `public/image.png` tem 1,2 MB. O Next otimiza, mas o arquivo-fonte é grande. | oportunidade |
| Requisições seriais/redundantes | `lancamentos/page.tsx` (≈ l.99-112, bloco `fetchSummaryData`) chama receita, despesa e saldo **em série** com `await`. `getAllCategories()` roda a cada mudança de filtro/página (≈ l.114-125). | **comprovado** no código (impacto de tempo não medido) |
| Cache | Não há (sem SWR/React Query). Cada tela rebusca ao montar. | oportunidade |
| Listagens grandes | Usuários e clientes: lista completa e filtro no cliente. Não há virtualização. | suspeita |
| Atualizações de componentes | Só 10 `useMemo` e 0 `memo`. Impacto não perfilado. | oportunidade |
| Feedback de carregamento | Há *spinners*, `SkeletonTableLoading`, `GameLoadingOverlay` e toasts. Sem `loading.tsx` do Next. | parcialmente bom |
| Erros ao usuário | `toast` na maior parte, mas `alert()` em 3 pontos (FRONT-020). Mensagens variam por tela (FRONT-009). | |
| Responsividade | Tailwind com breakpoints (`md:`). Sidebar com menu móvel e tratamento de `translate` para não quebrar `position: fixed`. **Não testado em dispositivo.** | não verificado |
| Acessibilidade | 78 usos de `aria-*`, 0 de `role="dialog"`/`aria-modal`, 22 `key={i…}`, 1 erro a11y do Biome (FRONT-023). | **comprovado** (estático) |

---

## 13. Dependências e infraestrutura

### 13.1 Dependências

| Item | Resultado |
| --- | --- |
| Lockfile | `package-lock.json` presente. `npm ci` instalou 169 pacotes. |
| `npm audit` | **6 vulnerabilidades (1 crítica, 3 altas, 2 moderadas)**: `next` (crítica; mais de uma dezena de advisories, ver FRONT-001), `sharp` (alta), `nanoid` (alta), `source-map-js` (alta), `semver` e `baseline-browser-mapping` (moderadas). A saída diz "fix available via `npm audit fix`". Nenhuma correção foi aplicada. |
| `npm outdated` | Disponíveis dentro do intervalo declarado: `next` 16.5.3, `chart.js` 4.6.3, `react-toastify` 11.2.0, `tailwindcss` 4.3.5, `@biomejs/biome` 2.6.11. Saltos de *major* (não aplicar sem análise): `react-chartjs-2` 6, `lucide-react` 1.x, `typescript` 7, `@types/node` 26, `@mui/material` 9. |
| Sem uso | `@mui/material`, `@emotion/react`, `@emotion/styled` (0 imports). |
| Mal classificadas | `leaflet`, `react-leaflet`, `@types/leaflet` em `devDependencies`, mas importadas em tempo de execução por `Map.tsx`. `@types/qrcode` em `dependencies`. (FRONT-012) |
| `overrides` | `next → postcss ^8.5.18` e `sharp ^0.35.3`. O `audit` ainda aponta `sharp` vulnerável (versão resolvida ≤ 0.35.5-rc.1). |
| Redundância | Duas bibliotecas de ícones (`lucide-react` e `react-icons`). Impacto pequeno (4 imports de `react-icons`). |

### 13.2 Configuração e ambientes

- **Variáveis** (`.env.example`): `BACKEND_URL`, `NEXT_PUBLIC_API_URL`, `NEXT_PUBLIC_WS_URL`, `NEXT_PUBLIC_PAREAMENTO_URL`, `NEXT_PUBLIC_LINK_PLANILHA_NOTINHAS`, `GOOGLE_MAPS_KEY`, `NEXT_PUBLIC_LINK_PLANILHA_LISTAS_MAIORES`. Todas as variáveis lidas em `src/` estão documentadas.
- **`scripts/check-env.mjs`** (rodado no `prebuild`) falha o build se faltar `NEXT_PUBLIC_API_URL` ou `BACKEND_URL`. Em produção também falha se `NEXT_PUBLIC_API_URL` não for relativa, se `BACKEND_URL` não for `https://` ou se `NEXT_PUBLIC_WS_URL` (quando definida) não for `wss://`. **Ponto positivo.**
- **`NEXT_PUBLIC_WS_URL` é opcional em produção**, e o hook cai em `ws://localhost:8080` (FRONT-015).
- **Proxy:** *rewrite* por `BACKEND_URL` (seção 8.1).
- **LOCAL / HML / PROD:** o frontend não tem arquivos por ambiente. Ele depende só das variáveis. O backend tem `application-{hml,prod}.properties`. O `AuthUser` traz `environment`, exibido na UI.
- **`next.config.ts`** traz um IP de rede local (`allowedDevOrigins: ["192.168.100.68"]`) commitado. Só afeta `next dev` (FRONT-025).

### 13.3 Build, hospedagem e CI/CD

| Tema | Situação |
| --- | --- |
| Build | `npm run build` (Next + Turbopack). **Passou** na cópia, com variáveis fictícias. |
| Docker / Railway / Vercel do frontend | **Nenhum arquivo versionado** (`Dockerfile`, `railway.json` e `docker-compose.yml` existem só em `Codigo/Back`). |
| Hospedagem | **Não verificado.** O README afirma Vercel (`README.md:296-305`), enquanto comentários do código citam Railway. O backend usa Railway. Sem acesso aos painéis, **não há evidência de qual é a real.** Isso muda a avaliação do FRONT-001 (cada plataforma tem comportamento de cache e imagens diferente). |
| CI/CD do frontend | **Não existe.** O único workflow (`sync-to-public.yml`) publica na `prod` uma cópia sanitizada no repositório público `marcosffp/hortifruti-portfolio`. Não roda `tsc`, `biome` nem build. |
| Source maps | **Não expostos no build local.** `find .next/static -name '*.map'` → 0 arquivos, 0 referências `sourceMappingURL` nos chunks, e `next.config.ts` não define `productionBrowserSourceMaps`. Vale só para a cópia local. O build real da hospedagem não foi inspecionado. |
| Monitoramento de erros | Nenhum SDK (`sentry`, `datadog` etc.) encontrado em `src` nem em `package.json`. Erros de produção só vão ao console do navegador. |

---

## 14. Pontos positivos

| # | Ponto | Evidência |
| --- | --- | --- |
| 1 | **Modelo de sessão com três estados** (`authenticated`/`unauthenticated`/`unavailable`). Indisponibilidade do backend nunca vira logout. Deduplicação de `me()` e `refresh()`. Geração para descartar respostas obsoletas. | `authService.ts:46-64`, `AuthContext.tsx:61-141` |
| 2 | **Interceptor conservador:** 401 → refresh → repete **uma** vez. Não reage a 403. Só repete **GET** em falha de rede (não duplica escrita). | `fetchInterceptor.ts` |
| 3 | **CSP com *nonce* + `strict-dynamic`**, `style-src` separado em elemento e atributo, `frame-ancestors 'none'`, `base-uri`, `form-action`. | `proxy.ts` |
| 4 | **Cabeçalhos de segurança** (HSTS preload, nosniff, X-Frame-Options, Referrer-Policy). | `next.config.ts` |
| 5 | **Tokens fora do JavaScript** (cookies `HttpOnly`). Chave do Google só no servidor. | `grep`, `placesActions.ts` |
| 6 | **`check-env.mjs`** falha o build em configuração insegura (URL não relativa, `http://`, `ws://`). | `scripts/check-env.mjs` |
| 7 | **TypeScript estrito**, 0 `any`, 0 `@ts-ignore`, `tsc` limpo, build limpo. | seção 19 |
| 8 | **`useRealtimeSocket`**: ticket de uso único, *backoff* exponencial com teto (30 s), limpeza no *unmount*, tolerância a mensagem inválida. | `useRealtimeSocket.ts` |
| 9 | **Validações de documento** (CPF, CNPJ alfanumérico, IE) no cliente. | `validationUtils.ts` |
| 10 | **Autorização real no backend**, coerente com o que o frontend esconde (8.3). | `SecurityConfig.java`, `@PreAuthorize` |
| 11 | **Sem XSS evidente**: nenhum `dangerouslySetInnerHTML`/`innerHTML`; React escapa a saída. | `grep` |
| 12 | **Documentação de intenção no código** (comentários explicam o porquê, como o `/api` duplicado e o Safari/first-party). | `config/api.ts`, `next.config.ts` |
| 13 | **Organização em subpastas por domínio** onde houve refatoração (`nota-revisao/`, `combined-scores/`, `cash-flow/`, `client-form/`). | árvore de `components/` |

### 14.1 Reconciliação com a auditoria anterior (`docs/auditoria-frontend.md`)

O commit citado pela auditoria (`4b9d735d`) **não existe neste repositório**, então não foi possível fazer `git diff` entre as duas fotografias. Cada afirmação foi revalidada contra o HEAD atual.

| Afirmação anterior | Estado hoje |
| --- | --- |
| FE-001 sem tela de troca de senha temporária | **Reproduzido.** 0 ocorrências de `mustChangePassword`/`PASSWORD_CHANGE_REQUIRED` em `src`. O filtro do backend continua exigindo o fluxo. → FRONT-002 |
| FE-002 Server Actions públicas | **Reproduzido.** → FRONT-003 |
| FE-003 sem testes e sem CI | **Reproduzido.** → FRONT-004 |
| "Husky + `biome check` em pre-commit é o único gate" | **Não reproduzido.** `.husky/` não existe no repositório. → FRONT-005 |
| FE-004 CSP × tiles OSM | **Reproduzido por leitura** (`img-src` sem o domínio; `Map.tsx:75`). Efeito não visto em navegador. → FRONT-006 |
| FE-005 datas UTC | **Reproduzido** e medido com `node` em `America/Sao_Paulo`. → FRONT-007 |
| FE-006 sem *error boundaries* | **Reproduzido.** → FRONT-008 |
| FE-009 hooks recriam funções | **Parcialmente.** 13 dos 23 hooks usam `useCallback` (112 usos). 10 não usam. Os que não usam continuam forçando supressões. → FRONT-010 |
| FE-012 MUI/Emotion sem uso | **Reproduzido.** 0 imports. |
| `biome check` com 1 erro | **Hoje são 5 erros.** → FRONT-005 |
| `NotasPendentesFila` cria `ObjectURL` sem revogar (FE-019) | **Não reproduzido.** Há `revokeObjectURL` em `NotasPendentesFila.tsx:115`. |
| 30.688 linhas / 224 arquivos | Hoje 33.886 linhas / 240 arquivos `.ts/.tsx` (a definição de contagem pode diferir). |
| `lancamentos` 979 linhas, `notificacoes` 864 | `lancamentos` 979 (igual). `notificacoes` hoje 960. |

---

## 15. Problemas classificados por prioridade

**Total: 27 achados. P0: 0 · P1: 4 · P2: 8 · P3: 15.**

Não há P0. Nenhum segredo foi exposto e nenhuma falha de autorização atribuível ao frontend foi encontrada.

### Índice

| ID | Prio. | Categoria | Título | Confiança |
| --- | --- | --- | --- | --- |
| FRONT-001 | P1 | Dependências/segurança | `next@16.2.11` com advisories no lockfile | Comprovado |
| FRONT-002 | P1 | Contrato com backend | Fluxo de troca de senha temporária inexistente **(implementado no frontend na Etapa 2; falta validação ponta a ponta)** | Comprovado |
| FRONT-003 | P1 | Segurança | Server Actions do Google Places sem autenticação **(sessão e `place_id` tratados na Etapa 2)** | Comprovado (exploração não testada) |
| FRONT-004 | P1 | Testes | Sem testes e sem CI **(Etapa 0 implementada localmente; CI pendente de execução no GitHub)** | Comprovado |
| FRONT-005 | P2 | Qualidade | Hook de pré-commit inexistente e `biome check` vermelho **(corrigido localmente na Etapa 0)** | Comprovado |
| FRONT-006 | P2 | Contrato/infra | CSP bloqueia tiles do OpenStreetMap | Suspeita (leitura de código) |
| FRONT-007 | P2 | Correção | Datas `YYYY-MM-DD` interpretadas como UTC | Comprovado |
| FRONT-008 | P2 | Resiliência | Sem *error boundaries* | Comprovado |
| FRONT-009 | P2 | Arquitetura | Camada HTTP duplicada e erros heterogêneos | Comprovado |
| FRONT-010 | P2 | Estado | Hooks sem memoização e supressões do Biome | Comprovado |
| FRONT-011 | P2 | Manutenção | Páginas de 600–980 linhas misturando camadas | Comprovado |
| FRONT-012 | P2 | Dependências | Dependências sem uso, mal classificadas e CDN inútil | Comprovado |
| FRONT-013 | P3 | Conteúdo | Estatísticas e funcionalidades sem fonte na *landing* | Comprovado |
| FRONT-014 | P3 | Correção | Dados de apresentação fabricados | Comprovado |
| FRONT-015 | P3 | Configuração | WebSocket com *fallback* para `localhost` e reconexão infinita | Comprovado |
| FRONT-016 | P3 | Documentação | README obsoleto | Comprovado |
| FRONT-017 | P3 | Limpeza | Código morto e chamadas a rotas inexistentes | Comprovado |
| FRONT-018 | P3 | Arquitetura | `window.fetch` substituído globalmente | Comprovado |
| FRONT-019 | P3 | Correção | `login` retorna sucesso sem sessão confirmada | Comprovado |
| FRONT-020 | P3 | Logs/UX | 157 `console.*` e 3 `alert()` | Comprovado |
| FRONT-021 | P3 | Estado | `localStorage` sem proteção e *polling* de 500 ms | Comprovado |
| FRONT-022 | P3 | Desempenho | Sem cancelamento/timeout; chamadas seriais | Comprovado (impacto não medido) |
| FRONT-023 | P3 | Acessibilidade | Falhas de a11y | Comprovado (estático) |
| FRONT-024 | P3 | Qualidade | Server Actions com retorno inconsistente e OSRM público | Comprovado |
| FRONT-025 | P3 | Configuração | Dados de negócio e IP de dev no código | Comprovado |
| FRONT-026 | P3 | Desempenho | Todas as rotas dinâmicas | Comprovado (custo não medido) |
| FRONT-027 | P3 | Duplicação | Download/impressão de *blob* reimplementado | Comprovado |

### Detalhamento

#### FRONT-001 — `next@16.2.11` com advisories no lockfile (P1)

| Campo | Descrição |
| --- | --- |
| Categoria | Dependências / segurança |
| Localização | `package-lock.json` (`node_modules/next` → 16.2.11); `package.json` (`"next": "^16.2.10"`) |
| Problema | O lockfile resolve uma versão do Next afetada por advisories publicados. |
| Evidência | `npm audit` (cópia no scratchpad): `next 9.5.6-canary.0 – 10.0.7 \|\| 14.3.0-canary.0 – 15.5.23 \|\| 15.6.0-canary.0 – 16.4.4`, severidade **crítica**, com mais de uma dezena de advisories (RCE em otimização de imagem com AVIF/SVG, RCE em `next/og`, DoS em Server Actions `GHSA-p3m5-59mp-jv5r`, envenenamento de cache SSG/ISR, SSRF em otimização de imagem, injeção de resposta entre clientes em auto-hospedagem, entre outros). `npm outdated`: `next` current 16.2.11, **wanted 16.5.3**, dentro do intervalo `^16`. Também há `sharp` (alta), `nanoid` (alta), `source-map-js` (alta), `semver` e `baseline-browser-mapping` (moderadas). |
| Impacto | Depende da aplicabilidade de cada advisory. Pelo código, **são relevantes**: DoS em Server Actions (o app tem 2 arquivos de Server Actions) e os advisories de cache/self-hosting (se hospedado fora da Vercel). **Pouco prováveis**: os que exigem `use cache`, `next/og`, Windows ou imagens SVG/AVIF, já que o app não usa `use cache`, `next/og` nem SVG. A exploração **não foi testada**. |
| Recomendação | Atualizar `next` para a versão corrigida mais recente do mesmo *major* e `npm audit fix` para as transitivas. Rodar `tsc`, `biome` e build e testar manualmente as rotas críticas. Avaliar cada advisory contra a plataforma real. |
| Dependência | **Infraestrutura** (plataforma de hospedagem não verificada) e **decisão de equipe** de atualizar. Nenhuma atualização foi feita nesta etapa. |

**Status pós-Etapa 5 (implementado localmente, não commitado):** `next` **16.2.11 → 16.5.3** (mesma linha `^16`, sem migração de major; `package.json` agora `^16.5.3`). Transitivas corrigidas no lockfile: `sharp` 0.35.3 → 0.35.6 (override também `^0.35.6`), `semver` 7.8.5 → 7.8.6, `baseline-browser-mapping` 2.10.42 → 2.11.45. `npm audit`: **0 vulnerabilidades** (antes, nesta máquina: 4 — 1 crítica, 1 alta, 2 moderadas; as 6 do diagnóstico original incluíam também `nanoid` e `source-map-js`, que hoje não aparecem; **não foi investigado** em qual etapa deixaram de aparecer). Sem mudança de código necessária; tipos, Biome, 837 testes e build passam. **Limite:** a aplicabilidade de cada advisory à plataforma real continua **não verificada** (hospedagem Vercel × Railway sem confirmação); a correção é a versão do pacote, não uma mitigação de infraestrutura. Ver 26.2.

#### FRONT-002 — Fluxo de troca de senha temporária inexistente (P1)

| Campo | Descrição |
| --- | --- |
| Categoria | Contrato com backend |
| Localização | `services/authService.ts:11-17` (`AuthUser` sem `mustChangePassword`); `services/userService.ts:74` (`updateUser` → `PUT /users`, **sem chamadores**); `services/userAdminService.ts:82-120`; backend `SecurityFilter.java` (≈ l.105-124 e `isPasswordChangeAllowedPath` l.170-176), `dto/user/AuthUserResponse.java:11`, `InitialDataService.java` (cria o admin com `mustChangePassword`). |
| Problema | O backend marca contas criadas por *bootstrap* com `mustChangePassword = true` e, enquanto isso valer, responde **403** `{"code":"PASSWORD_CHANGE_REQUIRED"}` a qualquer rota exceto `GET /auth/me` e `PUT /users` (exatamente `/users`, método PUT). O frontend não declara o campo, não reconhece o código e nenhum componente chama `PUT /users`. |
| Evidência | `grep -rniE 'mustChangePassword\|PASSWORD_CHANGE_REQUIRED' src` → **0 resultados**. A única tela de senha é `acesso/editar/[id]`, que chama `PUT /users/{id}`. O filtro só libera a URI `/users` exata, então essa chamada também recebe 403. |
| Impacto | Uma conta com senha temporária entra no `(shell)` e todas as chamadas falham com 403 e mensagem genérica. Primeiro acesso a um ambiente novo exige chamada manual à API. A UI falha em silêncio. |
| Recomendação | Incluir `mustChangePassword` em `AuthUser`/`AuthContext`. Quando verdadeiro, redirecionar para uma tela de troca que use `PUT /users`. Tratar `PASSWORD_CHANGE_REQUIRED` no interceptor como *fallback*. |
| Dependência | **Backend** (contrato já existe, mas o corpo esperado de `PUT /users` e a regra de quem pode usá-lo devem ser conferidos). A ordem de execução do `bootstrap` em produção não foi verificada. |

**Status pós-Etapa 2 (implementado localmente, não commitado):** `AuthUser.mustChangePassword`, estado no `AuthContext`, bloqueio no `AuthGuard`, tela `/trocar-senha` (`PUT /users` com `{ username, password }`), fallback no interceptor para o 403 `PASSWORD_CHANGE_REQUIRED` e retorno ao `/login` depois da troca (o backend derruba todas as sessões da conta). Coberto por testes com `fetch` simulado. **Não foi validado contra um backend em execução.** Limitações do backend em `ETAPA_2_CONTRATOS_FRONTEND_BACKEND.md`, seção 6.5. O item só deve ser considerado fechado depois dessa validação. O método `userService.updateUser` citado acima foi substituído por `changeOwnPassword`.

#### FRONT-003 — Server Actions do Google Places sem autenticação (P1)

| Campo | Descrição |
| --- | --- |
| Categoria | Segurança |
| Localização | `actions/placesActions.ts` (`getPlacesAutocomplete` l.16-46, chave l.22; `getPlaceDetails` l.48-101, chave l.50, `placeId` cru l.56); `proxy.ts` (`matcher`). |
| Problema | Server Actions são *endpoints* POST. As duas ações usam `GOOGLE_MAPS_KEY` sem verificar sessão. O `proxy.ts` só aplica CSP e não faz autenticação. `getPlaceDetails` interpola `placeId` **sem** `encodeURIComponent`: `…place_id=${placeId}&fields=…&key=…`. |
| Evidência | Leitura direta do código. Não há leitura de cookie nem chamada a `/auth/me` nas ações. Um `placeId` contendo `&fields=…` altera os campos consultados (e cobrados). |
| Impacto | Quem conseguir invocar a ação (o ID costuma estar nos chunks JS públicos) pode consumir cota e crédito da chave. **A exploração não foi testada**, por regra desta etapa. |
| Recomendação | Validar sessão dentro da ação (cookie → backend) ou encaminhar por um endpoint do backend. Aplicar `encodeURIComponent(placeId)`, limitar o tamanho de `input` e considerar *rate limit*. Restringir a chave por referrer/API no console do Google. |
| Dependência | **Infraestrutura** (restrições da chave no Google Cloud não verificadas) e eventualmente **backend** (se a consulta passar por ele). |

**Status pós-Etapa 5:** além da sessão, validação e limites da Etapa 2, as três ações agora validam faixa de coordenadas (`|lat|≤90`, `|lng|≤180`), recusam redirecionamentos (`redirect: "error"`), checam `response.ok`, validam o formato da resposta externa (previsões e pontos de rota) e não registram o objeto de erro bruto (a URL com `GOOGLE_MAPS_KEY` não chega aos logs). **Segue pendente (infra/backend):** limite de uso por usuário e restrição da chave no Google Cloud (26.3 e 26.9).

**Status pós-Etapa 2 (implementado localmente, não commitado):** as três Server Actions (`getPlacesAutocomplete`, `getPlaceDetails`, `getRoute`) confirmam a sessão no backend (`GET /auth/me` com o cookie do chamador, falha fechada) antes de usar a chave do Google ou o OSRM; `place_id` é validado e codificado; entradas são limitadas. **Não resolvido:** limite de uso (*rate limit*) por usuário autenticado e restrição da chave no Google Cloud. A versão do Next.js (`FRONT-001`, que inclui um advisory de DoS em Server Actions) segue aberta.

#### FRONT-004 — Sem testes e sem CI (P1)

| Campo | Descrição |
| --- | --- |
| Categoria | Testes |
| Localização | Repositório (`package.json`, `.github/workflows/`) |
| Problema | Nenhum teste, nenhum *runner*, nenhum pipeline que rode `tsc`, `biome` ou build do frontend. |
| Evidência | `find` por `*.test.*`/`*.spec.*` → vazio. `package.json` sem `vitest`/`jest`/`playwright`. Só existe `sync-to-public.yml`. |
| Impacto | Regressões em sessão, validações, datas e guardas só aparecem em uso real. FRONT-002 e FRONT-007 são defeitos desse tipo. |
| Recomendação | Vitest + Testing Library para `authService`, `fetchInterceptor`, `validationUtils`, `dateUtils`, `AuthContext`. Playwright para login e fluxos críticos. Workflow de CI com `check-types`, `lint`, testes e `build`. Começar por testes de caracterização. |
| Dependência | Nenhuma de negócio. Para E2E, depende de ambiente de teste do backend (**infraestrutura**). |

**Status pós-Etapa 0 (implementado localmente, não commitado):**

- Vitest 4 + React Testing Library + `@testing-library/jest-dom` em `jsdom` (`vitest.config.ts`, `src/test/`). Scripts `npm test` e `npm run test:watch`.
- **127 testes** de caracterização em 5 módulos: `authService` (34), `fetchInterceptor` (30), `AuthContext` (19), `validationUtils` (31) e `dateUtils` (13). Um teste adicional do overlay do `CombinedScoreImagesModal` (9) foi incluído na revisão de fechamento, totalizando **136**.
- Workflow `.github/workflows/frontend-ci.yml`, independente de `sync-to-public.yml`: `npm ci` → `check-types` → `lint` → `test` → `build`, em Node 22, com variáveis `.invalid`.
- Validação **local**, incluindo um container Linux com Node 22 / npm 10. **A CI ainda não foi executada no GitHub.** O workflow roda em todo PR (sem filtro `paths`, para o check existir também em PRs só de backend). Para ser obrigatória, falta marcar o job `Tipos, lint, testes e build` como *required status check* na proteção de branch, depois da primeira execução.
- **Limitações:** os testes fixam o comportamento atual, inclusive o incorreto. Não há cobertura medida nem mínima configurada. Não há testes de páginas, serviços de domínio, hooks de dados, Server Actions nem E2E.
- ~~Pendente: `getWeekInterval().end`~~ **Resolvido na Etapa 3** (FRONT-007): o teste `[comportamento atual, incorreto]` foi substituído por testes do comportamento correto. Na verdade o fim saía na **segunda-feira** em Brasília e no domingo em UTC (ver seção 22.2).

#### FRONT-005 — Hook de pré-commit inexistente e `biome check` vermelho (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Qualidade |
| Localização | `package.json` (`"prepare": "cd ../.. && git config core.hooksPath .husky"`, `lint-staged`); `.husky/` ausente; `PurchaseFilesTable.tsx:151`; `PurchaseClientField.tsx:3`; `CombinedScoreCard.tsx`; `CombinedScoreImagesModal.tsx:171`. |
| Problema | O script `prepare` aponta `core.hooksPath` para `.husky`, mas **o diretório não está versionado** (`git ls-files` não lista nada com `husky`). Ninguém tem o gate de `biome check --write` que o `lint-staged` descreve. Resultado: o HEAD não passa em `biome check`. |
| Evidência | `git ls-files \| grep -i husky` → vazio. `git config --get core.hooksPath` → vazio. `biome check` → **5 erros**: 2 de formatação (`CombinedScoreCard.tsx`, `PurchaseFilesTable.tsx`), 1 `organizeImports` (`PurchaseClientField.tsx:3`), 1 `useExhaustiveDependencies` (`PurchaseFilesTable.tsx:151`, falta `dayKey`) e 1 `useSemanticElements` (`CombinedScoreImagesModal.tsx:171`). |
| Impacto | O padrão de código deriva. O erro de dependência é um *stale closure* potencial real. |
| Recomendação | Versionar `.husky/pre-commit` (ou remover `prepare` e `lint-staged` se a decisão for CI-only). Corrigir os 5 erros num PR separado. |
| Dependência | Decisão da equipe (hook local vs CI). Idealmente atrelada ao FRONT-004. |

**Status pós-Etapa 0 (implementado localmente, não commitado):**

- Os 5 erros do Biome foram corrigidos de forma pontual (sem formatação global nem supressões novas): formatação de `CombinedScoreCard.tsx` e `PurchaseFilesTable.tsx`; ordem de imports em `PurchaseClientField.tsx`; `dayKey` movida para fora do componente em `PurchaseFilesTable.tsx` (função pura, sem mudança de comportamento); overlay de `CombinedScoreImagesModal.tsx` trocado de `<div role="button">` para `<button type="button">`. `biome check` passa.
- Configuração quebrada removida: `prepare`, `husky` e `lint-staged` saíram do `package.json`. Decisão: o repositório é um monorepo, e um hook na raiz bloquearia commits de quem só altera o backend. **A CI é o mecanismo obrigatório de validação.** Não há hooks locais.

#### FRONT-006 — CSP bloqueia os tiles do OpenStreetMap (P2, suspeita)

| Campo | Descrição |
| --- | --- |
| Categoria | Contrato/infra |
| Localização | `proxy.ts` (`img-src 'self' data: blob:`); `components/modules/Map.tsx:73-75` (`https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png`). |
| Problema | A CSP é aplicada a todas as rotas (exceto `api`, estáticos e `favicon`) e `img-src` não lista o domínio dos tiles. |
| Evidência | Leitura de código. **Efeito não observado em navegador** (sem execução). |
| Impacto | Mapa do cálculo de frete provavelmente sem imagem de fundo (marcadores e rota sobre fundo vazio). |
| Recomendação | Acrescentar `https://*.tile.openstreetmap.org` ao `img-src` (ou servir tiles próprios) e confirmar no console do navegador em `/comercio/frete`. Observar também os termos de uso do OSM para tiles públicos. |
| Dependência | Nenhuma. Confirmar se alguma camada de CDN/proxy altera a CSP em produção (**não verificado**). |

**Status pós-Etapa 5: CONFIRMADO e corrigido.** O diagnóstico era uma suspeita por leitura; agora há evidência: com a CSP anterior (`img-src 'self' data: blob:`), um `Image` com `https://a.tile.openstreetmap.org/...` é bloqueado pelo Chrome. `img-src` ganhou **somente** `https://*.tile.openstreetmap.org`. Teste de navegador (`e2e/seguranca.spec.ts`) prova que o tile carrega sem violação e que outra origem de imagem é bloqueada. **Limite:** o tile foi respondido por `page.route` (nenhuma chamada real ao OSM); o mapa de `/comercio/frete` não foi aberto de ponta a ponta.

#### FRONT-007 — Datas `YYYY-MM-DD` interpretadas como UTC (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Correção |
| Localização | `app/(shell)/comercio/recomendacoes/page.tsx:81, 94, 105, 296, 370, 382` |
| Problema | `new Date("YYYY-MM-DD")` é interpretado como UTC. Em UTC-3, `toLocaleDateString` mostra o dia anterior. `new Date().toISOString().slice(0,10)` devolve a data **UTC**, que passa para o dia seguinte depois das 21h em Brasília. |
| Evidência | Reproduzido: `TZ=America/Sao_Paulo node -e 'new Date("2026-12-17").toLocaleDateString("pt-BR")'` → `16/12/2026`. E `new Date("2026-12-17T23:30:00-03:00").toISOString().slice(0,10)` → `2026-12-18`. |
| Impacto | O gestor pode ler a previsão ou recomendação do dia errado. |
| Recomendação | Utilitário único `parseLocalDate("YYYY-MM-DD")` e `formatLocalISODate(Date)` em `utils/dateUtils.ts`, com testes em `America/Sao_Paulo`. |
| Dependência | Backend com a mesma classe de erro (ver `auditoria-backend.md`). Coordenar o formato trafegado. |

**Status pós-Etapa 3 (implementado localmente, não commitado): corrigido no frontend.** `utils/dateUtils.ts` separa três tipos de valor (data civil, hora de parede de Brasília, instante) e calcula "hoje", mês e semana no calendário de Brasília, sem depender do fuso do dispositivo. 22 pontos de uso corrigidos (seção 22.2). Suíte passa em `America/Sao_Paulo` e em UTC. **Não resolvido:** a mesma classe de erro no backend (fora do escopo) e a regra de negócio da semana (sábado × domingo).

#### FRONT-008 — Sem *error boundaries* (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Resiliência |
| Localização | `src/app/` |
| Problema | Não existem `error.tsx`, `global-error.tsx`, `not-found.tsx` nem `loading.tsx`. |
| Evidência | `find src -name error.tsx -o -name not-found.tsx -o -name loading.tsx -o -name global-error.tsx` → vazio. O build só lista `/_not-found` padrão. |
| Impacto | Uma exceção de renderização derruba a árvore sem tela de recuperação (ex.: `JSON.parse` de `localStorage` corrompido, ver FRONT-021). |
| Recomendação | `app/error.tsx`, `app/(shell)/error.tsx` (com `reset`), `global-error.tsx` e `not-found.tsx`. |
| Dependência | Nenhuma. |

**Status pós-Etapa 5.2 (implementado localmente, não commitado):** criados `app/error.tsx`, `app/(shell)/error.tsx`, `app/global-error.tsx` e `app/not-found.tsx` (sem `style` inline, compatíveis com a CSP sem `unsafe-inline`), com mensagens fixas por tipo de falha (`utils/uiError.ts`: sessão, permissão, backend, inesperado), nunca o texto do erro. A **causa** do crash do dashboard também foi corrigida: `bankBalanceService` e `dashboardService` devolviam o JSON sem validar o formato. Testes: 9 unitários + 8 de navegador (500, 503, 403, 401 sem laço, 2xx fora do contrato, rede, recuperação, erro de renderização forçado, 404). Ver 28.6.

#### FRONT-009 — Camada HTTP duplicada e erros heterogêneos (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Arquitetura |
| Localização | `services/*` (26 arquivos), `utils/httpUtils.ts`, `utils/sanitizeErrorMessage.ts` |
| Problema | Cada método repete `try / fetch / !response.ok / throw / console.error`. Não há cliente HTTP único. `getAuthHeaders()` só devolve `Content-Type`. `fetchWithAuth` só acrescenta `credentials`. |
| Evidência | 141 `fetch(`, 126 `!response.ok`, 129 `throw new Error` em `services/`. Desses, 31 incluem `response.status` no texto. `sanitizeErrorMessage` é usada só em `authService` e `billetService`. Mensagens fixas como `"Erro ao buscar produtos agrupados"` descartam o corpo do backend (`groupedProductsService.ts:22,43,58,73`). |
| Impacto | O usuário vê, conforme a tela, texto do backend, texto com status ou texto genérico. Mensagens do backend que orientam o usuário podem não chegar. Alto custo de manutenção a cada mudança de contrato. |
| Recomendação | Cliente único `apiClient.request<T>()`: base URL, `credentials`, JSON/Blob/FormData, extração padronizada do erro (`message`/`error`/`erro` + `sanitizeErrorMessage`) e `AbortSignal`. Migrar um *service* por vez, preservando URLs e mensagens já corretas. |
| Dependência | **Backend**: padronizar o formato do corpo de erro facilita a migração. |

**Status pós-Etapa 2 (parcial):** criado `src/utils/httpError.ts` (`ApiError`, `readApiError`, `readErrorMessage`) e migrados cerca de 55 pontos, incluindo as 5 funções locais duplicadas. O cliente HTTP único **não** foi criado; ainda restam leituras de corpo próprias (lista em `ETAPA_2_CONTRATOS_FRONTEND_BACKEND.md`, seção 5.5).

#### FRONT-010 — Hooks sem memoização e supressões do Biome (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Estado / ciclo de vida |
| Localização | `hooks/`: `useBillet`, `useBulkNotificationSend`, `useConversaoCaixa`, `useInvoice`, `useReport`, `useStatementImport`, `useTransaction`, `useUpload` (0 `useCallback`; `useCountUp` e `useRealtimeSocket` também, mas não expõem funções de dados). Supressões em `lancamentos/page.tsx` e em abas de boletos. |
| Problema | Funções recriadas a cada render e um único `isLoading`/`error` por hook (chamadas concorrentes se sobrescrevem). As páginas compensam com `biome-ignore lint/correctness/useExhaustiveDependencies`. |
| Evidência | `grep -c useCallback hooks/*.ts` (10 arquivos com 0). 11 supressões de `useExhaustiveDependencies`. Comentário em `lancamentos/page.tsx`: "getTotalRevenue/… are recreated on every render by useTransaction and are not part of the fetch identity". |
| Impacto | Risco de *stale closure* e de efeitos que não reagem a mudanças reais. As supressões escondem erros futuros. |
| Recomendação | `useCallback` nos métodos expostos ou migração para um *data hook* (SWR/React Query), com estado de carregamento por operação. Remover as supressões ao fim. |
| Dependência | Nenhuma. Decisão de adotar biblioteca de dados é da equipe. |

#### FRONT-011 — Páginas de 600–980 linhas misturando camadas (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Manutenção |
| Localização | `lancamentos/page.tsx` (979), `notificacoes/page.tsx` (960), `recomendacoes/page.tsx` (776), `acesso/page.tsx` (745), `NfSemBoletoTab.tsx` (602), `CombinedScoresCards.tsx` (593), `SendGroupingDocumentsModal.tsx` (580), `BoletosAbertosTab.tsx` (573) |
| Problema | Estado, regra de negócio, chamadas de dados e JSX no mesmo componente. |
| Evidência | Contagem de linhas (`wc -l`) e leitura de `lancamentos/page.tsx`. |
| Impacto | Difícil testar e revisar. Alterações pequenas tocam arquivos grandes. O tamanho sozinho não é o problema; o impacto é a mistura de responsabilidades. |
| Recomendação | Extrair por responsabilidade (resumo, filtros, tabela, modais) e mover a regra para funções puras e hooks testáveis. Não dividir só por tamanho. |
| Dependência | Idealmente depois de FRONT-004 (testes de caracterização). |

#### FRONT-012 — Dependências sem uso, mal classificadas e CDN inútil (P2)

| Campo | Descrição |
| --- | --- |
| Categoria | Dependências |
| Localização | `package.json`; `app/layout.tsx:35-40`; `proxy.ts` (`style-src-elem`, `font-src`) |
| Problema | (a) `@mui/material`, `@emotion/react` e `@emotion/styled` sem import algum. (b) `leaflet`, `react-leaflet` e `@types/leaflet` em `devDependencies`, mas usados em tempo de execução. (c) `@types/qrcode` em `dependencies`. (d) `bootstrap-icons` via CDN no `<head>` sem uso (nenhum `bi-`). |
| Evidência | `grep` de imports (`@mui`, `@emotion`) → 0. `Map.tsx:3-12` importa `leaflet` e `react-leaflet`. `grep` de `bi-` em `src` → vazio. |
| Impacto | Instalação maior, mais superfície de cadeia de suprimento e CSP mais larga sem benefício. Um `npm ci --omit=dev` quebraria o mapa. Uma requisição de CSS e fonte desnecessária por página. |
| Recomendação | Remover MUI/Emotion e o `<link>` do `bootstrap-icons`. Mover `leaflet`/`react-leaflet` para `dependencies` e os `@types/*` para `devDependencies`. Reduzir a CSP em seguida. |
| Dependência | Nenhuma. |

**Status pós-Etapa 5 (só a parte de segurança):** `<link>` do `bootstrap-icons` (jsdelivr) removido de `layout.tsx` (0 usos de `bi-` em `src`) e `cdn.jsdelivr.net` removido de `style-src-elem` e `font-src`. **Não tratado (fora de escopo desta etapa):** `@mui/*`/`@emotion/*` sem uso e `leaflet`/`react-leaflet`/`@types/leaflet` em `devDependencies`.

#### FRONT-013 — Estatísticas e funcionalidades sem fonte na *landing* (P3)

`components/landing/StatsSection.tsx:9-30` traz "50+ Clientes Ativos", "40% Redução de Perdas", "60% Economia de Tempo" e "24/7 Suporte" fixos no código. A auditoria anterior também apontava funcionalidades da landing sem módulo correspondente no backend (estoque, rastreamento). Esta etapa **não reconferiu** esse segundo ponto. **Impacto:** afirmações comerciais não verificáveis numa página pública. **Recomendação:** trocar por dados reais ou remover. **Dependência:** **decisão de negócio.**

#### FRONT-014 — Dados de apresentação fabricados (P3)

`perfil/page.tsx:12` usa `new Date()` como "Último login". `userAdminService.ts:52-53, 73-74, 119-120` fixa `cadastrado: new Date().toLocaleDateString(...)` e `status: "ativo"` para qualquer usuário, e há comentário "Simulado - backend não tem esse endpoint". **Impacto:** informação falsa na UI de administração. **Recomendação:** ocultar os campos ou obtê-los do backend. **Dependência:** campo novo no **backend** (data de criação, último login).

**Status pós-Etapa 3 (implementado localmente, não commitado): corrigido no frontend.** "Último login", `cadastrado`, `status` e `lastBackup` foram **removidos** (o backend só informa `id`, `username`, `position`, `role`). Falhas de consulta deixaram de aparecer como lista vazia ou "R$ 0,00" em 7 telas (seção 22.3). **Pendente:** se o negócio quiser data de cadastro, situação ou último login, é preciso campo novo no backend; os números fixos da *landing* (`StatsSection`) dependem de decisão de negócio.

#### FRONT-015 — WebSocket com *fallback* para `localhost` e reconexão infinita (P3)

`hooks/useRealtimeSocket.ts:6` usa `process.env.NEXT_PUBLIC_WS_URL || "ws://localhost:8080"`. O `check-env.mjs` trata a variável como opcional em produção. O comentário do hook diz que a tela "continua funcionando" sem o socket, mas o hook tenta reconectar para sempre (a cada ≤ 30 s, e cada tentativa pede um ticket ao backend). **Impacto:** requisições inúteis ao backend e comportamento silenciosamente degradado se a variável faltar. **Recomendação:** sem URL, não conectar e registrar uma vez; exigir a variável no build quando a captura estiver habilitada. **Dependência:** configuração de **infraestrutura**.

#### FRONT-016 — README obsoleto (P3)

`README.md:15, 333` (MUI 7.3 + Emotion, sem uso); `:19, 296-305, 341` (deploy na Vercel; não verificado, o código cita Railway); `:41, 81, 141` (papel "Contador"; `src` só usa `MANAGER` e `EMPLOYEE`; `globals.css:124,134` mantém tokens `contador`). **Recomendação:** atualizar o README e remover tokens não usados.

#### FRONT-017 — Código morto e chamadas a rotas inexistentes (P3)

| Elemento | Local | Estado |
| --- | --- | --- |
| `ClientProductsTable` | `components/modules/tables/ClientProductsTable.tsx` | 0 importações (só a própria definição). |
| `bulkNotificationService.testService` | `services/bulkNotificationService.ts:248-255` | `GET /api/notifications/test`. A rota **não existe** no backend. Sem chamadores. |
| `userAdminService.performBackup` / `restoreBackup` / `getStats` | `services/userAdminService.ts` | `POST /acesso` e `/acesso/restore` **não existem** (o backend usa `/backup`). Sem chamadores. |
| `userService.updateUser` | `services/userService.ts:74` | Sem chamadores. É a única forma de resolver FRONT-002 (`PUT /users`). |

**Impacto:** código enganoso. **Recomendação:** remover em PR separado, **exceto** `userService.updateUser`, que será necessário para FRONT-002. Os demais métodos de `services/` e `utils/` possivelmente sem uso (por exemplo `getAuthHeadersForFormData`) **não foram verificados um a um nesta etapa**.

**Status pós-Etapa 2 (parcial):** foram removidas as chamadas a rotas que não existem no backend (`/grouped-products*`, `/purchases/client/products`, `/acesso*`, `/notifications/test`) e o código morto que as alcançava (`ClientProductsTable`, `useGroupedProducts`, `groupedProductsService`, `groupedType`, `fetchClientProducts`, `performBackup`, `restoreBackup`, `testService`). Outros métodos sem chamador **não foram conferidos um a um**.

#### FRONT-018 — `window.fetch` substituído globalmente (P3)

`utils/fetchInterceptor.ts:86-114`. O *retry* de rede (`fetchWithNetworkRetry`) roda para **todo** GET antes do teste `isApiRequest`, então também repete as chamadas ao `viacep.com.br`. `isApiRequest` usa `url.startsWith(API_BASE_URL)`, e com `"/api"` casa também `/apixyz`. **Impacto:** efeito colateral em qualquer biblioteca que use `fetch`. **Recomendação:** encapsular no cliente HTTP (FRONT-009) e restringir o *retry* à API. Preservar a semântica 401/refresh/GET.

#### FRONT-019 — `login` retorna sucesso sem sessão confirmada (P3)

`contexts/AuthContext.tsx:161-170`: `await checkAuth(); return { success: true }`. `checkAuth` não devolve o estado final e pode terminar em "unavailable" sem alterar `isAuthenticated`. **Impacto:** a tela pode mostrar "login realizado" e navegar sem sessão confirmada. **Recomendação:** `checkAuth` devolver o resultado e `login` basear o retorno nele.

**Status pós-Etapa 3 (implementado localmente, não commitado): corrigido.** `login` só devolve sucesso quando `/auth/me` **confirma** a sessão, com motivos distintos de falha (credenciais, bloqueio, rede, backend indisponível, sessão não estabelecida). Corrigida também uma corrida: `me()` reaproveitava uma consulta iniciada antes do login. Seção 22.4. **Não validado:** login real em homologação (proibido nesta etapa) e comportamento do navegador com cookie bloqueado.

#### FRONT-020 — `console.*` em produção e `alert()` (P3)

157 `console.*`. Todo método de *service* faz `console.error` e relança, então o mesmo erro é registrado em várias camadas. `alert()` em `lancamentos/page.tsx:185,190` e `frete/page.tsx:31`, embora exista `toastUtils`. **Recomendação:** logger central desligável em produção e `toast` no lugar de `alert`.

#### FRONT-021 — `localStorage` sem proteção e *polling* de 500 ms (P3)

`FavoritesModal.tsx:27-29, 44` executa `JSON.parse(localStorage.getItem(...))` em inicializador de `useState`, sem `try/catch`. Um JSON corrompido derruba o componente (e, sem FRONT-008, a página). Hoje o SSR não quebra só porque `AuthGuard` devolve `null` durante o carregamento inicial (**suspeita de fragilidade**, não de falha atual). `acesso/page.tsx:88` roda `setInterval(checkReloadFlag, 500)` lendo `localStorage`. Os dados são por navegador, não por usuário. **Recomendação:** `try/catch` e leitura em `useEffect`; trocar o *polling* por o evento `storage`, `BroadcastChannel` ou *refetch* ao voltar à aba.

#### FRONT-022 — Sem cancelamento/timeout; chamadas seriais (P3)

Só 2 usos de `AbortController`. Não há timeout no cliente (o limite é o do proxy, 5 min). `lancamentos/page.tsx` chama receita, despesa e saldo em série (≈ l.99-112) e recarrega categorias a cada mudança de filtro (≈ l.114-125). Respostas fora de ordem não são descartadas. **Impacto de tempo não medido.** **Recomendação:** `Promise.all`, categorias carregadas uma vez, `AbortController` por requisição, `AbortSignal.timeout` nas chamadas longas.

#### FRONT-023 — Acessibilidade (P3)

`biome`: `useSemanticElements` em `CombinedScoreImagesModal.tsx:171`. 11 supressões de `noArrayIndexKey` e 22 `key={i…}`. Nenhum `role="dialog"` ou `aria-modal` em 24 modais próprios (*overlay* `fixed inset-0`), sem *focus trap*. Auditoria com leitor de tela **não executada**. **Recomendação:** `<button>`/`<dialog>`, chaves estáveis, foco gerenciado nos modais.

#### FRONT-024 — Server Actions com retorno inconsistente e OSRM público (P3)

`placesActions.ts:18-19, 35, 44` devolve `{ predictions: [] }` em erro ou entrada curta, mas `:38` devolve um **array** em sucesso (formas diferentes). O `cache()` do React nas linhas 16 e 48 só memoiza por requisição e não tem efeito em ações. `routeActions.ts:10` usa o servidor demo público do OSRM (`router.project-osrm.org`), sem garantia de serviço. `getRoute` também não valida sessão nem os números recebidos. **Recomendação:** retorno único (`Prediction[]`), remover `cache()`, instância OSRM própria ou provedor contratado. **Dependência:** decisão de **negócio/infraestrutura** sobre o provedor de rotas.

**Status pós-Etapa 2 (parcial):** retorno de `getPlacesAutocomplete` unificado em `PlacePrediction[]` e `cache()` removido. O servidor OSRM público continua em uso (decisão de negócio/infraestrutura).

#### FRONT-025 — Dados de negócio e IP de dev no código (P3)

`next.config.ts:9` (`allowedDevOrigins: ["192.168.100.68"]`, IP de rede local, só `next dev`); `FavoritesModal.tsx:30-37` (endereço e coordenadas da loja); `landing/page.tsx` (telefone, não reconferido). **Recomendação:** mover para configuração e falhar de forma visível se faltar.

#### FRONT-026 — Todas as rotas dinâmicas (P3)

`app/layout.tsx:29` (`await headers()`) é necessário para o *nonce* da CSP. O `next build` classifica as 26 rotas como `ƒ`, incluindo `/login` e `/landing`. **Troca consciente** (segurança × cache estático). **Impacto de desempenho não medido.** **Recomendação:** apenas registrar. Se a *landing* pública for crítica para SEO ou desempenho, avaliar servi-la fora desse layout ou com CSP baseada em hash.

#### FRONT-027 — Download/impressão de *blob* reimplementado (P3)

`createObjectURL` aparece 24 vezes (e 25 `revokeObjectURL`). O padrão `<a download>` está repetido em `useBillet.downloadBillet`, `boletos/shared.tsx` e vários modais. A impressão por `window.open(blobUrl)` aparece em `ShowBilletModal.tsx:57`, `ShowInvoiceModal.tsx:60` e `ShowInvoiceAndBilletModal.tsx:76`. **Recomendação:** `downloadBlob(blob, name)` e `openBlobForPrint(blob)` em `utils/`, com revogação adiada.

---

## 16. Riscos e decisões pendentes

### 16.1 Problemas técnicos comprovados

FRONT-001, 002, 003, 004, 005, 007, 008, 009, 010, 011, 012, 013 a 027 (seção 15). FRONT-006 é a única **suspeita** do índice.

### 16.2 Riscos (precisam de validação)

| # | Risco | Como validar |
| --- | --- | --- |
| R1 | Aplicabilidade real dos advisories do `next` na plataforma de hospedagem (FRONT-001). | Confirmar a plataforma, rodar `npm audit` após atualizar e avaliar cada GHSA. |
| R2 | Abuso das Server Actions pela internet (FRONT-003). | Consultar uso e cota da chave no Google Cloud (acesso necessário). |
| R3 | Tiles do mapa bloqueados (FRONT-006). | Abrir `/comercio/frete` com DevTools e procurar `Refused to load the image`. |
| R4 | Sem monitoramento de erros em produção. Falhas só aparecem para quem as vê. | Decidir por Sentry ou similar. |
| R5 | `ws://localhost:8080` em produção se `NEXT_PUBLIC_WS_URL` faltar (FRONT-015). | Conferir as variáveis da plataforma de hospedagem. |
| R6 | Listagens que filtram no cliente degradam com volume (usuários, clientes). | Medir com dados reais. |
| R7 | Acoplamento a `GET /billet/generate` (verbo não idempotente). | Alinhar com o backend antes de qualquer mudança de verbo. |
| R8 | Primeiro acesso de um ambiente novo depende de ação manual (FRONT-002). | Confirmar com a equipe como a senha do admin é trocada hoje. |

### 16.3 Decisões de negócio

- Estatísticas e funcionalidades da *landing* (FRONT-013): têm fonte? Devem ser mantidas?
- Acesso de `EMPLOYEE` a cobranças (`/billet`, `/combined-scores`) e à página `boletos` sem guarda de papel: é intencional?
- Provedor de rotas e de mapas (OSRM público, Google Places, tiles OSM): aceitar o risco ou contratar?
- "Último login", "cadastrado" e "status" de usuário: exibir de verdade (exige backend) ou remover?
- Adotar biblioteca de dados (SWR/React Query) ou manter `useState` + hooks?

### 16.4 Dependências externas

- **Backend:** padronizar corpo de erro (FRONT-009); campos de usuário (FRONT-014); eventual troca de `GET /billet/generate` por `POST` (R7); regras de `PUT /users` e `mustChangePassword` (FRONT-002).
- **Infraestrutura:** plataforma de hospedagem do frontend e variáveis de ambiente por ambiente; restrição da chave do Google; monitoramento.
- **Fornecedores:** Google Places, OSRM, OpenStreetMap, ViaCEP.

### 16.5 Itens não verificados

- Onde o frontend é de fato hospedado (README × comentários) e como é implantado.
- Valores reais das variáveis em HML/PROD (se `NEXT_PUBLIC_WS_URL` é `wss://`).
- Se o *source map* de produção é exposto (a configuração não habilita; build de produção não foi inspecionado quanto a `.map`).
- Comportamento em navegador real: CSP, tiles, datas, responsividade, acessibilidade com leitor de tela.
- Cobertura de testes (inexistente).
- Dependências circulares por ferramenta (nenhuma executada).
- Todos os verbos, corpos e códigos de erro por endpoint (só caminhos foram comparados).
- Tamanho de carregamento inicial por rota.
- Se todos os métodos de `services/` e `utils/` têm chamadores (só os listados em FRONT-017 foram conferidos).

---

## 17. Plano de evolução recomendado

> **Nenhuma etapa foi iniciada.** A ordem considera dependências: primeiro a rede de segurança, depois as correções que dependem dela.

| Etapa | Itens | Objetivo | Depende de |
| --- | --- | --- | --- |
| **0 — Rede de segurança** *(implementada localmente; CI pendente de execução no GitHub)* | FRONT-004, FRONT-005 | Vitest + Testing Library, workflow de CI (`check-types`, `lint`, testes, `build`), hook de pré-commit versionado ou removido, e `biome check` verde. | Decisão de equipe sobre CI |
| **1 — Segurança e dependências** | FRONT-001, FRONT-003, FRONT-012 | Atualizar `next` (e transitivas) dentro de `^16`; autenticar e codificar as Server Actions; remover MUI/Emotion/`bootstrap-icons`; reclassificar dependências; apertar a CSP. | Etapa 0; plataforma de hospedagem (R1) |
| **2 — Contratos com o backend** | FRONT-002, FRONT-017, FRONT-006 | Fluxo de senha temporária (com testes de contrato e E2E); remover rotas inexistentes; liberar os tiles na CSP. | Backend (`PUT /users`, `mustChangePassword`) |
| **3 — Correções de correção de dados** *(implementada localmente; ver seção 22)* | FRONT-007, FRONT-014, FRONT-019 | `parseLocalDate`/`formatLocalISODate` com testes em `America/Sao_Paulo`; remover ou obter campos fabricados; `login` com estado final. | Etapa 0; backend para FRONT-014 |
| **4 — Camada HTTP e estado** | FRONT-009, FRONT-010, FRONT-018, FRONT-020, FRONT-022, FRONT-027 | Cliente HTTP único; erros padronizados; hooks estáveis; remoção das supressões; cancelamento e `Promise.all`; utilitários de *blob*; logger central. Migrar um *service* por vez. | Etapas 0 e 3; padronização de erro no backend |
| **5 — Estrutura e resiliência de UI** | FRONT-008, FRONT-011, FRONT-021, FRONT-023 | `error.tsx`/`not-found.tsx`; dividir páginas grandes por responsabilidade; endurecer o uso de `localStorage`; foco e semântica dos modais. | Etapa 4 (testes de funções puras extraídas) |
| **6 — Produção e observabilidade** | FRONT-015, FRONT-016, FRONT-024, FRONT-025, FRONT-026, FRONT-013 | Documentar hospedagem e ambientes; exigir as variáveis de produção; monitoramento de erros; README correto; decisões sobre provedores e conteúdo; avaliar o custo das rotas dinâmicas com medição. | Decisões de negócio e acesso à infraestrutura |

Em cada etapa: preservar URLs, métodos, formatos e mensagens corretas; rodar `tsc`, `biome` e `build`; entregar em PRs pequenos e separados.

---

## 18. Conclusão

O frontend funciona (compila, passa no `tsc` e no build) e tem decisões de segurança e de sessão acima da média para o porte do projeto. Cookies `HttpOnly`, CSP com *nonce*, interceptor conservador, build que recusa configuração insegura e autorização real no backend são pontos fortes.

Os problemas mais relevantes não são de estilo:

1. **Falta de rede de segurança** (sem testes, sem CI, sem *hook*, Biome vermelho). É o que permite que defeitos como FRONT-002 e FRONT-007 passem despercebidos.
2. **Um contrato implementado só no backend** (`mustChangePassword`), que bloqueia o primeiro acesso a contas novas.
3. **Uma superfície pública com custo** (Server Actions do Google) e **uma dependência-chave com advisories** (`next`).
4. **Dívida estrutural** (camada HTTP duplicada, hooks sem memoização, páginas grandes). Ela dificulta a evolução, mas não impede o funcionamento.

Não há P0. Nenhum problema justifica interromper a operação, mas FRONT-001 a FRONT-003 merecem prioridade antes de novas funcionalidades.

---

## 19. Evidências e comandos executados

### 19.1 Ambiente

`node v26.13.0`, `npm 11.20.0`. O worktree **não tinha `node_modules`**. Para não alterar o repositório, o módulo foi copiado com `rsync` (sem `node_modules` e sem `.next`) para o scratchpad da sessão, e as verificações rodaram lá:

`/private/tmp/claude-501/-Users-marcos-orca-workspaces-plf-es-2025-2-ti4-1247100-hortifruti-sl-dogfish/9241b0e7-fc6f-493b-a9d6-f25d107b7a9f/scratchpad/front`

Os logs ficam no mesmo diretório (`npmci.log`, `tsc.log`, `biome.log`, `audit.log`, `outdated.log`, `build.log`).

### 19.2 Comandos e resultados

| Comando (na cópia) | Resultado |
| --- | --- |
| `npm ci --ignore-scripts --no-audit --no-fund` | exit 0; 169 pacotes. Usa o registro npm (acesso de rede de ferramenta, sem tocar APIs do projeto). |
| `npx tsc --noEmit --incremental false` | **exit 0**, sem erros |
| `npx biome check` | **exit 1**: 246 arquivos verificados, **5 erros** (lista em FRONT-005) |
| `npm audit` | **exit 1**: 6 vulnerabilidades (2 moderadas, 3 altas, 1 crítica); `next` 16.2.11 é a crítica |
| `npm outdated` | lista na seção 13.1 |
| `BACKEND_URL=https://backend.invalid NEXT_PUBLIC_API_URL=/api NEXT_PUBLIC_WS_URL=wss://backend.invalid npm run build` | **exit 0**; `check-env.mjs` passou; Next 16.2.11 (Turbopack), TypeScript ok, 26 páginas; todas as rotas `ƒ`. `next/font/google` pode acessar o Google Fonts durante o build. Nenhum backend foi contatado (domínio `.invalid`). |
| `cat .next/static/chunks/*.js \| wc -c` | ≈ 1.908.760 bytes em 47 arquivos; maior chunk 227.315 bytes |
| `TZ=America/Sao_Paulo node -e 'new Date("2026-12-17").toLocaleDateString("pt-BR")'` | `16/12/2026` |
| `TZ=America/Sao_Paulo node -e 'new Date("2026-12-17T23:30:00-03:00").toISOString().slice(0,10)'` | `2026-12-18` |

### 19.3 Varreduras no repositório (somente leitura)

`git status`, `git rev-parse HEAD`, `git ls-files`, `find`, `wc -l` e `grep -rn` para: `fetch(`, `!response.ok`, `any`, `@ts-ignore`, `biome-ignore`, `console.*`, `alert(`, `localStorage`/`sessionStorage`, `dangerouslySetInnerHTML`/`innerHTML`/`eval`, `window.open`, imports de `@mui`/`@emotion`/`react-icons`/`lucide-react`, `mustChangePassword`, `next/image`, `AbortController`, `createObjectURL`/`revokeObjectURL`, `useCallback`/`useMemo`/`memo`, `role="dialog"`, `aria-`, `key={i`, rotas `${API_BASE_URL}…`, `@*Mapping` e `@PreAuthorize` no backend, `process.env.*`.

Leitura integral: `authService.ts`, `AuthContext.tsx`, `fetchInterceptor.ts`, `httpUtils.ts`, `sanitizeErrorMessage.ts`, `useRealtimeSocket.ts`, `placesActions.ts`, `routeActions.ts`, `AuthGuard.tsx`, `RoleGuard.tsx`, `GestorOnly.tsx`, `app/layout.tsx`, `(shell)/layout.tsx`, `proxy.ts`, `config/*`, `next.config.ts`, `tsconfig.json`, `biome.json`, `.env.example`, `scripts/check-env.mjs`, `docs/auditoria-frontend.md`. No backend: `SecurityConfig.java`, trecho de `SecurityFilter.java`, lista de `@*Mapping` e `@PreAuthorize`.

### 19.4 Estado do Git ao final

Ver o relatório de encerramento. Arquivo criado: `Codigo/Front/docs/frontend/DIAGNOSTICO_TECNICO_FRONTEND.md`. Nenhum arquivo existente foi alterado.

### 19.5 O que não foi possível executar

Testes (não existem), cobertura, E2E, execução no navegador (CSP, tiles, responsividade, acessibilidade), inspeção de painéis de hospedagem, análise de dependências circulares por ferramenta, medição de carregamento por rota e validação de exploração dos advisories.

---

## 20. Etapa 2 — Contratos Frontend/Backend

Documento detalhado: [`ETAPA_2_CONTRATOS_FRONTEND_BACKEND.md`](./ETAPA_2_CONTRATOS_FRONTEND_BACKEND.md). Estado: **implementada localmente, sem commit**; backend **não** alterado.

| Tema | Resultado |
| --- | --- |
| Levantamento | 124 chamadas do frontend × 143 rotas do backend. 123 chamadas a rotas do backend (todas com verbo e caminho existentes ao final) e 1 ao ViaCEP. |
| Incompatibilidades corrigidas | 8 chamadas a rotas inexistentes (código sem chamador, removido); `number` × `yourNumber` (FRONT-028); payload de lançamentos (FRONT-030, parcial); tipo `ClientWithLastPurchaseResponse` (FRONT-031); retorno das Server Actions (FRONT-032). |
| Autenticação | Troca obrigatória de senha (`FRONT-002`): ver o status naquele achado e a seção 6 do documento da Etapa 2. |
| Erros | `ApiError` / `readApiError` preservam mensagem do backend e status; falha de rede e timeout têm mensagem própria. |
| Server Actions | Exigem sessão confirmada no backend (`FRONT-003`, parcial). |
| Testes | 136 → 255. Inclui uma guarda de deriva de contrato (`src/test/contracts.test.ts`) que compara verbos e caminhos dos serviços com os controllers. |

**Achados novos:** `FRONT-028` (número do agrupamento), `FRONT-029` (rotas inexistentes), `FRONT-030` (payload de `PUT /transactions/{id}`), `FRONT-031` (tipo com campo errado), `FRONT-032` (retorno das Server Actions). Detalhes e evidências no documento da Etapa 2.

**Permanece aberto e depende do backend ou de decisão de negócio:** campos `codHistory`/`batch`/`sourceAgency` ausentes em `TransactionResponse` (a edição sobrescreve valores reais por `"001"`); `document` obrigatório no backend × "opcional" na tela; `PUT /users` sem conferir o `username` do autenticado; `GET /billet/generate` que emite boleto. Todos os demais achados deste diagnóstico (incluindo `FRONT-001` e `FRONT-007`) seguem **abertos** com a mesma classificação.

---

## 21. Etapa 2.1 — Fechamento das pendências

Estado: **implementada localmente, sem commit** (junto com a Etapa 2). Aqui houve alteração no **backend**, sempre com testes locais; nenhuma chamada real a provedor e nenhuma validação em homologação.

### 21.1 O que foi resolvido

| ID | Problema | Solução | Onde |
| --- | --- | --- | --- |
| PEND-01 | `PUT /users` trocava a senha de **qualquer** `username` do corpo | A identidade vem do `Authentication`. `username` no corpo ficou **opcional**; se vier e não for o do autenticado, **403** sem tocar em nada. Mantidos: 8–20 caracteres (o DTO agora diz 8–20, antes 4–20), revogação de todas as sessões e limpeza de `mustChangePassword`. A redefinição administrativa continua em `PUT /users/{id}`. | `UserController`, `UserService#changeOwnPassword`, `ChangeOwnPasswordRequest` |
| PEND-02 | Edição de lançamento sobrescrevia `codHistory`/`batch`/`sourceAgency` por `"001"` | Causa real: `TransactionRequest` exigia os três como `@NotBlank`, mas o Sicoob os grava **vazios** (`""`), então a edição era impossível e o frontend usava `"001"` para passar. Agora `TransactionResponse` devolve os três; o pedido os aceita opcionais (`null` = não alterar, via `NullValuePropertyMappingStrategy.IGNORE`); o modal exibe o valor real e devolve o original quando o usuário não mexeu (`keepIfUnchanged`); defaults artificiais removidos. | `TransactionResponse`, `TransactionRequest`, `TransactionMapper`, `TransactionEditModal`, `transactionForm.ts` |
| PEND-03 | "Documento (opcional)" na tela × `@NotBlank` no backend | Evidência: `Transaction.document` é `nullable` e as importações gravam documento vazio. Decisão: **opcional** (mantém a tela). Em branco ou só espaços **limpa** o documento (`null`); com texto, `trim`. Limite de 255. | `TransactionRequest`, `TransactionProcessingService` |
| PEND-04 | `GET /billet/generate/{id}` **emitia** boleto | Agora `POST` (query `number`, `dueDate` inalterados); o `GET` deixou de existir (405 com `Allow: POST`). O frontend usa `POST`. Idempotência: o backend já recusa a 2ª emissão (400) e bloqueia reemissão com desfecho incerto; o interceptor só repete `GET`, então o `POST` não é repetido sozinho. A mensagem longa de "desfecho incerto" (que manda **não** reemitir) antes era descartada por passar de 300 caracteres e agora chega inteira (limite de 600). **Transição:** para não exigir publicação simultânea, o frontend repete uma única vez como `GET` apenas se o `POST` receber 405 (backend antigo); ver 21.6. | `BilletController`, `billetService.ts`, `httpError.ts` |
| PEND-05 | `getAccountingRecipients` devolvia `[]` em qualquer falha | Lança em 401/403/5xx, falha de rede e corpo inesperado; `[]` só em 200 com lista vazia. O hook `useAccountingRecipients` avisa o usuário (toast), não preenche nada na falha e refaz a consulta quando a aba é reaberta. | `bulkNotificationService.ts`, `useAccountingRecipients.ts`, `notificacoes/page.tsx` |
| PEND-06 | Revalidar contratos | `contracts.test.ts` passa (agora com `POST /billet/generate`); testes do backend atualizados (matriz de autorização e lista de rotas `endpoints.txt`). | seção 21.3 |

### 21.2 Contratos finais (backend)

- `PUT /users` — corpo `{ "username"?: string, "password": string(8–20) }`, papel `MANAGER`. 200 `UserResponse`; 400 senha inválida; 401 sem sessão; **403** `username` de outro usuário ou papel sem permissão.
- `PUT /transactions/{id}` — corpo: `transactionDate`, `history`, `amount`, `category`, `transactionType` obrigatórios; `document`, `codHistory`, `sourceAgency`, `batch` opcionais (≤ 255). Resposta ganhou `codHistory`, `sourceAgency`, `batch` (podem ser `null` ou `""`). Campo `bank` no corpo é ignorado.
- `POST /billet/generate/{combinedScoreId}?number=&dueDate=` — PDF do boleto; `GET` na mesma URL: 405.

### 21.3 Status dos achados

| ID | Situação após a Etapa 2.1 |
| --- | --- |
| FRONT-002 | **Parcialmente resolvido.** Frontend implementado e testado; o backend agora garante que a troca vale só para a própria conta. **Não validado em homologação** (não solicitado); a validação foi por testes locais (inclui MySQL real via Testcontainers). |
| FRONT-003 | **Parcialmente resolvido** (sem mudança): sessão e `place_id` tratados; faltam *rate limit* e restrição da chave no Google Cloud (**infraestrutura**). |
| FRONT-009 | **Parcialmente resolvido** (sem mudança de escopo): `ApiError`/`readApiError` em ~55 pontos mais `generateBillet`, `getAccountingRecipients` e `userService`; cliente HTTP único segue pendente. |
| FRONT-028 | Resolvido. |
| FRONT-029 | Resolvido. |
| FRONT-030 | **Resolvido.** Os dois pontos que ficaram pendentes na Etapa 2 (metadados bancários e documento) foram fechados com mudança no backend. O campo **Banco** continua somente leitura (o backend não o altera). |
| FRONT-031 | Resolvido. |
| FRONT-032 | Resolvido. |

### 21.4 Testes

| Camada | Antes | Depois | Novos |
| --- | ---: | ---: | --- |
| Frontend (Vitest) | 255 | **317** | `TransactionEditModal` (11), `transactionForm` (3), `billetService` (13), `bulkNotificationService` (13), `useAccountingRecipients` (11), caso de 403 na tela de senha, mensagem longa em `httpError`, 2 casos novos na guarda de contratos |
| Backend — novos | — | 27 | `UserServiceChangeOwnPasswordTest` (8), `TransactionUpdateIntegrityTest` (13), `TransactionUpdateContractTest` (6), `BilletControllerGenerateMethodTest` (7) |
| Backend — `AuthenticationEndToEndMysqlTest` (MySQL 8.4 real) | 19 | 28 | 9 casos de `PUT /users`: terceiros, `username` adulterado, sem autenticação, token expirado, `EMPLOYEE`, sem `username`, `mustChangePassword`, conta temporária × terceiros, rota administrativa preservada |

Mutações feitas e detectadas: voltar o padrão `"001"` no modal; voltar `GET` no `billetService`; devolver `[]` na falha de destinatários; remover `IGNORE` do mapeador; remover a comparação de `username`; voltar `@GetMapping` no boleto. Todas as fontes foram restauradas depois.

### 21.5 Permanece pendente

- **Decisão de negócio:** exigir a **senha atual** na troca da própria senha (AUD-021) — hoje não é exigida; exigir deixaria a troca obrigatória mais segura, mas muda o fluxo e o contrato.
- **Backend:** `EMPLOYEE` com `mustChangePassword` não consegue trocar a senha (`PUT /users` é só `MANAGER`); hoje só o administrador do *bootstrap* tem a flag. O `ClientWithLastPurchaseResponse` do frontend segue sem uso.
- **Publicação:** resolvida por estratégia de transição (seção 21.6), sem exigir publicação simultânea. `username` no `PUT /users` continua sendo enviado pelo frontend por compatibilidade; pode ser removido depois.
- **Não validado:** validação visual do modal da Etapa 0; execução da CI no GitHub; fluxos reais de troca de senha e emissão de boleto (proibidos nesta etapa).
- **Outras etapas:** `FRONT-001`, `FRONT-007`, `FRONT-009` (cliente único), `FRONT-022`.

### 21.6 Publicação coordenada do boleto (GET → POST)

**Topologia (documentada nos READMEs):** backend no **Railway**, frontend na **Vercel**. São duas plataformas, dois *builds* e dois *deploys* independentes: **não existe publicação atômica**. Sempre haverá uma janela (minutos) em que um lado já está novo e o outro ainda é o antigo.

| Combinação | Resultado sem tratamento | Com a estratégia abaixo |
| --- | --- | --- |
| Frontend **novo** + backend **antigo** | `POST` recebe 405: ninguém emite boleto | **Funciona**: o `POST` recebe 405 e o frontend repete uma vez como `GET`, que o backend antigo aceita |
| Frontend **antigo** + backend **novo** | `GET` recebe 405: ninguém emite boleto | Só afeta abas abertas com o JavaScript antigo (veja a seção "Risco restante"); recarregar a página resolve |
| Frontend novo + backend novo | `POST` | Normal; nenhum `GET` é feito |

**Estratégia: frontend primeiro, com fallback temporário só em 405** (`billetService.ts`, constante `LEGACY_GET_FALLBACK_ON_405`).

- O 405 é devolvido pelo Spring **antes** de executar a rota, então é prova de que nada foi emitido. Por isso é seguro repetir **uma vez** como `GET` (que é exatamente o comportamento que o backend antigo já tinha).
- **Nenhum outro caso** cai para `GET`: 400/401/403/404/409/5xx e **falha de rede** (resultado ambíguo: o boleto pode ter sido emitido) nunca são repetidos. Testado.
- Com o backend novo, o `GET` não existe (405), então o fallback não consegue emitir nada.
- A guarda de contratos aceita essa única chamada `GET` como **exceção de transição**, e só enquanto a constante existir no código (a exceção some junto com o fallback).

**Ordem recomendada**

1. Publicar o **frontend** (Vercel). Funciona com o backend antigo e com o novo.
2. Publicar o **backend** (Railway). Confirmar `GET /billet/generate/1` → **405** (`Allow: POST`) e que o painel de boletos abre.
3. Conferir o fluxo de emissão em **homologação** (autorizado por você, fora desta tarefa): emitir por `POST` e confirmar nos logs que não há `GET /billet/generate`.
4. Numa publicação **posterior**, remover o fallback: apagar `LEGACY_GET_FALLBACK_ON_405` e o `if` marcado em `billetService.ts`, e a entrada de `LEGACY_EXCEPTIONS` em `src/test/contracts.test.ts`. Os testes da seção "transição com backend ANTIGO" devem ser removidos junto.

**Reversão**

- Se o **backend** novo precisar voltar: o frontend novo continua funcionando (cai para `GET` no 405). Nada a fazer no frontend enquanto o fallback existir.
- Se o **frontend** novo precisar voltar com o backend novo já publicado: o frontend antigo volta a receber 405 no boleto. Nesse caso, reverter também o backend (ou manter o frontend novo e corrigir à frente).
- Depois de remover o fallback (passo 4), os dois lados passam a depender da versão nova: reverter um exige reverter o outro.

**Alternativa descartada: manter um `GET` temporário no backend.** Cobriria as abas antigas, mas reintroduz exatamente o risco que a mudança elimina (emissão por `GET` via prefetch, cache ou repetição de proxy). Só faria sentido com uma janela curta e com o `GET` exigindo cabeçalho que um prefetch não envia; **não recomendado**.

**Risco restante (não eliminável pelo frontend)**

- **Abas abertas com o JavaScript antigo** depois do backend novo: o `GET` recebe 405 e o usuário vê "Erro ao gerar boleto (HTTP 405)" até recarregar. Mitigação operacional: publicar o backend logo depois do frontend e, se houver alguém emitindo boletos naquele momento, pedir para recarregar a página. Comportamento do cache de chunks da Vercel entre *deploys* **não foi verificado** (não há acesso ao painel).
- Não foi possível testar a janela ponta a ponta (sem ambientes reais): o fallback e o 405 foram validados por testes automatizados (frontend: 13 casos do `billetService`; backend: `BilletControllerGenerateMethodTest`, que prova que `GET` devolve 405 com `Allow: POST` e o serviço de emissão nunca é chamado).

---

## 22. Etapa 3 — Datas, integridade dos dados e confirmação de sessão

Estado: **implementada localmente, sem commit, push, merge, PR nem deploy.** Apenas o frontend foi alterado. Nenhuma chamada real a provedor externo nem ao backend de homologação; todos os testes usam mocks.

### 22.1 Ponto de partida e ambiente

| Item | Valor |
| --- | --- |
| Branch / HEAD | `marcosffp/etapa-3-datas-integridade` / `d938be83` (Etapas 2 e 2.1 já commitadas) |
| `git status` inicial | limpo (nada modificado, removido, staged ou não rastreado) |
| Ambiente de validação | Node **22.24.0** / npm **10.9.9** (container `node:22`; o Node local é o 26, fora do ambiente de referência) |
| Baseline de testes (HEAD) | **308 passando + 9 ignorados** (317). O enunciado cita 303; o número real no HEAD é 308 (os 9 ignorados são o teste de contratos, que só roda com o backend ao lado) |

### 22.2 FRONT-007 — Datas e fusos

**Modelo.** O backend serializa em `America/Sao_Paulo` (`spring.jackson.time-zone`, `application.properties:243`). Classificação dos campos do contrato:

| Tipo | Campos | Tratamento |
| --- | --- | --- |
| **Data civil** (`LocalDate`, `YYYY-MM-DD`) | `transactionDate`, `confirmedAt`, `dueDate`, `dataVencimento`, `startDate`/`endDate`, `forecast.date` | nunca passa por `new Date("YYYY-MM-DD")` nem `toISOString()`; aritmética de calendário por `Date.UTC` (independe do fuso); exibida por `formatCivilDate*` |
| **Hora de parede** (`LocalDateTime`, sem fuso) | `purchaseDate`, `criadaEm`, `expiraEm`, `consultadoEm`, `pareadoEm`, `ultimoUsoEm` | exibida como veio (`formatWallClock*`); só vira instante para comparar com o relógio (`parseWallClockSaoPaulo`) |
| **Instante** (ISO com `Z`/offset) | `date` da NF-e quando traz offset | exibido sempre em Brasília (`formatInstantBR`, `formatDateAutoBR`) |

**Problemas encontrados e causas.**

| # | Local | Defeito | Causa |
| --- | --- | --- | --- |
| 1 | `getWeekInterval` | fim da semana errado: na prática **segunda-feira** em Brasília (`2026-12-14`) e domingo em UTC (`2026-12-13`); o diagnóstico dizia "domingo" e o teste da Etapa 0 também. 13/12/2026 é domingo e 14/12/2026, segunda | "segunda + 6" é **domingo** (o nome da variável era `lastSaturday`) às 23:59:59.999 local, serializado com `toISOString()` (UTC): vira a madrugada do dia seguinte |
| 2 | status do boleto (`useCombinedScores`) | boleto marcado **vencido a partir das 21h da véspera** do vencimento | `new Date("YYYY-MM-DD") < new Date()` compara 00:00 **UTC** com o instante atual |
| 3 | `daysUntil` (boletos) | dias até o vencimento a partir do fuso do dispositivo | "hoje" local, não de Brasília |
| 4 | `recomendacoes` | depois das 21h pedia as recomendações **do dia seguinte**; o dia da previsão do tempo saía **um a menos** | `new Date().toISOString().slice(0,10)` e `new Date(forecast.date)` |
| 5 | `dashboard`, `lancamentos`, `transactionService.getDateRange`, `CriarAgrupamentoModal`, `backup`, `CashFlow`, `useTransaction`, `notificationReferenceText` | mês/período corrente e "mês anterior" calculados no fuso do dispositivo e serializados em UTC | meia-noite local + `toISOString()` volta um dia **a leste de UTC** e usa o mês errado quando o dispositivo não está em Brasília |
| 6 | `CombinedScoresCards` | `confirmedAt` (um `LocalDate`) preenchido com um instante ISO UTC | `new Date().toISOString()` |
| 7 | exibição em `lancamentos`, `CriarAgrupamentoModal`, `ShowInvoiceDataModal`, `CombinedScoreImagesModal`, `PurchaseFilesTable` | data exibida um dia antes ou ilegível | `new Date(string)` |
| 8 | `DispositivosVinculados`, `BankBalanceCard`, `NotasPendentesFila` | hora de parede tratada como instante local; contagem regressiva do código de pareamento errada se o dispositivo não estiver em Brasília | `new Date(string)` e `Date.now()` |

**Decisão de negócio registrada (semana).** `getWeekInterval` passou a devolver **segunda a sábado**, pela intenção registrada no código (`lastSaturday`) e pela instrução da etapa. **Não há regra de negócio documentada** que confirme sábado × domingo. Se o negócio quiser até domingo, basta `WEEK_LAST_DAY_OFFSET = 6` em `dateUtils.ts` (os testes apontam as linhas a mudar).

**Arquivos.** `utils/dateUtils.ts` (reescrito, com as funções antigas preservadas e `now` injetável); `test/globalSetup.ts` (aceita `TEST_TZ`); correções de uso em `dashboard`, `lancamentos`, `backup`, `recomendacoes`, `boletos/shared`, `CriarAgrupamentoModal`, `ShowInvoiceDataModal`, `CombinedScoreImagesModal`, `PurchaseFilesTable`, `useCombinedScores` (`deriveStatusFromBillet` exportada para teste), `CombinedScoresCards`, `CashFlow`, `useTransaction`, `transactionService`, `notificationReferenceText`, `DispositivosVinculados`, `BankBalanceCard`, `NotasPendentesFila`.

**Investigado e sem alteração:** `cieloFormat.diaDaSemana` (usa construtor local com componentes, seguro em qualquer fuso), `InvoiceProductsModal` (`purchaseDate.slice(0,10)` da hora de parede, correto), `nota-fiscal-xml` (`split("-")`), rótulos de mês (`new Date(2000, i, 1)`), formatadores de número (`toLocaleString`).

**Limite dos testes.** Datas são testadas com relógio simulado. Não há teste com um navegador real em outro fuso. O horário de verão histórico de Brasília é coberto só pela conversão de hora de parede (um caso de 2018).

### 22.3 FRONT-014 — Dados fabricados e falhas disfarçadas de "vazio"

| Achado | Natureza | Correção |
| --- | --- | --- |
| `perfil`: "Último login" = hora em que a página foi aberta | dado fictício apresentado como real | campo removido |
| `userAdminService`/`acesso`: `cadastrado` = data de hoje e `status` = `"ativo"` para todos | fictício | campos removidos do serviço e da tela (lista, cards e mobile); "Usuários ativos" → "Usuários cadastrados" |
| `userAdminService.getStats().lastBackup = new Date()` | fictício (código morto, 0 chamadores) | removido junto com `BackupStats` |
| `FinancialSummaryCard`: sem resposta mostrava `R$ 0,00` / `0.00%` | falha/ausência = zero | `—` quando os totais são desconhecidos; zero só se o backend informar zero |
| `CashFlow`: no **primeiro frame** (antes do efeito) o resumo aparecia com zeros | loading com valores fictícios | mostra o carregamento enquanto não houver resposta nem erro |
| `lancamentos`: totais `|| 0`; erro do hook compartilhado apagado por outra consulta; lista vazia no erro | falha = zero / vazio | totais `null` → `—`; estados de erro próprios (`summaryError`, `transactionsError`) |
| `acesso`, `clientes`, `nota-fiscal-xml`, `notificacoes` (seletor), `ClientSelector` | falha de API = "Nenhum … cadastrado/encontrado" | estado de erro explícito; "Tentar novamente" em `acesso` |

**Valores legítimos preservados:** `"N/A"` para cargo ausente; `R$ 0,00` quando o backend informa 0; mocks de teste.

**Não alterado (decisão de negócio ou sem evidência):** números fixos de `landing/StatsSection` ("50+ Clientes Ativos", "40% Redução de Perdas"...); `clientes.totalCompras ?? 0` (é o total do **último** agrupamento, não o acumulado; o cálculo e o rótulo dependem de decisão); cálculo do saldo (`receita − |custo|`, mantido).

### 22.4 FRONT-019 — Login só com sessão confirmada

**Antes:** `login()` chamava `authService.login` e `checkAuth()` e devolvia `{ success: true }` **sem olhar o resultado**; `checkAuth` não devolvia nada e, em "unavailable", não alterava `isAuthenticated`. A tela mostrava "Login realizado" e navegava sem sessão. Rede caída e senha errada davam a mesma mensagem.

**Depois:**

1. `POST /auth` → se recusado, o motivo sai de `LoginError.status`/`retryAfter`: `invalid-credentials`, `blocked`, `unavailable` (5xx, mensagem amigável), `network` (sem resposta).
2. Se aceito, `GET /auth/me` com `fresh: true` **confirma** a sessão: `authenticated` → aplica o usuário e devolve sucesso (com `mustChangePassword: true` quando for o caso); `unauthenticated` → `session-not-established`; `unavailable` → repete em 0,5 s e 1,5 s e, se persistir, `unavailable`. Em nenhum desses casos o usuário fica autenticado, e nenhuma indisponibilidade chama `/auth/logout`.
3. **Corrida corrigida:** `authService.me()` reaproveitava uma consulta já em andamento; se ela tivesse começado **antes** do login (cold start do backend), "sem sessão" invalidava um login válido. `fresh: true` não reaproveita e a geração de checagem descarta respostas antigas.

**Preservado:** cookie `HttpOnly`; interceptor 401 com um único refresh; ausência de retry em escrita; fluxo `mustChangePassword` da Etapa 2; três estados `authenticated`/`unauthenticated`/`unavailable`; nada de senha/token em `localStorage`, `sessionStorage` ou URL (há teste).

**Investigado e sem alteração:** refresh silencioso de 15 min (resultado ignorado de propósito; a próxima navegação ou chamada detecta); `AuthGuard` (sem laço: um único `push`/`replace` por situação, testado).

**Limites:** na **carga fria** com o backend fora do ar não há sessão conhecida, então o `AuthGuard` leva a `/login` (volta sozinho ao recuperar). Com sessão já conhecida, nunca redireciona (testado). `logout` com o backend inacessível limpa só o estado local; o cookie `HttpOnly` só o servidor consegue apagar. Ambos ficaram como estão.

### 22.5 Integridade dos lançamentos (Etapas 2 e 2.1)

- `codHistory`, `batch`, `sourceAgency`, `document`, data e valor **continuam preservados** quando o usuário não os altera (testado na página inteira, não só no modal).
- **Defeito novo achado e corrigido (anterior às Etapas 2/2.1):** depois de **editar ou excluir**, a página recarregava só os totais; a tabela continuava mostrando a linha antiga ou a já excluída. Agora recarrega totais **e** lista.
- Nenhuma decisão da Etapa 2.1 foi reaberta.

### 22.6 Testes

| | Antes (HEAD) | Depois |
| --- | ---: | ---: |
| Arquivos de teste | 21 (1 ignorado) | **32** (1 ignorado) |
| Testes passando | 308 | **476** (+168) |
| Ignorados | 9 | 9 (contratos; **9/9 passam** com o backend montado) |

Testes **novos**: `dateUtils.test.ts` (ampliado de 13 para 77), `dateCallSites.test.tsx` (30), `AuthContext.session.test.tsx` (22), `login/page.test.tsx` (8), `CashFlow.test.tsx` (8), `userAdminService.test.ts` (6), `perfil/page.test.tsx` (3), `acesso/page.test.tsx` (5), `lancamentos/page.test.tsx` (11), `clientes/page.test.tsx` (4), `nota-fiscal-xml/page.test.tsx` (4), `ClientSelector.test.tsx` (3).

**Testes existentes alterados** (nenhum removido; verificado por comparação de títulos com o HEAD): `AuthContext.test.tsx`, "credenciais inválidas" (passa a incluir `reason`) e "falha de rede" (antes fixava `{ success: false }` sem mensagem, que era o defeito); `dateUtils.test.ts`, o teste `[comportamento atual, incorreto]` (agora o comportamento correto) e "o processo roda em America/Sao_Paulo" (agora conforme `TEST_TZ`).

**Fusos.** A suíte inteira passa com `TEST_TZ=America/Sao_Paulo` (padrão) e `TEST_TZ=UTC`; também foi verificada em `Asia/Tokyo` (a leste de UTC, onde `toISOString()` de meia-noite local volta um dia). A CI passou a rodar os dois primeiros.

**Verificação por mutação** (cada defeito original reintroduzido numa cópia, todos detectados): semana até domingo (13 testes), `getWeekInterval` legado em SP e em UTC (13), "hoje" em UTC (13), mês com `toISOString` em UTC (3) e em Tóquio (8), `formatCivilDate` via `new Date` (12), login sem confirmação (4), `me()` sem `fresh` (1 + efeito cascata), originais de `FinancialSummaryCard` (1), `CashFlow` (1; só um teste de primeiro frame o pega), `lancamentos` (4), `acesso` + `userAdminService` (7), `perfil` (1), `clientes` + `nota-fiscal-xml` (4), `CriarAgrupamentoModal` (1), `boletos/shared` (2), `ClientSelector` (1). **Duas lacunas foram achadas por esse método e fechadas:** a mutação do mês corrente passava em São Paulo (só aparece em UTC/Tóquio), e o "flash" de zeros do `CashFlow` passava (só aparece no primeiro frame, agora coberto por `renderToString`).

### 22.7 Validações (Node 22.24.0, npm 10.9.9)

`npm ci` ok (260 pacotes; 4 vulnerabilidades, **FRONT-001, não tratada aqui por instrução**) · `tsc --noEmit` sem erros · `biome check` 285 arquivos, sem correções · `vitest` **476 passando, 9 ignorados** em `America/Sao_Paulo` e em UTC (e em Tóquio) · contratos **9/9** com o backend montado · `next build` ok (variáveis `.invalid`) · `git diff --check` limpo.

### 22.8 Pendências

- **Negócio:** semana até sábado × domingo; números fixos da *landing*; significado de `totalCompras` na lista de clientes; se o negócio quer data de cadastro/situação/último login (exige campo novo no backend).
- **Técnicas:** mesma classe de erro de datas no backend (`auditoria-backend.md`); o `useTransaction` ainda compartilha `isLoading` entre chamadas e as respostas fora de ordem não são descartadas (Etapa 4); `alert()` no fluxo de edição (FRONT-020); página `notificacoes` sem teste (a alteração é mínima e foi verificada só por tipos); tela de "backend indisponível" na carga fria (decisão de UX).
- **Validação visual:** nenhuma tela foi aberta num navegador; os estados de erro e vazio foram verificados por testes de componente.
- **Externas:** CI do GitHub ainda não executada (workflow ganhou o passo em UTC); login e troca de senha reais em homologação não foram feitos (proibido); comportamento do navegador com cookie de sessão bloqueado só foi simulado.

## 23. Etapa 4 — Consolidação HTTP, estado e confiabilidade

Estado: **implementada localmente, sem commit, push, merge, PR nem deploy.** Apenas o frontend foi alterado. Nenhuma chamada real a backend ou provedor externo; todos os testes usam mocks. As seções 3 a 22 acima descrevem o estado **anterior** (inclusive o `fetchInterceptor`, removido nesta etapa).

### 23.1 Ponto de partida e ambiente

| Item | Valor |
| --- | --- |
| Branch / HEAD | `marcosffp/etapa-3-datas-integridade` / `d938be83` (com as alterações locais da Etapa 3 não commitadas: 35 arquivos modificados + 11 não rastreados) |
| Ambiente | Node **22.24.0** / npm **10.9.11** (instalados em diretório temporário; o Node local é o 26, em que o `localStorage` experimental quebra o jsdom) |
| Baseline | **32 arquivos / 485 testes** passando; `tsc` e `biome` limpos |
| Final | **39 arquivos / 656 testes** (America/Sao_Paulo e `TEST_TZ=UTC`); `tsc`, `biome`, `next build` (27 páginas) e `git diff --check` limpos |

Os 485 do baseline menos 2 (testes de "instalação" do interceptor, sem sentido sem o interceptor; os outros 33 foram **portados** para `apiClient.test.ts`) mais 173 novos = 656.

### 23.2 FRONT-009 e FRONT-018 — Cliente HTTP central, sem `window.fetch` sobrescrito

**Antes.** `fetchInterceptor` trocava `window.fetch` globalmente (refresh no 401, repetição de GET, evento de troca de senha). 23 serviços chamavam o `fetch` global, cada um repetindo `credentials: "include"` (118×), cabeçalhos, leitura de erro (3 formatos diferentes: `errorData.error`, `errorData.message`, texto puro) e sem timeout nem cancelamento.

**Depois.**

| Camada | Arquivo | Responsabilidade |
| --- | --- | --- |
| Transporte | `services/http/transport.ts` | timeout por tipo de operação, combinação de sinais de cancelamento, classificação (rede × timeout × cancelamento). Não conhece autenticação |
| Cliente | `services/http/apiClient.ts` | `apiFetch` (substitui o interceptor, mas **explícito**): cookies, `Content-Type`, refresh único no 401, repetição só de GET em erro de rede, evento `PASSWORD_CHANGE_REQUIRED`; `apiJson`/`apiText`/`apiBlob` |
| Erros | `utils/httpError.ts` | `ApiError` (já existia), `ApiTransportError`, `InvalidResponseError`, `isAbortError`, `isOutcomeUncertain`, opção `plainText` em `readApiError` |

`window.fetch`, o `fetch` do Next.js e bibliotecas externas **não são mais tocados**. `authService` usa só o transporte (rotas de autenticação nunca fazem refresh). Todos os serviços da API passam por `apiFetch`; `cepService` (ViaCEP) também, mas sem cookies.

**Mudanças de comportamento (intencionais).**

| Antes | Agora |
| --- | --- |
| GET cancelado era repetido 2× (o laço de retry capturava o `AbortError`) | cancelamento e timeout **nunca** são repetidos; só `TypeError` de rede em GET |
| Falha de rede em escrita: "Não foi possível conectar ao servidor" | "Não foi possível confirmar se a operação foi concluída. Verifique o resultado antes de repetir a ação." (resultado incerto) |
| Erros com `errorData.error` (título) como mensagem em alguns serviços | `message` > `mensagem` > `erro`; `error` nunca é a mensagem |
| Fallback sem status | `"<fallback> (HTTP <status>)"`, e `status`/`requestId`/`retryAfter` preservados (`ApiError`) |
| Download de arquivo vazio baixava 0 bytes | `InvalidResponseError` |

**Timeouts.** Leitura 30 s; escrita 60 s; transferência 120 s (exportações, PDF/XML/Excel, upload `FormData`, emissão/cancelamento de boleto e NF, backup); ticket do WebSocket 10 s; Server Actions (Google) 10 s. O prazo cobre até os cabeçalhos da resposta; o `apiBlob` usa o de transferência por padrão.

**Serviços com tratamento próprio mantido (justificado).** `cieloService` (interpreta o corpo estruturado de 409/422: `precisaConfirmar`, `erros[]`) e `bulkNotificationService` (extrai a URL de autorização do `message`, regra de domínio; o erro genérico usa `readApiError`). `userAdminService` só tem validações locais. O restante usa `readApiError`.

### 23.3 FRONT-022 — Timeout, cancelamento e corrida

| Problema | Correção |
| --- | --- |
| `useTransaction`: `isLoading` único para tudo; resposta antiga sobrescrevia a nova; consulta anterior seguia após mudar o filtro | consulta "a última vence" por tipo (aborta a anterior e **descarta** resposta que chegue depois, mesmo que o serviço ignore o sinal); loading por **contador** (`isFetching`/`isMutating`); leituras abortadas ao desmontar; **escritas e exportações nunca são abortadas** |
| `lancamentos`: três totais em sequência (uma consulta velha podia cancelar uma nova) | disparados em paralelo (`Promise.all`), de modo que uma chamada antiga é substituída por inteiro |
| `useCombinedScores`: sem proteção contra resposta antiga ao trocar cliente/página | identificador de requisição vigente; cliente com flag de cancelamento |
| `useRealtimeSocket`: ticket sem timeout curto nem cancelamento | `AbortController` + 10 s |
| `frete/page`: `setTimeout(async)` sem `try/catch` — falha deixava "Calculando..." para sempre | `try/catch/finally`, timer limpo ao desmontar |

**Operações de escrita sem resposta** (timeout/rede): `ApiTransportError.outcomeUncertain`; a mensagem pede verificação e **nunca** sugere repetir; há uma única chamada. A mensagem de desfecho incerto **do backend** (boleto) segue integral (limite de 600 caracteres).

### 23.4 FRONT-010 — Hooks

`useBillet` e `useInvoice` repetiam ~20 blocos `setIsLoading(true)…finally false` e recriavam as funções a cada render, o que forçava 6 `biome-ignore`. Agora usam `useOperationTracker` (contador + `track` estável) e `useCallback`. Removidas as supressões em `lancamentos` (2), `CashFlow`, `NfSemBoletoTab`, `BoletosAbertosTab`, `useCombinedScores` (1) e o `eslint-disable` em `compras/page`. **Mantidas (justificadas):** `refreshKey` intencionalmente fora do efeito (`ClientSummaryCards`, `PurchaseFilesTable`, `useCombinedScores`) e `MaskedDecimalInput`.

### 23.5 FRONT-020 — Feedback

| Ocorrência | Contexto | Tratamento |
| --- | --- | --- |
| `alert()` em `lancamentos` (sucesso e erro da edição) | sucesso / erro | `showSuccess` / `showError` (sistema de toasts já existente) |
| `alert()` em `frete` | aviso de validação | `showError`; e falha do cálculo agora também é avisada |
| `confirm()` / `prompt()` | — | nenhuma ocorrência |

Exclusão de lançamento já usava `ConfirmDeleteModal` (testado: cancelar não exclui e não notifica). Resultado incerto aparece como erro com a orientação de verificar, não como falha comum. `test/architecture.test.ts` impede a volta de `alert/confirm/prompt`.

### 23.6 FRONT-027 — Download e impressão

`utils/fileDownload.ts`: `downloadBlob` (recusa arquivo vazio, normaliza o nome, reempacota o MIME **sem alterar os bytes**, anexa o `<a>` ao DOM, revoga a Object URL com atraso de 30 s para não cancelar downloads grandes, inclusive em falha), `printInNewWindow` (avisa quando o pop-up é bloqueado), `sanitizeFilename`, `MIME_TYPES`. Substituiu **18** cópias da sequência `createObjectURL → <a> → click → revoke` (boletos, DANFE, XML fiscal, extratos, relatórios, tabela de preços, exportações) e 3 fluxos de impressão. Pré-visualizações em `iframe`/imagem continuam com Object URL própria, sempre revogada (o teste de arquitetura exige o par). Nomes, formatos e conteúdo dos documentos não mudaram, salvo o `/` do nome da exportação Excel do mês anterior, que passa a `_`, como o navegador já fazia.

### 23.7 Verificação por mutação

28 defeitos foram reintroduzidos um a um e a suíte falhou em todos (restauração por cópia exata): repetição de escrita, laço de refresh, refresh sem compartilhamento, backend indisponível virando logout, timeout inoperante, cancelamento ignorado, `AbortError` repetido, `error` como mensagem, resultado incerto não reconhecido, consulta sem "última vence", resposta velha não descartada, loading booleano, sem cancelamento ao desmontar, `window.fetch` reintroduzido, `alert()` reintroduzido, arquivo vazio aceito, Object URL sem revogar, loading preso em falha no frete, entre outros. Dois mutantes sobreviveram na primeira rodada (descarte de resposta já resolvida e loading preso no frete) e geraram testes novos. O build ainda pegou um defeito que `tsc` e Vitest não pegam (diretiva `"use client"` fora do topo, em `cepService`), hoje coberto por teste.

### 23.8 Pendências

| Tipo | Item |
| --- | --- |
| Técnica | `sendToClients` (envio em lote por cliente) conta um timeout como "falhou"; o e-mail pode ter saído. Precisa de decisão de produto sobre como relatar o resultado incerto por destinatário |
| Técnica | `fetchWithNetworkRetry` ainda repete **todo** GET em erro de rede (3 tentativas), inclusive consultas que o usuário abandonou sem cancelar; só os hooks migrados cancelam |
| Técnica | Os prazos (30/60/120 s) são estimativas sem medição em produção |
| Técnica | `useDashboard` ainda usa um `isLoading` booleano (protegido por `signal.aborted`) |
| Técnica | Outros hooks (`useClient`, `usePurchase`, etc.) não foram auditados um a um quanto a corridas |
| Visual | Nenhuma tela foi aberta em navegador: toasts, impressão, pop-up bloqueado e downloads só foram verificados em jsdom |
| Externa | CI do GitHub não executada |
| Autorização | FRONT-001 (dependências e vulnerabilidades) e FRONT-007 (decisão semana: sábado × domingo) seguem pendentes e fora do escopo |

## 24. Etapa 4.1 — Fechamento de concorrência, resultado incerto e confiabilidade

Estado: **implementada localmente, sem commit, push, merge, PR nem deploy.** Só o frontend foi alterado; o backend foi apenas **lido** para conhecer o contrato de notificações. Nenhum e-mail enviado, nenhuma chamada real; tudo com mocks.

### 24.1 Ponto de partida e ambiente

| Item | Valor |
| --- | --- |
| Branch / HEAD | `marcosffp/etapa-3-datas-integridade` / `d938be83` (Etapas 3 e 4 ainda só no working tree) |
| Ambiente | Node 22.24.0 / npm 10.9.11 |
| Baseline | 39 arquivos / **656** testes; `tsc` e `biome` limpos |
| Final | 45 arquivos / **789** testes |

### 24.2 PEND-01 — Resultado incerto em `sendToClients`

**Contrato do backend (lido, não alterado).** `POST /api/notifications/client/documents` (uma requisição por cliente) responde **200** com `{ success, message, emailStatus, whatsappStatus }` (`"OK"`, `"FALHA"` ou `"N/A"` por canal). Falhas de aplicação (cliente sem e-mail etc.) são `NotificationException`. **Não há idempotência, rastreamento por envio nem consulta de status** (busca no backend: nenhuma ocorrência), então o resultado de um envio sem resposta **não pode ser verificado pelo sistema**.

**Defeitos encontrados.**

| # | Defeito |
| --- | --- |
| 1 | Timeout/rede/cancelamento contavam como **falha**; o usuário podia reenviar e duplicar a mensagem |
| 2 | HTTP 200 com `success: false` ("Falha no envio") era contado como **enviado** (só `response.ok` era lido) |
| 3 | Falha parcial (canal `BOTH`: e-mail `OK` + WhatsApp `FALHA`) perdia a informação de que o e-mail já saiu |
| 4 | O hook e o modal mostravam `error.message` cru (o texto de resultado incerto nunca chegava ao usuário) |

**Classificação por destinatário (`RecipientOutcome`).**

| Resultado | Critério |
| --- | --- |
| `sent` | corpo `success: true` |
| `failed` | corpo `success: false`, ou erro de aplicação (400/413/500…); guarda `deliveredChannels` em falha parcial |
| `uncertain` | timeout (cabeçalhos ou corpo), rede, corpo ilegível ou sem `success`, 408/502/503/504, cancelamento **com a requisição em andamento** |
| `notAttempted` | lote interrompido antes de este destinatário (nada saiu) |

`totalFailed` conta **só** falhas confirmadas; o incerto tem `totalUncertain`/`uncertainRecipients`. `sendBulkNotifications(request, { signal })` interrompe o lote (cancelar no navegador não cancela no servidor). **Apresentação:** `resolveBulkUiAction` (função única, usada pela tela e pelo modal) dá prioridade ao incerto sobre o sucesso: o formulário não é concluído nem o rascunho apagado, o aviso (`showWarning`, no mesmo sistema de toasts) cita os nomes, diz que pode ter sido entregue e manda verificar antes de reenviar.

**Limite.** A UI de "Cancelar envio" não existe; o `signal` só é usado por testes e por futura tela. Desmontar a tela **não** interrompe o lote (comportamento mantido).

### 24.3 PEND-02 — Retry de GET e cancelamento

O sinal já era propagado a cada tentativa e a espera do retry já era cancelável (Etapa 4). Lacuna fechada: após um 401, o cliente ainda gastaria uma rotação de refresh para uma consulta **já abandonada**; agora verifica o sinal antes do refresh. Política de retry inalterada (só GET, só `TypeError` de rede, 3 tentativas, 500/1500 ms). Cobertos: antes da 1ª tentativa, durante a requisição, entre tentativas, durante a espera, após o 401, substituição por consulta nova, escrita sem retry.

### 24.4 PEND-03 — Timeout durante o corpo

**Antes:** o timer era desligado ao chegarem os cabeçalhos; um corpo travado pendurava indefinidamente. **Agora** `transportFetch` devolve uma `Response` com corpo em *stream* (repassa os bytes, sem buffering; `highWaterMark: 0`, lido só quando o consumidor pede). **O prazo no corpo é de INATIVIDADE**: cada leitura tem `timeoutMs` para entregar o próximo pedaço; download longo que progride não expira, corpo travado expira (antes dos cabeçalhos o prazo é total). Expiração → `ApiTransportError(timeout)`, **incerto em escritas**. Cancelamento do chamador continua valendo durante o corpo. Timer e listeners são liberados em sucesso, erro, cancelamento e quando o consumidor desiste (`cancel`). O retry não cobre falhas de corpo. Limitação: a `Response` devolvida é uma reconstrução (mesmos `status`, `statusText`, cabeçalhos e corpo); `url`/`redirected` não são repassados (ninguém os usa).

### 24.5 PEND-04 — Auditoria dos hooks

Mecanismo novo: **`useLatestQuery`** (consulta "a última vence" por chave, extraído do `useTransaction`, que passou a usá-lo). Complementa o `useOperationTracker`: o contador resolve operações simultâneas, mas não descarta resposta antiga. O `useOperationTracker` **não precisou de mudança**.

| Hook | Problema | Correção |
| --- | --- | --- |
| `useDashboard` | loading booleano; sem proteção contra resposta antiga quando o chamador não cancela | `useLatestQuery` (+ sinal do chamador encaminhado) |
| `useClient` | `isLoading` único para 3 operações | `useOperationTracker` |
| `usePurchase`, `useCombinedScore`, `useCapturaNota` | `run` privado com booleano compartilhado (código duplicado) | `useOperationTracker` |
| `useReport` | duas gerações simultâneas derrubavam o loading uma da outra; erro sem mensagem de incerto | tracker + `getErrorMessage` |
| `useBankBalance` | `refetch` sem cancelamento; resposta antiga podia sobrescrever | `useLatestQuery` |
| `useCieloRecebimentos` | recarregar duplicado/ desmontar sem cancelar | `useLatestQuery` (+ `signal` no serviço) |
| `useCep` / `useClientForm` | CEP antigo podia preencher o endereço; **closure desatualizada**: `handleCepBlur` restaurava erros que a busca acabara de limpar | latest-wins (+ `signal` no serviço) e atualização funcional de `formErrors` |
| `useBackup` | o fim do backup derrubava o loading da consulta de armazenamento que ele dispara; erro sem mensagem de incerto; resposta antiga de armazenamento | contadores separados (escrita × leitura), `getErrorMessage`, latest-wins |
| `useTabelaPrecoCliente` | `tabela.id` capturado por closure: resposta de uma tabela antiga sobrescrevia a aberta depois; "confirmar em lote" puxava o usuário de volta | tabela atual por referência, `applyIfCurrent`, latest-wins; funções estáveis |
| `useUpload`, `useFreightConfig`, `useFiscalProduct`, `useConversaoCaixa` | loading booleano; erro de escrita sem mensagem de incerto | tracker + `getErrorMessage` |
| `useBillet`, `useInvoice`, `useTransaction`, `useCombinedScores`, `useRealtimeSocket` | já corrigidos na Etapa 4 | sem alteração (consolidados) |
| `useAccountingRecipients` | analisado: `cancelled` evita atualização tardia, `loaded` evita repetir, GET idempotente | **correto**, sem alteração |
| `useStatementImport` | analisado: duplo envio bloqueado pela tela (`isGenerating`); erro de escrita já usa `getErrorMessage` | **correto**, sem alteração |
| `useCountUp` | animação, sem HTTP; cancela o frame no cleanup | **correto** |
| `AuthContext` | revisado nas Etapas 2/3 e coberto por 40+ testes | fora desta etapa |

### 24.6 Verificação por mutação

33 defeitos reintroduzidos um a um; a suíte falhou em todos. Cinco sobreviveram na primeira rodada e geraram correções: timer de cancelamento do consumidor no corpo, cancelamento antes do envio na contabilidade, uma checagem redundante (removida, mutante equivalente) e a ligação do modal (agora com teste).

### 24.7 Pendências

> **Atualização:** vários itens abaixo foram fechados nas Etapas 4.2 a 4.4; ver a seção 25.7.

| Tipo | Item |
| --- | --- |
| **Backend** | Sem idempotência (chave de envio) nem consulta de status de notificação: um envio incerto só pode ser verificado manualmente (com o destinatário). Pedido: `Idempotency-Key` em `client/documents` e/ou `GET` de status por envio |
| Backend | Distinguir no corpo de erro de gateway × aplicação (hoje 502/503/504 são tratados como incertos por precaução) |
| Decisão de negócio | O envio parcial (sucesso + incerto) mantém o formulário aberto: confirmar se o usuário prefere outro fluxo |
| Técnica | Não há botão "Cancelar envio"; desmontar a tela não interrompe o lote |
| Técnica | Os prazos (30/60/120 s) seguem sem medição em produção |
| Técnica | `useStatementImport` marca resultado incerto como `status: "error"` (a mensagem pede verificação, o status não distingue) |
| Visual | Nenhuma tela aberta em navegador (toasts, modal, downloads só em jsdom) |
| Externa | CI do GitHub não executada |
| Autorização | FRONT-001 e a decisão de semana (FRONT-007) seguem fora do escopo |

---

## 25. Etapas 4.2 a 4.4 — Idempotência, status, cancelamento e testes em navegador

Estado: **implementada localmente, sem commit, push, merge, PR nem deploy.** Altera backend **e** frontend. Nenhum e-mail, WhatsApp ou banco real foi acionado: os testes do backend usam MySQL em contêiner e provedores simulados; os de navegador usam um backend simulado.

### 25.1 O que muda para o usuário

| Antes | Agora |
| --- | --- |
| Resposta perdida num envio = o usuário clicava de novo e a mensagem duplicava | Cada clique gera **uma chave**; o backend registra o envio antes de falar com o provedor e **nunca envia duas vezes** a mesma (chave, destinatário) |
| Sem como saber se um envio incerto saiu | O frontend consulta `GET /api/operations/{chave}`; se o servidor já decidiu, a tela mostra o resultado real; se não der para saber, fica **incerto**, com "Verificar status" |
| Sem cancelar | "Cancelar envio" / "Cancelar importação": o que **não começou** não é enviado; o que já saiu ou está em andamento **não é desfeito** (a tela diz isso) |
| Importação de extratos sem proteção de repetição | Mesma chave e mesma consulta de status; "Gerar" fica bloqueado enquanto houver resultado incerto |

### 25.2 Backend

- Migration **V39**: `idempotent_operation` e `idempotent_operation_item` (chave única global; itens com FK e `ON DELETE CASCADE`).
- `IdempotentOperationService`: *claim* atômico por `INSERT … ON DUPLICATE KEY UPDATE id = id` e `UPDATE … WHERE status = <esperado>` (compare-and-set), em transações curtas, **fora** da chamada ao provedor (mesma fronteira T1 / chamada externa / T2 do `ExternalOperationService`).
- Endpoints `POST /api/operations` (registrar, idempotente), `GET /api/operations/{id}` (estado real; **nunca** dispara envio) e `POST /api/operations/{id}/cancel`. `Idempotency-Key` aceito em notificações e na importação de extratos.
- Item preso em `PROCESSING` além de `operations.processing-timeout` (15 min) vira `UNKNOWN`, nunca é reenviado (`IdempotentOperationRecovery`).
- Provedores: falha **confirmada** (número inválido, recusa do provedor) separada de **desconhecida** (queda depois do envio; parte já entregue no WhatsApp). `NotificationOutcomeUnknownException`.
- **Garantia, sem exagero:** "no máximo uma vez, por iniciativa nossa". Os provedores não oferecem idempotência; se a queda ocorre depois de o provedor aceitar, o resultado é `UNKNOWN`, não "enviado".

### 25.3 Frontend

`operationService`, `operationResolution` (consulta por destinatário, com espera enquanto `PROCESSING`), `utils/idempotency` (chave por clique, reutilizada), `useBulkSendOperation`, `BulkSendStatus`, `useStatementImport` (estados `processing/succeeded/failed/unknown/cancelled`) e fiação nas telas de notificações, no modal de envio de documentos e em lançamentos.

**Defeito encontrado pelo teste de navegador (corrigido).** Quando o backend perde a conexão no meio da resposta, o proxy `rewrites()` do Next responde **HTTP 500 em texto puro** ("Internal Server Error", `ECONNRESET`). O frontend tratava qualquer 500 como **falha confirmada**; ou seja, uma resposta perdida aparecia como "falhou" e convidava a reenviar. Agora `isGatewayFailure` (`utils/httpError.ts`) classifica como **incerto** 408/502/503/504 e qualquer 5xx **sem corpo de erro do backend**; um 500 com JSON da aplicação continua sendo falha confirmada. Os testes de navegador falharam em 3 de 7 cenários antes da correção e passam depois.

### 25.4 Tabela de timeouts

Ordem pretendida, do menor para o maior: **provedor < frontend < proxy < recuperação de itens presos.** Assim a tela desiste antes do proxy e o servidor só dá um item por perdido muito depois de qualquer envio legítimo.

| Camada | Valor | Onde |
| --- | --- | --- |
| Backend → e-mail/WhatsApp (REST) | conexão 30 s, leitura 30 s | `config/email/RestTemplateConfig` |
| Backend → Gmail SMTP | 10 s / 10 s | `gmail.smtp.*` |
| Backend → Sicoob/BB (mTLS) | resposta 30 s por chamada | `MtlsRestTemplateFactory` |
| Backend → Focus NFe | conexão 10 s, leitura 100 s | `FocusNfeRestTemplateConfig` |
| Backend → Gemini | 60 s | `gemini.timeout.ms` |
| Backend, requisições assíncronas | 180 s | `spring.mvc.async.request-timeout` |
| Frontend, leitura (GET/HEAD) | 30 s | `HTTP_TIMEOUT_MS.read` |
| Frontend, escrita (POST/PUT/PATCH/DELETE) | 60 s | `HTTP_TIMEOUT_MS.write` |
| Frontend, envio com arquivo, importação de extratos, exportações | 120 s | `HTTP_TIMEOUT_MS.transfer` |
| Proxy do Next (`/api/*` → backend) | 300 s | `experimental.proxyTimeout` |
| Backend, item preso em `PROCESSING` → `UNKNOWN` | 15 min | `operations.processing-timeout` |

Limites conhecidos: (1) WhatsApp com vários documentos espera 2 s entre eles e até 30 s por chamada, então um cliente com muitos anexos pode passar de 120 s no frontend. Nesse caso a tela vai a **incerto** e a consulta de status resolve; não há duplicação, mas há espera. (2) Nenhum desses prazos foi **medido em produção**.

### 25.5 Testes

| Camada | Resultado |
| --- | --- |
| Frontend (Vitest, Node 22.24.0 / npm 10.9.11) | **46 arquivos / 803 testes** passando; `tsc` e `biome` limpos |
| Backend (`mvn verify`, JDK 25) | **1062 testes, 0 falhas, 3 ignorados**; spotless limpo; inclui os testes com **MySQL real** (Testcontainers) de idempotência, concorrência, cancelamento e recuperação |
| Navegador (Playwright + Chrome, `npm run test:e2e`) | **7 cenários** passando em ~16 s |

Cenários de navegador: envio confirmado (3 clientes, **uma chave**, 3 envios); cancelar envio (1 envio, 1 cancelamento); resultado incerto sem reenvio automático + "Verificar status"; importação com sucesso; importação com resposta perdida e servidor já concluído (confirma pelo status, **uma** importação); importação incerta bloqueando nova importação até verificar; cancelar importação (o BB não roda).

**Corrigido durante o fechamento.** (a) Um **deadlock real** em `cancel` concorrente com `claim` (ordem de locks invertida: `cancel` mexia nos itens antes da operação). `cancel` agora trava a linha da operação primeiro (`lockRow`), na mesma ordem do `claim`; o teste de concorrência com MySQL real passou 5 vezes seguidas. (b) 13 testes antigos do frontend que supunham "erro de rede ⇒ uma chamada só"; os `fetch` simulados passaram a rotear `/operations` (`stubSendFetch`, `sendCalls`). (c) 6 testes do backend com expectativas antigas: 3 de mensagens do WhatsApp (agora distinguem desconhecido de falha confirmada, e sem o prefixo duplicado), a lista de migrations (V39), o arquivo de rotas congelado (+3 rotas de `/api/operations`, conferido linha a linha) e a validação do Hibernate da V38 (o pacote passou a incluir as entidades da V39).

### 25.6 Limites desta verificação (o que NÃO foi provado)

- Os testes de navegador rodam contra um **backend simulado** (`e2e/mock-backend.mjs`), não contra o real. Cobrem o frontend em Chrome de verdade, no build de produção, com o proxy do Next de verdade; **não** cobrem a integração frontend ↔ backend real nem provedores reais.
- A "resposta perdida" é simulada **derrubando a conexão**, que é o que o navegador vê. **Timeouts reais de 60/120 s não foram esperados** em navegador; os prazos são cobertos por `transport.test.ts` (relógio simulado).
- Só **Chrome** foi testado; nenhum outro navegador, nenhum celular.
- O CI do GitHub **não** foi alterado nem executado: `test:e2e` roda localmente (precisa do Chrome instalado; no CI seria `npx playwright install chrome` e um passo novo no workflow). O e2e usa `next build` direto, sem `check-env` (que exige `BACKEND_URL` https em produção).
- Backend: 3 classes ficam **ignoradas** por desenho (`SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest`, `CombinedScoreStatusHistoryIntegrationTest`): só rodam com `-Dschema.validate.url=…` apontando para um banco com o esquema de produção, que não foi usado aqui. Logo, a V39 foi validada em MySQL de contêiner, **não** sobre uma cópia do banco de produção.
- Decisão de negócio pendente: com envio parcial (sucesso + incerto) o formulário continua aberto; confirmar se o usuário prefere outro fluxo.

### 25.7 Status das pendências da seção 24.7

| Pendência | Situação |
| --- | --- |
| Backend sem idempotência nem consulta de status | **Resolvida** (25.2) |
| Distinguir erro de gateway × aplicação | **Resolvida no frontend** por `isGatewayFailure` (5xx sem corpo do backend). O backend continua sem um código próprio para isso |
| Não há botão "Cancelar envio" | **Resolvida** (cancela o que não começou; não desfaz o que saiu) |
| Prazos sem medição em produção | **Segue pendente** (25.4) |
| `useStatementImport` marcava incerto como erro | **Resolvida** (fase `unknown`) |
| Nenhuma tela em navegador | **Parcial**: 7 cenários, só Chrome e backend simulado (25.6) |
| CI do GitHub não executada | **Segue pendente** |

## 26. Etapa 5 — Segurança, vulnerabilidades e endurecimento

Ambiente: Node 22.24.0, npm 10.9.11 (instalados no scratchpad; o Node 26 local quebra o jsdom), JDK 25.0.5 para o backend. `npm ci` a partir do lockfile existente. **Nenhuma** integração real foi chamada (Focus, bancos, R2, Gemini, WhatsApp, Google, OpenWeather, Cielo, OSM, OSRM). Sem commit, push, PR, merge ou deploy.

### 26.1 Ponto de partida

Repositório `ICEI-PUC-Minas-PPLES-TI/plf-es-2025-2-ti4-1247100-hortifruti-sl`, branch `marcosffp/etapa-5-seguranca`, HEAD `dfc4a6e9` (merge da PR #506). Working tree **limpo** e nada em staging no início; portanto não havia alterações preexistentes a preservar. `Codigo/Back` não foi modificado.

### 26.2 Dependências (FRONT-001)

`npm audit` no início (reexecutado, não herdado): **4 vulnerabilidades — 1 crítica, 1 alta, 2 moderadas**.

| Pacote | Antes | Depois | Tipo | Severidade | Advisories (resumo) | Resultado |
| --- | --- | --- | --- | --- | --- | --- |
| `next` | 16.2.11 | **16.5.3** | direta | crítica | 16 advisories no intervalo `…16.4.4` (RCE em otimização de imagem AVIF/SVG e `next/og`, DoS em Server Actions `GHSA-p3m5-59mp-jv5r`, cache poisoning SSG/ISR, SSRF em otimização de imagem, injeção de resposta entre clientes, exposição de cookie HttpOnly no Edge runtime, entre outros) | Corrigido (16.5.3 = `latest` e `wanted`, dentro de `^16`) |
| `sharp` | 0.35.3 | **0.35.6** | transitiva (do `next`) + override | alta | libheif (`GHSA-g89c-p67h-r497`, `GHSA-2jg2-4ch7-h545`) e librsvg (`GHSA-wq5f-xc86-pv6w`), faixa `<=0.35.5-rc.1` | Corrigido |
| `semver` | 7.8.5 | **7.8.6** | transitiva (do `sharp`) | moderada | ReDoS `GHSA-rfgr-cjwv-66j6` (7.0.0–7.8.5) | Corrigido |
| `baseline-browser-mapping` | 2.10.42 | **2.11.45** | transitiva (do `next`) | moderada | DoS `GHSA-w5vr-8v7q-w6rv` (`<2.11.0`) | Corrigido |

Resultado: `npm audit` → **0 vulnerabilidades**. Nenhum `--force`; `npm audit fix` não foi usado (a atualização foi feita por versão explícita em `package.json` + `npm install`). O diff do lockfile contém só `next`, `sharp` e seus binários por plataforma, `semver`, `baseline-browser-mapping`, `@next/safe-image-optimization*` (novo, exigido pelo `next@16.5.3`) e mais um pacote de suporte com bump de patch (`1.11.2 → 1.11.3`, não identificado); nenhuma dependência direta além de `next` mudou.

**Aplicabilidade ao projeto (leitura de código):** o app usa `next/image` (6 arquivos), não usa `next/og`, `use cache` nem Edge runtime próprio. Os advisories de otimização de imagem e de Server Actions são, portanto, aplicáveis; os de `use cache`/`next/og` não. A correção por versão cobre todos independentemente disso.

**Limite da verificação:** os advisories foram identificados pela saída do `npm audit` (ranges e IDs), **não** foram lidos um a um nos textos originais do GitHub, e a plataforma de hospedagem segue não confirmada. "Corrigido" significa "a versão instalada está fora de todos os intervalos afetados", não "exploração testada".

`npm outdated` (não atualizados, sem vulnerabilidade, fora do escopo): `@biomejs/biome` 2.5.2→2.6.11, `@playwright/test` 1.56.1→1.66.1, `tailwindcss`/`@tailwindcss/postcss` 4.3.2→4.3.5, `chart.js` 4.5.1→4.6.3, `react-toastify` 11.1.0→11.2.0, `@types/*`. Majors disponíveis e **deliberadamente não** aplicados: `@mui/material` 9 (sem uso), `jsdom` 31, `vitest` 5, `typescript` 7, `react`/`react-dom` 19.1→19.3 (peer do Next aceita `^19`; sem advisory, sem justificativa para trocar agora), `react-chartjs-2` 6, `lucide-react` 1.x, `@types/node` 26. Classificação incorreta (`leaflet*` em `devDependencies`, `@types/qrcode` em `dependencies`) e pacotes sem uso (`@mui/*`, `@emotion/*`) seguem como FRONT-012.

### 26.3 Server Actions e pontos de entrada

Inventário completo (`grep "use server"`): 2 arquivos, **3 ações**. Todas são endpoints POST públicos; nenhuma outra Server Action existe. O Next verifica `Origin` × `Host` em Server Actions por padrão (proteção CSRF embutida).

| Ação | Autenticação | Entrada | Destino | Achados e correções |
| --- | --- | --- | --- | --- |
| `getPlacesAutocomplete` | `requireAppUser()` (backend `/auth/me`, fail-closed, exige MANAGER/EMPLOYEE e `mustChangePassword≠true`) | texto ≥3, truncado em 200, codificado | `maps.googleapis.com` (fixo) | **Novo:** `redirect:"error"`; `response.ok`; previsões malformadas descartadas; log sem o objeto de erro (URL com a chave) |
| `getPlaceDetails` | idem | `place_id` por regex `^[A-Za-z0-9_-]{1,300}$` e `encodeURIComponent` | `maps.googleapis.com` (fixo) | **Novo:** `redirect:"error"`; `response.ok`; log seguro |
| `getRoute` | idem | 4 números finitos | `router.project-osrm.org` (fixo) | **Novo:** faixa de coordenadas; `redirect:"error"`; `response.ok`; validação de cada ponto devolvido; teto de 50 000 pontos; log seguro |

`getServerSessionUser` (usado por todas): **novo** `redirect:"error"` na chamada a `GET {BACKEND_URL}/auth/me`, para que o cookie do chamador nunca seja reenviado a um destino de redirecionamento. Já tinha prazo de 5 s.

**SSRF:** em nenhuma ação a entrada do usuário altera host, protocolo ou porta; os hosts são literais no código e a entrada só chega a *path/query* já codificados ou numéricos. Redirecionamentos são recusados. As respostas externas são filtradas para um formato fixo antes de voltar ao cliente. Não há proxy arbitrário. Teste: o conjunto de hosts chamados é exatamente `{maps.googleapis.com, router.project-osrm.org}` mesmo com entradas como `http://169.254.169.254/...`.

**Ponto de entrada adicional:** o `rewrites()` de `/api/:path*` → `${BACKEND_URL}/:path*` é um proxy para destino **fixo por configuração** (o host não é influenciável); a autorização é do backend. Não é SSRF.

**Abuso e custo (B.3):** timeout de 10 s e entrada limitada já existiam. **Não** foi implementado rate limit em memória: com várias instâncias/reinícios ele não oferece proteção real e daria falsa sensação de segurança. A proteção adequada é (a) limite por usuário no backend/gateway e (b) cota e restrição da chave no Google Cloud. Registrado como pendência (26.9, P-01).

### 26.4 Cookies, sessão, refresh, logout e CSRF

Revisão do código existente (frontend e `AuthController`/`SecurityFilter` do backend), **sem alterar a arquitetura**:

| Item | Situação |
| --- | --- |
| `auth_token` e `refresh_token` | `HttpOnly`; `Secure` e `SameSite` vêm de `auth.cookie.*`: **`Secure=true`, `SameSite=None` em `prod` e `hml`**; `Secure=false`, `Lax` no perfil padrão (dev). `Path=/` (acesso) e `Path=/api/auth` (refresh). Expiração por `tokenConfiguration`. |
| Tokens no navegador | Nenhum em `localStorage`/`sessionStorage` (teste estático novo em `src/test/security.test.ts`); nenhum em URL. O que há em storage: preferências de visualização, favoritos, rascunho de notificação. |
| Refresh/401 | Cobertos por `apiClient.test.ts` (refresh único compartilhado por requisições concorrentes; sem laço; refresh recusado → `/login` uma vez; backend fora durante o refresh **não** desloga; GET repetido, escrita nunca; cancelamento antes do refresh não gasta rotação). Nenhuma regressão. |
| `mustChangePassword` | Fluxo da Etapa 2 preservado; Server Actions recusam essas contas (`session.test.ts`). Nenhuma regra de perfil alterada. |
| CSRF | `csrf().disable()` no Spring (API stateless); a defesa é a checagem de `Origin` em métodos não seguros no `SecurityFilter` + `CorsFilter`, testada no backend (`SecurityFilterChainRealTest`, 38 testes, inclui "Origin forjada → 403"). Server Actions têm a checagem do Next. **Lacuna aceita:** requisição sem `Origin` passa (clientes não-browser, p.ex. webhook); navegadores modernos enviam `Origin` em POST/PUT/DELETE. |
| **Observação (decisão, não alterada)** | Em produção o navegador fala **só com o próprio domínio do front** (`/api` é *rewrite* same-origin), então o cookie poderia ser `SameSite=Lax`, que seria uma camada adicional de CSRF. `None` foi escolhido porque o comentário do backend assume front e back em domínios diferentes e o WebSocket vai direto ao backend. Mudar exige validar o WebSocket e o pareamento de dispositivo em ambiente real → P-04. |

**Não coberto por teste novo nesta etapa:** logout durante requisição em andamento e "corrida" login × refresh × logout além do que `AuthContext*.test.tsx` e `apiClient.test.ts` já cobrem. Não foi encontrada falha, mas também não foi provado. A reutilização de refresh token e a revogação são do backend (`AuthenticationEndToEndMysqlTest`, **não executado**: exige Docker).

### 26.5 CSP e headers

Código movido para `src/config/securityHeaders.ts` (testável); `proxy.ts` só gera o nonce e chama `buildCsp`; `next.config.ts` usa `staticSecurityHeaders`.

| Diretiva | Valor (produção) | Justificativa |
| --- | --- | --- |
| `default-src` | `'self'` | base restritiva |
| `script-src` | `'self' 'nonce-…' 'strict-dynamic'` | nonce por requisição preservado; **sem** `unsafe-inline`/`unsafe-eval` (este só em dev) |
| `style-src-elem` | `'self' https://fonts.googleapis.com` | Poppins vem de `@import url()` em `globals.css`. **Removido** `cdn.jsdelivr.net` |
| `style-src-attr` | `'unsafe-inline'` | `style=""` dinâmico do React e do Leaflet; `<style>` injetado continua bloqueado |
| `img-src` | `'self' data: blob: https://*.tile.openstreetmap.org` | **Novo:** tiles do mapa (FRONT-006) |
| `font-src` | `'self' https://fonts.gstatic.com` | arquivos da Poppins. **Removido** jsdelivr |
| `connect-src` | `'self' https://viacep.com.br` + API absoluta + `NEXT_PUBLIC_WS_URL` (se definidos) | CEP direto do navegador; WebSocket direto ao backend |
| `frame-src` | `'self' blob:` | impressão/PDF via blob |
| `object-src` | `'none'` | **Novo** |
| `base-uri`, `form-action` | `'self'` | |
| `frame-ancestors` | `'none'` | |

Headers estáticos: `Strict-Transport-Security` (2 anos, `includeSubDomains`, `preload`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, **novo** `Permissions-Policy: camera=(self), microphone=(), geolocation=(), payment=(), usb=(), interest-cohort=()` (câmera mantida para captura de nota e pareamento), **novo** `poweredByHeader: false`, e `productionBrowserSourceMaps: false` explícito (verificado: 0 `.map` em `.next/static`).

**Violação real encontrada e corrigida:** `react-toastify` v11 injeta um `<style>` em runtime, bloqueado pela CSP (`style-src-elem inline` no `/login`, preexistente). Como o CSS já é importado em `layout.tsx`, o efeito visual era nulo, mas gerava violação em toda página. Os 5 arquivos que importam `react-toastify` passaram a usar `react-toastify/unstyled` (todos, porque `toast` e `ToastContainer` precisam vir do mesmo módulo). Depois disso, `/login` e `/notificacoes` carregam com **0 violações**.

**Observações:** (1) com `'strict-dynamic'` (padrão do nonce no Next), `<script>` criado dinamicamente é permitido por especificação; a defesa é nonce + sem handlers inline + sem eval, não a proibição de `createElement('script')`. Verificado no Chrome que handler inline e CDN fora da lista são bloqueados. (2) `unsafe-eval` ausente é verificado por header, não por `eval()` no teste, pois código executado via CDP do Playwright escapa da CSP. (3) HSTS e redirecionamento HTTP→HTTPS: o header é emitido pelo Next, mas se a plataforma/proxy também o emite não foi verificado → P-03.

### 26.6 Exposição de dados

- **Segredos no bundle:** build com `GOOGLE_MAPS_KEY=SEGREDO_CANARIO_123`; `grep -r` em todo `.next` (cliente **e** servidor): **0 ocorrências**. `BACKEND_URL` também não aparece em `.next/static`.
- **`NEXT_PUBLIC_*`:** `API_URL`, `WS_URL`, `PAREAMENTO_URL`, `LINK_PLANILHA_NOTINHAS`, `LINK_PLANILHA_LISTAS_MAIORES`: nenhum é segredo (teste exige que nenhum nome contenha KEY/SECRET/TOKEN/PASSWORD/PRIVATE). Variáveis de servidor só são lidas em `src/actions`, `src/server` e `proxy.ts`; `GOOGLE_MAPS_KEY` e `BACKEND_URL` só em `placesActions.ts` e `session.ts`, e nenhum componente `"use client"` importa `@/server/*`.
- **Logs:** nenhum `console.*` do `src` registra token, senha, cookie ou chave (busca por esses termos: 0). Os logs das Server Actions agora registram só o nome do erro ou o status HTTP. **Não foram auditadas linha a linha** as 157 chamadas `console.*` (FRONT-020), apenas buscadas por termos sensíveis.
- **Mensagens de erro:** `sanitizeErrorMessage` e `httpError.test.ts` (Etapa 4) cobrem stack trace/HTML no corpo; as Server Actions devolvem `[]`/`null`, nunca texto de erro.
- **Sinks de XSS:** 0 `dangerouslySetInnerHTML`, `innerHTML` ou `eval` em `src`. Dois `window.open(..., "_blank")` em `comercio/compras/page.tsx` sem `noopener` receberam `"noopener,noreferrer"` (URL de planilha Google; risco baixo, correção trivial).
- **Dados de clientes/financeiros:** o frontend só os recebe autenticado pelo backend; as Server Actions não os tocam. Não foi feita revisão de campos individuais devolvidos pelo backend.
- **Privacidade (decisão):** `getRoute` envia coordenadas de endereços ao **OSRM público** (`router.project-osrm.org`), serviço de demonstração sem garantia de disponibilidade e com política de uso própria → P-02.

### 26.7 Testes criados ou alterados

| Arquivo | Novos | O que prova |
| --- | --- | --- |
| `src/actions/actions.test.ts` | +15 casos (10 `it`, 1 deles `it.each` de 6) | host fixo com entradas hostis; `redirect:"error"`, prazo e `no-store` em toda chamada; erro/redirecionamento sem vazamento; **chave do Google ausente dos logs** mesmo com a URL na mensagem de erro; status HTTP de erro; previsões e rota malformadas/gigantes; faixa de coordenadas; anônimo não alcança serviço externo |
| `src/config/securityHeaders.test.ts` | 11 | diretivas exigidas, nonce, sem curingas, tiles OSM exatos, sem jsdelivr, `connect-src` por configuração, Permissions-Policy, HSTS etc. |
| `src/test/security.test.ts` | 8 | nomes `NEXT_PUBLIC_*`, leitura de env só no servidor, sem import de `@/server` em cliente, sem token em storage/URL, source maps/`X-Powered-By`, sem `console.error(..., error)` bruto nas ações |
| `e2e/seguranca.spec.ts` | 4 (Chrome, build de produção) | headers reais; 0 violações de CSP em `/login` e `/notificacoes`; tile OSM carrega e outra origem de imagem é bloqueada; handler inline e CDN bloqueados |
| `src/server/session.ts` | (sem teste novo) | o `redirect:"error"` é coberto indiretamente; `session.test.ts` existente continua passando |

Sessão inválida, `mustChangePassword`, backend fora e papel sem permissão já eram cobertos por `session.test.ts` (Etapa 2) e **não** foram duplicados.

### 26.8 Validações executadas

| Comando | Ambiente | Resultado |
| --- | --- | --- |
| `npm ci` + `npm audit` (antes) | Node 22.24.0 / npm 10.9.11 | 4 vulnerabilidades |
| `npm audit` (depois) | idem | **0** |
| `tsc --noEmit` | idem | 0 erros |
| `biome check` | idem | 316 arquivos, 0 erros |
| `vitest run` | idem, TZ padrão | **48 arquivos, 837 testes, 0 falhas** (803 antes da etapa) |
| `vitest run` com `TZ=Asia/Tokyo` | idem | 48 arquivos, 837 testes, 0 falhas |
| `next build` | idem, `BACKEND_URL=https://backend.invalid` | OK; rotas dinâmicas (`ƒ`) como antes (contagem não refeita) |
| `playwright test` | Chrome local, build de produção, **backend simulado** | **11/11** (7 anteriores + 4 novos) |
| `git diff --check` | | limpo |
| `mvn test` (`SecurityFilterChainRealTest`, `AuthorizationMatrixCharacterizationTest`) | JDK 25.0.5, Maven 3.10.0 | **74 testes, 0 falhas** |

**Não executado:** `mvn verify` completo e Spotless (nenhum código do backend mudou; os testes com MySQL real, p.ex. `AuthenticationEndToEndMysqlTest`, precisam de Docker, indisponível nesta máquina); CI do GitHub; qualquer navegador que não seja Chrome; qualquer integração real. Testes de navegador usam backend simulado e `page.route` para o tile: **não** são validação de integração real.

### 26.9 Riscos residuais e pendências

| ID | Descrição | Risco | Motivo | Ação | Depende de |
| --- | --- | --- | --- | --- | --- |
| P-01 | Sem limite de uso das Server Actions de Google Places/OSRM por usuário; chave sem restrição verificada | Custo/abuso por usuário autenticado | Rate limit em memória não protege em ambiente com várias instâncias; nada foi alterado no Google Cloud | Limite no backend/gateway; restringir a chave (HTTP referrer/IP e APIs) e definir cota/alerta no Google Cloud | Infraestrutura |
| P-02 | `getRoute` usa o OSRM público de demonstração e envia coordenadas de clientes | Disponibilidade e privacidade | Decisão de produto/custo | Hospedar OSRM próprio ou contratar provedor com SLA | Decisão humana |
| P-03 | Hospedagem (Vercel × Railway) não confirmada; HSTS/redirect HTTP→HTTPS e headers possivelmente duplicados no proxy não verificados; aplicabilidade real dos advisories do Next não confirmada | Config conflitante, advisories dependentes de plataforma | Sem acesso aos painéis (proibido alterar Railway/GitHub/produção) | Conferir `curl -I` em produção/homologação e a plataforma | Infraestrutura |
| P-04 | Cookie `SameSite=None` em produção, embora o navegador só use `/api` same-origin | CSRF depende só da checagem de `Origin` (que deixa passar requisição sem `Origin`) | Mudar afeta WebSocket direto e pareamento; exige teste em ambiente real | Avaliar `Lax` com o WebSocket por subdomínio/mesmo site | Decisão humana + homologação |
| P-05 | Logout durante requisição em andamento e corridas login×refresh×logout sem teste dedicado | Baixo (nenhuma falha encontrada) | Escopo e tempo | Teste de integração em `AuthContext`/`apiClient` | Código |
| P-06 | `style-src-attr 'unsafe-inline'` e `'strict-dynamic'` | Baixo; limites inerentes a React/Leaflet e ao nonce do Next | Remover exige reescrever estilos dinâmicos | Aceito; reavaliar se Leaflet/estilos mudarem | Decisão humana |
| P-07 | 157 `console.*` não revisados individualmente; `sanitizeErrorMessage` não universal (FRONT-009/020) | Baixo | Fora do escopo desta etapa | Seguir FRONT-009/020 | Código |
| P-08 | Testes com MySQL real, `mvn verify` e Spotless não executados; CI do GitHub nunca rodou | Regressão de backend não detectada | Sem Docker; backend não alterado | Rodar no CI/máquina com Docker | Infraestrutura |
| P-09 | Dependências sem advisory, porém defasadas (Biome, Playwright, Tailwind, chart.js…) e FRONT-012 (sem uso/mal classificadas) | Baixo | Sem justificativa de segurança; evitar atualização indiscriminada | Rodada própria de manutenção | Decisão humana |

### 26.10 Parecer

**CONCLUÍDA COM RESSALVAS.** A vulnerabilidade crítica (FRONT-001) e as transitivas foram corrigidas por versão compatível (`npm audit` 0), o FRONT-006 foi confirmado e corrigido em navegador, as três Server Actions foram auditadas e endurecidas e uma violação de CSP nova (`react-toastify`) foi achada e corrigida, tudo com teste. As ressalvas são as pendências P-01 a P-09, em especial as que dependem de infraestrutura ou decisão (limite de uso e chave do Google, OSRM público, plataforma de hospedagem, `SameSite`) e a ausência de execução do backend completo com MySQL.

## 27. Etapa 5.1 — Fechamento das pendências de segurança

Ambiente: Node 22.24.0 / npm 10.9.11; JDK **25.0.5** e Maven 3.10.0 para o backend (o JDK 27 do sistema **não** foi usado); Docker Desktop 29.9.2 (estava parado e foi iniciado localmente). Ponto de partida: branch `marcosffp/etapa-5-seguranca`, HEAD `dfc4a6e9`, com as alterações da Etapa 5 **não commitadas** (15 arquivos modificados e 4 novos), todas preservadas. Nenhuma integração real chamada; **nenhuma requisição ao site de produção** foi feita.

### 27.1 Resumo

| ID | Resultado | Situação |
| --- | --- | --- |
| P-05 | Falha real encontrada e corrigida; 16 testes novos | **Resolvido** |
| P-07 | 155 `console.*` em `src` migrados para um logger com máscara; lacuna em `sanitizeErrorMessage` corrigida | **Resolvido** (ressalva em 27.3) |
| P-06 | `unsafe-inline` removido de `style-src-attr` | **Resolvido** (permanece `strict-dynamic`, ver 27.6) |
| P-09 | MUI/Emotion removidos; leaflet reclassificado; atualizações avaliadas | **Resolvido**; 3 propostas dependem de aprovação |
| P-08 | `mvn verify` com MySQL real: 1062 testes, 0 falhas | **Resolvido localmente**; CI remota segue pendente |
| P-04 | `Lax` comprovado compatível no Chrome | **Pendente de decisão** (nada alterado) |
| P-02 | Fluxo mapeado, alternativas comparadas, User-Agent adicionado | **Pendente de decisão** |
| P-01 | Achado novo (rate limit compartilhado); plano apresentado | **Pendente** (backend/Google Cloud) |
| P-03 | Evidências do repositório e medição local | **Pendente** (painel/produção) |

### 27.2 P-05 — Logout durante requisições em andamento

**Situação anterior.** `authService.logout()` não invalidava nada em voo. Por leitura do código foram identificadas quatro falhas: (1) um `/auth/refresh` iniciado antes do logout podia terminar depois e o `Set-Cookie` da resposta recriar a sessão encerrada; (2) um 401 tardio disparava novo refresh; (3) um `checkAuth` pendente reaplicava o usuário que saiu (o `logout` do `AuthContext` não invalidava a geração da checagem); (4) `me()`/`refresh()` guardavam a promessa compartilhada em variáveis de módulo sem noção de sessão, então um novo login podia receber a resposta da sessão anterior.

**Correção.** Novo `services/http/sessionEpoch.ts`: uma "época" numérica e um `AbortController` por sessão; `invalidateSession()` incrementa a época e **aborta** tudo o que estava em voo. `logout()` e `login()` chamam-no antes de qualquer requisição. `transportFetch` encadeia o sinal da época; `apiFetch` compara a época antes e depois do `await` (descarta resposta tardia, não faz refresh, não repete, não redireciona) e `authService.me/refresh` descartam resultado de época antiga (viram "sem sessão") e **não** compartilham promessa entre épocas. `AuthContext.logout` invalida a geração de checagens. A política de retry (só GET) e o fluxo `mustChangePassword` não foram tocados.

**Testes (16 novos).** `services/http/sessionLogout.test.ts` (14), com `fetch` controlável nos modos "respeita o sinal" e "ignora o sinal" (resposta já a caminho): os 8 cenários pedidos, mais escrita pendente nunca repetida, requisição nova funcionando após logout+login, `/auth/me` e refresh compartilhados não reaproveitados. Em `AuthContext.session.test.tsx` (2): checagem anterior ao logout não reautentica; novo login não é sobrescrito por resposta tardia. **Teste de mutação:** sem as duas invalidações, **14 dos 16 falham**; com elas, passam.

**Limite.** Aborta também escritas em voo no logout; isso já ocorria na prática (o logout faz `location.href = "/"`), mas agora é explícito. A garantia de que o servidor não reabra a sessão depende de o backend revogar o refresh token no logout (testado no backend, `AuthenticationEndToEndMysqlTest`, que rodou nesta etapa).

### 27.3 P-07 — Auditoria de `console.*` e `sanitizeErrorMessage`

**Inventário** (`grep` de `console.*`, excluindo testes): **162** ocorrências textuais = 155 em `src` (153 `console.error`, 1 `console.warn`, 1 em `AuthContext`) + 5 em `scripts/check-env.mjs` (build) + 2 em `e2e/mock-backend.mjs` (simulador). O "157" da Etapa 5 incluía arquivos de teste. Destinos: **navegador** (console do usuário) em 150; **servidor** (stdout) em 9 (Server Actions); **build** em 5. **Não existe serviço de log remoto** (nenhum Sentry/Datadog etc.): o risco é o console do usuário (capturas de tela, suporte, XSS) e os logs do servidor.

**Classificação.** 100% eram `console.error` de erros capturados (4 padrões: `("mensagem:", error)` em ~95; `(error)` avulso em 43; mensagens com id/nome interpolado em 9; Server Actions em 9). Riscos reais: (a) o **objeto de erro inteiro** (stack, `cause`, corpo) era impresso; (b) `clientService` interpolava o **nome do cliente** e `userService` o **login do usuário**; (c) `Places API error` imprimia `error_message` do Google sem tratamento; (d) `check-env` imprimia a URL completa, que poderia conter `usuario:senha@`. Duplicidades/wrappers: nenhum wrapper preexistente.

**Correção.** Novo `utils/logger.ts` (`logError`, `logWarn`, `describeError`, `redactSensitive`): imprime **uma única string** com nome do erro, `status`, `code`, `kind`, `requestId` (úteis para casar com o backend) e a mensagem truncada em 300 caracteres, com máscara de JWT, `Bearer`, pares `senha/token/key/cookie=…`, credenciais em URL, CPF, CNPJ, e-mail e números de 20+ dígitos (chave de NF-e, linha digitável). Nunca stack nem `cause`. Todas as 155 ocorrências migradas; nomes/logins removidos das mensagens; `check-env` mascara credenciais de URL. **Nenhum erro foi silenciado** (todos continuam registrados).

**`sanitizeErrorMessage`.** Usos: `httpError.readApiError` (mensagens de erro de todos os serviços) e `authService.login`. Verificação: descarta HTML, linhas de stack (`at x(`), `Exception`, `Caused by:` e texto acima do limite. **Lacunas achadas e corrigidas:** `cieloService` exibia `body.message`/`body.mensagem` e cada `erros[].mensagem` (HTTP 409/422) **sem** sanitizar; `bulkNotificationService` exibia a `message` do corpo 200 (texto do backend/provedor) sem sanitizar. Ambos passam por `sanitizeErrorMessage` agora. O tratamento de resultado incerto (`uncertain`/`UNKNOWN`/`PROCESSING`, `isGatewayFailure`) **não foi alterado**; um texto descartado pela sanitização vira "sem mensagem", nunca muda o desfecho.

**Testes.** `utils/logger.test.ts` (15, com valores-canário de JWT, senha, chave, CPF, CNPJ, e-mail e chave de NF-e), `services/cieloService.errors.test.ts` (3), e dois testes estáticos em `test/security.test.ts` que **falham se houver qualquer `console.*` fora do logger**.

**Ressalva.** O limite de 300 caracteres e as expressões de máscara são heurísticos: um dado sensível sem padrão reconhecível (ex.: nome de pessoa dentro de uma mensagem livre do backend) não é mascarado. As mensagens do backend ainda aparecem ao usuário na tela (comportamento funcional preservado).

### 27.4 P-04 — `SameSite=None` × `Lax`

**Evidências de código.** (1) Os cookies `auth_token`, `refresh_token` e `device_token` vêm de `AuthController`/`DispositivoController`, ambos com `auth.cookie.samesite` (`None` em `prod` e `hml`; `Lax` no padrão). (2) O navegador só fala com o domínio do **front**: `check-env.mjs` **falha o build** se `NEXT_PUBLIC_API_URL` não for relativo em produção, e `/api/*` é *rewrite* same-origin, então o `Set-Cookie` chega pela resposta do front e o cookie é **host-only do domínio do front** (sem `Domain`). (3) O WebSocket **não usa cookie**: `useRealtimeSocket` obtém um ticket de uso único por `/api/realtime/ws-ticket` e o backend (`AuthHandshakeInterceptor`) autentica só pelo ticket; o comentário do código afirma que o cookie "nunca chega no handshake". (4) Pareamento: a página `/dispositivo/vincular` está no front e chama `/api/...` (same-origin); `device_token` usa a mesma propriedade. (5) Nenhum fluxo de cookie depende de redirecionamento cross-site: o callback OAuth do backup (`/backup/oauth2callback`) é público e não usa o cookie do front.

**Teste em Chrome real** (`e2e/cookies.spec.ts`, 9 testes, backend simulado que emite os mesmos atributos; `localhost` × `127.0.0.1` são sites distintos): para `None` **e** `Lax`: atributos `HttpOnly`, `Secure`, host-only, `Path=/` e `/api/auth`, expiração futura, invisível a `document.cookie`; o tráfego same-origin leva o cookie; logout apaga os dois cookies. **Diferença medida:** com `None`, um **POST cross-site (formulário de outro site) LEVA o cookie** (só a checagem de `Origin` do backend o barra); com `Lax`, o navegador **não envia** o cookie nesse POST; com `Lax`, navegação cross-site por **GET** (link recebido) continua levando o cookie.

**Conclusão.** `Lax` é **compatível** com o tráfego real do app segundo o código e o teste, e **mais seguro** (fecha também a lacuna "requisição sem `Origin` passa"). `None` **não é necessário** para o fluxo atual. **Nada foi alterado** (a mudança é uma linha em `application-prod.properties` e `application-hml.properties`, mas altera o comportamento operacional).

**Validação necessária em homologação antes de mudar:** login, refresh (cookie `Path=/api/auth`), logout, navegação, troca obrigatória de senha, pareamento de dispositivo pelo celular (escaneando o QR, inclusive vindo de outro app), conexão do WebSocket e expiração, no domínio real (o teste local usa um simulador). **Rollback:** reverter a propriedade. **Recomendação:** adotar `Lax` primeiro em `hml`.

### 27.5 P-02 — OSRM público e privacidade

**Fluxo.** `/comercio/frete`: o operador escolhe origem e destino por autocomplete do Google Places (digitados, não vindos de cadastro de cliente) ou por "favoritos"/"Sacolão" guardados no `localStorage`. Não há ligação com entidades de cliente no código. O front chama o backend (`POST /distance`, que usa a **Google Distance Matrix** para distância/frete) e `Map.tsx` chama a Server Action `getRoute`, que envia ao **OSRM** **apenas** `lng,lat;lng,lat` na URL mais `overview=full&geometries=geojson`, sem cookie, token, nome ou endereço (agora com `User-Agent` genérico, teste incluído). A chamada parte do **servidor Next**, então o IP do usuário não é exposto ao OSRM. O OSRM é usado **só para desenhar a linha da rota**; o valor do frete não depende dele.

**Privacidade.** Se o destino for a residência de um cliente, a coordenada identifica um endereço de pessoa física. O envio é de coordenadas isoladas (sem nome), mas um endereço residencial é dado pessoal por associação. O Google já recebe os mesmos pontos pelo backend. A política de logs do OSRM demo **não foi encontrada** (a página oficial não pôde ser lida).

**Política de uso (pesquisa pública, fontes ao final).** Posts de fórum e lista de e-mail do OSM descrevem o servidor como **demonstração**, "não para produção", sujeito a ficar fora do ar, sem uso pesado, e um mantenedor afirmou em 2015 oferecê-lo para uso **não comercial**. A página oficial da política não foi recuperada: **os limites exatos precisam ser conferidos na wiki do OSRM**.

| Alternativa | Custo | Disponibilidade | Privacidade | Esforço | Observação |
| --- | --- | --- | --- | --- | --- |
| A. Manter OSRM público | zero | sem garantia; uso comercial incerto | coordenadas a terceiro sem contrato | nenhum | já com `User-Agent`; **risco de a rota sumir** (o código devolve `[]` e o mapa fica sem linha) |
| B. OSRM próprio (imagem `ghcr.io/project-osrm/osrm-backend`) | servidor com memória para o recorte do Brasil/MG; **custo não levantado** | sob controle | dados não saem | processar o recorte do OSM e atualizá-lo periodicamente; operar mais um serviço no Railway | o recorte de MG basta (uso local) |
| C. Rota pelo próprio backend (Google Routes/Directions, mesmo fornecedor da Distance Matrix) | cobrança por requisição, **preços não verificados** | SLA do Google | **nenhum terceiro novo** (o Google já recebe os pontos) | endpoint novo no backend e mudar `Map.tsx`; a chave fica só no backend | também resolve P-01 para a rota |
| D. Outros provedores (OpenRouteService, Mapbox, GraphHopper) | planos gratuitos limitados, **não verificados** | variável | terceiro novo; exige chave | similar a C | sem vantagem sobre C aqui |

**Recomendação (decisão sua).** Curto prazo: manter A (já com identificação) e **aceitar** que a linha da rota pode falhar. Médio prazo: **C**, porque elimina o terceiro, concentra a chave e o limite de uso no backend (que já tem `RateLimitingFilter`) e reaproveita o fornecedor atual; B só se quiserem zero dependência de terceiros. **Não desativei a rota nem troquei de fornecedor.** Precisa da sua decisão e, para B/C, de orçamento.

### 27.6 P-06 — CSP

Experimento: CSP *report-only* com `style-src-attr 'none'` varrendo as **26 rotas** no Chrome. Só quebravam estilos **renderizados no servidor**: `style=""` literal em 3 layouts (fundo `#d9f7e1`), `style="width:auto;height:auto"` em 2 `<Image>` e os `style=""` constantes do próprio `next/image`. Os demais `style={{...}}` do React (gráficos, barras de progresso, Leaflet) são aplicados por **CSSOM** no cliente, que a CSP não bloqueia.

**Alteração.** Os estilos estáticos viraram classes Tailwind (`bg-[#d9f7e1ff]`, `w-auto h-auto`); `style-src-attr` agora é `'unsafe-hashes'` + **2 hashes sha256** dos únicos `style=""` do `next/image` (`color:transparent` e o de `<Image fill>`). **A política não contém mais `'unsafe-inline'` em nenhuma diretiva.** Teste de Chrome confirma cor computada idêntica (`rgb(217,247,225)`) e logo visível, e **0 violações** de `style-src-*` em `/login`, `/landing`, `/dispositivo/vincular`, `/notificacoes`, `/comercio/frete` e `/lancamentos`; testes unitários conferem os hashes recalculando-os.

| Permissão | Decisão |
| --- | --- |
| `style-src-attr 'unsafe-inline'` | **Removida** |
| `style-src-attr` hashes do `next/image` | Mantidos: constantes do framework. Se uma atualização do Next mudar o texto, o e2e de violações acusa |
| `style-src-elem https://fonts.googleapis.com`, `font-src https://fonts.gstatic.com` | Mantidos: `@import` da Poppins em `globals.css`. **Redução possível** (hospedar a fonte via `next/font`), não feita por exigir mudança visual de fonte |
| `script-src 'nonce-…' 'strict-dynamic'` | Mantido: é o mecanismo do Next para carregar chunks; com ele `<script>` criado dinamicamente é permitido por especificação |
| `connect-src https://viacep.com.br` | Mantido (CEP direto do navegador) |
| `img-src https://*.tile.openstreetmap.org` | Mantido (mapa) |

**Limites.** Telas atrás de login foram varridas com o backend simulado (dados vazios): `/dashboard` e `/trocar-senha` exibem a **página de erro padrão do Next** nesse cenário (o `<style>` dela viola a CSP: é do framework, e a ausência de *error boundary* é o FRONT-008) e não puderam ser avaliadas com dados reais; modais não abertos individualmente. Só Chrome.

### 27.7 P-09 — Dependências e FRONT-012

`npm audit`: **0**. Itens do FRONT-012: (a) **resolvido** — `@mui/material`, `@emotion/react` e `@emotion/styled` (0 imports; nenhum outro pacote os exigia) removidos: `package-lock.json` perde ~1000 linhas, sem aviso de peer; (b) **resolvido** — `leaflet` e `react-leaflet` movidos para `dependencies`; (c) **resolvido** — `@types/qrcode` movido para `devDependencies`; (d) já resolvido na Etapa 5 (CDN). `npm ci` posterior e `npm ls` sem erros (3 pacotes "extraneous" opcionais de `sharp` já existiam no HEAD).

Avaliação das atualizações (**nenhuma aplicada**; changelogs **não lidos**, a compatibilidade foi verificada empiricamente):

| Pacote | Atual → disponível | Evidência | Recomendação |
| --- | --- | --- | --- |
| `@playwright/test` | 1.56.1 → 1.66.1 | instalado sem salvar: **29/29** e2e passam | seguro; aplicar quando quiserem (sem benefício de segurança) |
| `@biomejs/biome` | 2.5.2 → 2.6.11 | `biome check` com a nova versão: **22 erros** (formatação/regras novas) | adiar; exige rodada de reformatação |
| `react`/`react-dom` | 19.1.0 → 19.3.1 | peer do Next aceita `^19`; sem advisory | adiar |
| `chart.js`, `tailwindcss`, `react-toastify`, `@types/*` | patch/minor | sem advisory | rodada própria de manutenção |
| `vitest` 5, `jsdom` 31, `typescript` 7, `lucide-react` 1.x, `react-chartjs-2` 6, `@types/node` 26, `jest-dom` 8 | majors | — | **não atualizar agora** (migrações) |

### 27.8 P-01 — Limite de uso e chave Google

**Proteções existentes:** sessão exigida (fail-closed), entrada ≥3 e ≤200 caracteres, `place_id` validado, prazo de 10 s, *debounce* de 300 ms no autocomplete, chave só no servidor (provado no bundle, Etapa 5), verificação de `Origin` das Server Actions pelo Next.

**Achado novo (por leitura de código; não reproduzido de ponta a ponta).** Cada Server Action chama `GET {BACKEND_URL}/auth/me` **de dentro do servidor Next**. O `RateLimitingFilter` do backend aplica **10 requisições/min por (IP, URI)** a todas as rotas que não têm limite próprio, e `/auth/me` não tem. `HttpRequestUtils` usa o **último** valor de `X-Forwarded-For`/`remoteAddr`, que, nessa chamada servidor→servidor, é o IP de saída do Next, **comum a todos os usuários** (em Vercel os IPs de saída variam, o que dilui o efeito mas não o elimina). Consequências: (1) a partir de ~10 autocompletes por minuto no total, `/auth/me` responde 429, o front trata como sem sessão e o autocomplete devolve `[]`; (2) por acidente, isso funciona como um teto global ao custo do Google, mas também permite que **um usuário degrade a função para todos**. O front **não** consegue corrigir isso sozinho (o backend só confia no último salto).

**Alternativas.**

| Opção | Efeito | Custo/complexidade |
| --- | --- | --- |
| 1. Cotas e orçamento no Google Cloud | limita o gasto total; não é por usuário | só configuração; **recomendado já** |
| 2. Mover autocomplete/detalhes/rota para o backend (endpoints autenticados) com *bucket* **por usuário** no `RateLimitingFilter` (Bucket4j, já existente) | limite por usuário; chave só no backend; some a chamada extra a `/auth/me` | alguns dias com testes; sem infraestrutura nova (single-instance, como hoje) |
| 3. Manter Server Actions + limite por usuário em Redis/KV | funciona com várias instâncias | **infraestrutura nova** (custo e operação); não justificada hoje |
| 4. Elevar o limite de `/auth/me` no backend | remove o gargalo | **enfraquece** a proteção do endpoint; não recomendado sozinho |

**Recomendação:** 1 imediatamente + 2 (também resolve a opção C do P-02). Sem Redis: o backend é single-instance (`RateLimitingFilter` documenta a limitação).

**Depende do Google Cloud (não verificado, sem acesso):** quais APIs a chave habilita; restrição **por API** (Places e, se for a mesma chave, Distance Matrix); **restrição por IP é impraticável** (Vercel e Railway têm IPs de saída variáveis — o próprio `application.properties` do backend reconhece isso para o Railway); cotas diárias; alertas de orçamento; **usar chaves separadas** para o front (Places) e o backend (Distance Matrix). Não imprimi nem solicitei a chave.

### 27.9 P-03 — Hospedagem, headers e HTTPS

**O que o repositório prova.** README raiz e `Codigo/Front/README.md` afirmam **Front na Vercel** (site `https://www.hortifrutisl.zone.id`) e **backend no Railway** (`railway.json`, `Dockerfile`, propriedades dos perfis). Não existe `vercel.json` nem `.vercel/` nem Dockerfile do front, e a CI não faz deploy. O comentário de `next.config.ts` ("o Railway/proxy de produção já comprime") **contradiz** o README. **Conclusão: "documentado como Vercel", não confirmado pelo painel.**

**Headers por camada (do código).** Next (`next.config.ts`): HSTS (`max-age=63072000; includeSubDomains; preload`), `nosniff`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`; `proxy.ts`: CSP com nonce (não se aplica a `/api`). Backend (Spring Security, sem configuração própria de headers): padrões do Spring (`nosniff`, `X-Frame-Options: DENY`, sem HSTS por não tratar `X-Forwarded-Proto`). **Medição local** (`e2e`, backend simulado com esses dois headers): o Next **não duplica** os headers idênticos em `/api` (1 ocorrência de cada).

**Fatos públicos da Vercel (pesquisa, não verificados nesta conta):** domínios próprios recebem HSTS padrão `max-age=63072000` **sem** `includeSubDomains`/`preload`; a Vercel espera até **120 s** pelo primeiro byte de um *rewrite* externo. Implicações a conferir: (a) o HSTS do Next (com `includeSubDomains; preload`) é **mais forte** que o padrão e pode estar sendo mesclado/sobrescrito; `preload` é um compromisso de difícil reversão, recomendo **remover `preload`** salvo intenção de entrar na lista; (b) `experimental.proxyTimeout: 300_000` (relatórios de minutos) **não se aplica** a *rewrite* servido pela Vercel, onde o limite seria o da plataforma: relatórios acima disso falhariam em produção mesmo com o front esperando 120 s.

**Pendente (exige o painel e/ou uma requisição ao site):** não fiz nenhuma requisição ao domínio de produção. Comandos para você executar: `curl -sI https://www.hortifrutisl.zone.id/login` (conferir `strict-transport-security`, `content-security-policy` com nonce, `permissions-policy`, `x-powered-by` ausente, e duplicatas), `curl -sI http://www.hortifrutisl.zone.id/` (esperado redirect 301/308 para `https`) e, em homologação, `curl -sI https://<backend>/actuator/health`. No painel: plataforma real, domínio, variáveis (`BACKEND_URL` `https://`, `NEXT_PUBLIC_API_URL=/api`, `NEXT_PUBLIC_WS_URL` `wss://`), duração máxima de funções/rewrites.

### 27.10 P-08 — Backend, MySQL e CI

**Docker disponível** (estava apenas parado; `open -a Docker`). `mvn -B verify` (JDK 25.0.5, Maven 3.10.0): **1062 testes, 0 falhas, 0 erros, 3 ignorados, BUILD SUCCESS** (2 min 22 s). Rodaram com **MySQL 8.4 real via Testcontainers**: `AuthenticationEndToEndMysqlTest` (28), `IdempotentOperationMysqlIntegrationTest` (33), `InitialDataMysqlIntegrationTest` (10), `LoginProtectionServiceMysqlIntegrationTest` (7), `BilletFileStorageMysqlIntegrationTest` (6), `ExternalOperationMysqlIntegrationTest` (7), `FailureRecoveryMysqlIntegrationTest` (9), entre outros. Os 3 ignorados são os de desenho (`SchemaValidationTest`, `LegacyStorageMigrationIntegrationTest`, `CombinedScoreStatusHistoryIntegrationTest`: exigem `-Dschema.validate.url`). **Spotless:** `spotless:check` OK (731 arquivos). O backend **não foi modificado**; o `mvn verify` foi executado antes das alterações finais do frontend, que não o tocam.

**CI existente** (`.github/workflows/`): `frontend-ci.yml` cobre `npm ci`, tipos, Biome, build e Vitest em `America/Sao_Paulo` e `UTC`; `sync-to-public.yml` só publica o espelho. **Não cobre:** Playwright, `npm audit`, **nenhum job de backend** (Maven, Spotless, testes MySQL — precisariam de Docker, disponível em `ubuntu-latest`). Isso não é erro do workflow, é ausência de cobertura; **não alterei** os workflows. **A CI no GitHub nunca foi executada**; nada foi enviado.

### 27.11 Validações

| Comando | Ambiente | Resultado |
| --- | --- | --- |
| `npm ci` | Node 22.24 / npm 10.9.11 | OK; `npm audit` 0 |
| `tsc --noEmit`, `biome check` | idem | 0 erros; 322 arquivos |
| `vitest run` | idem, `America/Sao_Paulo` | **51 arquivos, 878 testes**, 0 falhas (837 antes) |
| `vitest run` `TZ=Asia/Tokyo` | idem | 878/878 |
| `next build` | `BACKEND_URL=https://backend.invalid` | OK |
| `playwright test` | Chrome, build de produção, **backend simulado** | **29/29** (7 operações + 13 segurança/CSP + 9 cookies) |
| `mvn -B verify` | JDK 25.0.5, Docker + MySQL 8.4 (Testcontainers) | 1062 testes, 0 falhas, 3 ignorados |
| `mvn spotless:check` | JDK 25.0.5 | OK |
| `git diff --check` | | limpo |

**Não executado:** Firefox/WebKit (só Chrome); CI remota; qualquer chamada a serviço real ou ao site de produção; teste dos cenários de P-04 contra o domínio real; execução do `check-env` com URL com credenciais (alteração trivial, coberta só por leitura).

### 27.12 Pendências restantes

| ID | Situação | Depende de |
| --- | --- | --- |
| P-01 | Plano pronto; achado do `/auth/me` | Google Cloud (cotas, restrição, chaves) e **decisão** de mover a chamada ao backend (backend) |
| P-02 | Alternativas comparadas | **Decisão sua** (B/C exigem orçamento) |
| P-03 | Evidências locais feitas | Painel Vercel/Railway e `curl` ao domínio (sua autorização/execução) |
| P-04 | `Lax` comprovado localmente | **Decisão sua** + validação em `hml` |
| P-08 (CI) | Nada enviado ao GitHub | Autorização para publicar; decisão de criar job de backend e de Playwright na CI |
| P-09 | Propostas de atualização | Aprovação |
| FRONT-008 | Página de erro do Next sem estilo sob a CSP | Código (error boundary), fora desta etapa |

Fontes da pesquisa: [OSRM Route API rate limit (OSM Community)](https://community.openstreetmap.org/t/osrm-route-api-rate-limit/114082), [OSRM-talk: Access to OSRM API](https://lists.openstreetmap.org/pipermail/osrm-talk/2016-January/001092.html), [OSRM no wiki do OSM](https://wiki.openstreetmap.org/wiki/OSRM), [Vercel: response headers](https://vercel.com/docs/headers/response-headers), [Vercel: CDN origin timeout aumentado para dois minutos](https://vercel.com/changelog/cdn-origin-timeout-increased-to-two-minutes).

## 28. Etapa 5.2 — Fechamento da Etapa 5: segurança, confiabilidade e CI/CD

Ambiente: Node 22.24.0 / npm 10.9.11; JDK **25.0.5** / Maven 3.10.0; Docker Desktop 29.9.2 (Testcontainers com `mysql:8.4`). Ponto de partida: branch `marcosffp/etapa-5-seguranca`, HEAD `dfc4a6e9`, com as alterações das Etapas 5 e 5.1 **não commitadas** (74 arquivos modificados, 10 novos, 0 em staging); todas preservadas. Nenhuma integração real chamada, nenhuma requisição ao site de produção, nenhuma chave lida ou impressa, nenhuma coordenada real (os testes usam pontos fictícios próximos de 0,0).

### 28.1 Resumo

| Item | Resultado | Situação |
| --- | --- | --- |
| P-01 | Problema **reproduzido** (11º `/auth/me` do IP = 429; 2 usuários dividem o limite) e **corrigido** no código; 29 testes novos no backend e 39 no frontend (+ cenários de navegador) | **Resolvido no código**; cotas/chaves do Google Cloud e escala horizontal dependem de infraestrutura |
| P-02 | Uso mapeado (apenas visual), fornecedor agora **configurável**, alternativas comparadas | **Decisão necessária** (nenhuma migração feita) |
| P-03 | Repositório auditado (HSTS, CORS, cookies, limites); medições locais | **Dependência administrativa** (painéis e domínio) |
| P-04 | 14 testes comparam `None` × `Lax` no Chrome | **Recomendação fundamentada**; homologação necessária; nada alterado |
| FRONT-008 | Páginas de erro, causa do crash corrigida, 17 testes | **Resolvido** |
| P-08 | `frontend-ci.yml` ampliado, `backend-ci.yml` novo, validados com actionlint | **Resolvido localmente**; execução no GitHub pendente |
| P-09 | Playwright 1.56.1 → 1.66.1; Biome analisado e adiado | **Resolvido** (dívida técnica registrada) |

### 28.2 P-01 — Rate limiting, Google Places e proteção contra abuso

**Fluxo anterior (mapeado).** `AddressAutocomplete` (debounce 300 ms) → Server Action `getPlacesAutocomplete` → `requireAppUser()` → `GET {BACKEND_URL}/auth/me` feito **do servidor Next** → `RateLimitingFilter` (10/min por IP+URI, sem limite próprio para `/auth/me`) → Google Places com `GOOGLE_MAPS_KEY` no servidor Next. Cada consulta de autocomplete, detalhes e rota custava **uma chamada extra a `/auth/me`** (duplicação desnecessária) e **não havia cancelamento** da consulta anterior.

**Reprodução** (`RateLimitingSharedIpReproductionTest`, filtro real): sem `X-Forwarded-For` (chamada servidor→servidor) a **11ª** requisição do mesmo IP a `/auth/me` recebe 429; dois usuários legítimos com 6 consultas cada, atrás do mesmo IP, **esgotam o limite juntos** (2 bloqueios); o navegador (com `X-Forwarded-For` próprio) tem bucket por pessoa. **Limite da reprodução:** é do filtro, não do fluxo ponta a ponta com o Next real (não há ambiente de homologação local com Vercel/Railway); o IP exato visto pelo backend em produção **não foi observado** (depende da plataforma).

**Correção (arquitetura adotada, sem infraestrutura nova).**
- **Backend**: `MapsController` (`GET /maps/places/autocomplete`, `GET /maps/places/details`, `POST /maps/route`), `MapsService` (valida, aplica cota, chama o fornecedor), `PlacesClient` (Google Places), `OsrmClient` (rotas), `UsageQuota`/`InMemoryUsageQuota` (cota por **pessoa autenticada** e por operação: 60/30/20 por minuto, configuráveis) e `MapsRestTemplateConfig` (timeouts de 3 s/8 s e **nenhum redirecionamento seguido**). Autorização pela regra `anyRequest` existente (MANAGER/EMPLOYEE); entrada validada (3–200 caracteres, `place_id` por regex, coordenadas por `@DecimalMin/@DecimalMax`); a chave nunca vai a log nem à resposta; falha do fornecedor → 502 com mensagem genérica; cota → 429.
- **Limite por IP** (`RateLimitingFilter`) para essas rotas: 240/120/60 por minuto, acima do uso legítimo de um escritório e abaixo de uma varredura anônima. O limite por pessoa é o que protege o custo.
- **Frontend**: `services/mapsService.ts` (usa `apiFetch`, sessão por cookie, sem chave); `AddressAutocomplete` e `Map` agora **cancelam a consulta anterior** (`AbortController`); as 3 Server Actions e `server/session.ts` foram **removidos**, então o servidor Next não tem mais nenhum endpoint de ação público e não chama terceiros (teste estático garante).
- **Contrato** preservado: o frontend continua recebendo `place_id`, `rua`, `coordenadas` etc.; falha/429/502 viram lista vazia/`null`, como antes.

**Testes.** Backend (29 novos): reprodução (3), `MapsEndpointsSecurityTest` com a **cadeia de segurança real** (9: anônimo 401, token inválido 401, perfis permitidos, **dois usuários no mesmo IP fazem 40 consultas cada sem nenhum 429**, quem passa de 60 recebe 429 sem afetar o outro, entrada inválida não gasta cota nem chama o fornecedor, fornecedor fora do ar → 502 genérico, rota fora da faixa → 400, contrato de detalhes), `PlacesClientTest` (6), `OsrmClientTest` (4), `InMemoryUsageQuotaTest` (3), `MapsServiceTest` (3), `MapsRestTemplateConfigTest` (redirecionamento recusado, servidor de loopback). Frontend: `mapsService.test.ts` (30 casos), `AddressAutocomplete.test.tsx` (debounce, cancelamento), e2e (autocomplete OK, 429, 502, digitação rápida com ≤ 2 consultas, **nenhuma URL com chave ou `maps.googleapis.com` no navegador**). O contrato congelado de rotas (`startup/endpoints.txt`) foi atualizado com as 3 rotas novas (a trava existente acusou a diferença).

**O que NÃO está resolvido (dependência de infraestrutura).** A cota é **em memória do processo**: com mais de uma instância do backend cada uma teria a sua (a pessoa ganharia N× o limite). O backend hoje é single-instance (já documentado no `RateLimitingFilter`). Para escalar horizontalmente: manter `UsageQuota` e trocar a implementação por **Bucket4j + armazenamento compartilhado (Redis ou o próprio MySQL)**; impacto: um serviço novo (Redis) a operar e pagar, latência de rede por consulta, e política de falha (abrir ou fechar se o Redis cair). Não foi adicionado nada disso porque **não há necessidade demonstrada** com uma instância. Cache de autocomplete **não** foi implementado: os termos de uso do Google restringem o armazenamento de conteúdo do Places e o ganho seria baixo.

**Google Cloud — configurações necessárias (NÃO verificadas nem realizadas; sem acesso).** Conforme as [boas práticas oficiais](https://developers.google.com/maps/api-key-best-practices): (1) restringir cada chave por **API** (Places para a chave do autocomplete; Distance Matrix para a do cálculo de frete) e por **tipo de aplicação**; (2) **chaves separadas** por finalidade e por ambiente (variável nova `GOOGLE_PLACES_KEY`, que tem precedência sobre `CREDENTIALS_GOOGLE`; vazia, mantém o comportamento atual); (3) restrição por IP de servidor é **impraticável** se o IP de saída do Railway variar (o próprio `application.properties` diz isso); (4) definir **cotas diárias**, **alertas de orçamento** e limite de consumo no console de faturamento (a pesquisa não retornou o passo a passo; consultar a documentação de quotas e de orçamentos); (5) verificar no console que **nenhuma chave está em código de cliente** (no repositório isso está provado: `GOOGLE_MAPS_KEY` e `BACKEND_URL` não aparecem mais em nenhum arquivo de `src`, e o build não contém a chave).

### 28.3 P-02 — OSRM, privacidade e serviço de rotas

**Uso real (verificado no código).** Um único ponto: `Map.tsx` → `getRoute`. As coordenadas vêm da tela `/comercio/frete`: origem e destino escolhidos pelo operador por autocomplete (endereços digitados, não cadastros de cliente) ou "favoritos" no `localStorage`. **O frete não depende da rota**: o valor vem de `POST /distance` (backend, Google Distance Matrix). O OSRM só **desenha a linha**; sem ele o mapa mostra marcadores sem linha (a função devolve lista vazia). Antes a chamada partia do servidor Next; agora parte do **backend** com `User-Agent` genérico.

**Exposição de coordenadas.** Para o OSRM público: dois pares `lng,lat`, sem identificador, cookie ou nome; o IP exposto é o do servidor, não o do usuário. Quando o destino é residência de cliente, o ponto é endereço de pessoa física por associação. O Google **já** recebe os mesmos pontos pelo Distance Matrix, então o terceiro adicional é só o OSRM.

**O que mudou no código.** O endereço do servidor de rotas é `osrm.base-url` (`OSRM_BASE_URL`): **trocar para um OSRM próprio ou outro serviço com a mesma API é só configuração**, sem alterar código nem frontend. Prazo de 3 s/8 s, redirecionamentos recusados, resposta validada (formato, faixa, teto de 50 000 pontos), falha vira 502 genérico, cota de 20/min por pessoa, requisições repetidas canceladas no navegador.

**Comparação (fontes oficiais quando disponíveis; preços NÃO inventados).**

| | A. OSRM público | B. OSRM próprio | C. Google Routes API |
| --- | --- | --- | --- |
| Privacidade | coordenadas a terceiro sem contrato | dados ficam na infraestrutura própria | mesmo fornecedor que já recebe os pontos (Distance Matrix); sem terceiro novo |
| Disponibilidade | sem garantia; descrito como servidor de **demonstração**, "não para produção", sem uso pesado e, segundo um mantenedor em 2015, para uso **não comercial** ([fórum OSM](https://community.openstreetmap.org/t/osrm-route-api-rate-limit/114082), [lista osrm-talk](https://lists.openstreetmap.org/pipermail/osrm-talk/2016-January/001092.html)); a página oficial da política não pôde ser lida | sob controle | SLA do Google |
| Custo | zero | servidor com memória para o recorte do mapa + operação; **valor não levantado** | cobrança por requisição, por SKU (Essentials/Pro/Enterprise) conforme os campos pedidos; **tabela de preços não obtida: consultar a [página de SKUs](https://developers.google.com/maps/billing-and-pricing/sku-details/routes)** |
| Manutenção | nenhuma | processar e atualizar o recorte do OSM, operar o contêiner (`ghcr.io/project-osrm/osrm-backend`) | `X-Goog-FieldMask` obrigatório; chave restrita à Routes API |
| Esforço de código | já feito | **zero** (só `OSRM_BASE_URL`) | cliente novo no backend (substitui `OsrmClient`), sem mudar o frontend |

**Recomendação (decisão sua, não aplicada).** O uso é só visual e de baixo volume; o risco real do público é **indisponibilidade/uso não comercial**, não vazamento de grande escala. Ordem sugerida: (1) manter A por ora, já isolado no backend e identificado; (2) se a linha da rota for importante ao negócio, **C** (menor risco de privacidade e de contrato, mesmo fornecedor, pagamento por uso, mudança só no backend) ou **B** se quiserem zero dependência de terceiros e aceitarem operar o serviço; (3) se a linha puder faltar, aceitar A como está. Para decidir: volume mensal de consultas de rota e se destinos residenciais entram no fluxo.

### 28.4 P-03 — Hospedagem, HTTPS e headers

**Comprovado pelo repositório.** README raiz e `Front/README.md` afirmam **frontend na Vercel** (`https://www.hortifrutisl.zone.id`) e **backend no Railway** (`railway.json`, `Dockerfile`, perfis `hml`/`prod`). **Não existe** `vercel.json` nem `.vercel/`; a CI não faz deploy. O comentário de `next.config.ts` ("o Railway/proxy já comprime") contradiz o README. **A hospedagem real é "documentada", não confirmada.**

**Headers (por camada, do código).** Next: HSTS `max-age=63072000; includeSubDomains; preload`, `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`; `proxy.ts`: CSP com nonce (fora de `/api`). Backend (Spring Security sem configuração própria): `nosniff`, `X-Frame-Options: DENY`, sem HSTS (não trata `X-Forwarded-Proto`; não há `server.forward-headers-strategy`). Medido localmente: **o Next não duplica headers idênticos** em respostas de `/api` (1 ocorrência). CORS: `SecurityConfig` aceita só `frontend.url` e `backend.url`, métodos GET/POST/PUT/DELETE/OPTIONS/PATCH, com credenciais; o `SecurityFilter` barra `Origin` estranha em métodos de escrita; o handshake do WebSocket usa ticket e as mesmas origens. Limites: multipart de **50 MB** (`spring.servlet.multipart.*`); como não há mais Server Actions, o limite de corpo delas deixou de existir; `proxyTimeout` de 300 s em `next.config.ts`.

**HSTS — avaliação (nada alterado).** (a) `includeSubDomains`: só é seguro se **todo** subdomínio de `hortifrutisl.zone.id` atender HTTPS; o repositório só conhece o `www`; não confirmável aqui. (b) `preload` só tem efeito se o domínio for submetido à lista de pré-carregamento e **não é facilmente reversível**; nada no repositório indica essa intenção. (c) Segundo a documentação pública da Vercel, domínios próprios recebem HSTS padrão `max-age=63072000` **sem** `includeSubDomains`/`preload` ([Vercel: response headers](https://vercel.com/docs/headers/response-headers)); o valor do Next pode estar sendo mesclado ou sobrescrito, não verificado. (d) Risco de indisponibilidade: `includeSubDomains` + `preload` num domínio de terceiro nível (`zone.id`) com subdomínios sem HTTPS os tornaria inacessíveis para quem já viu o header por até 2 anos. **Recomendação:** remover `preload` e, salvo confirmação de que todos os subdomínios têm HTTPS, `includeSubDomains`; manter `max-age`. **Decisão e execução: responsável pela infraestrutura** (o repositório não permite validar o efeito real).

**Outros limites relevantes (documentação pública da Vercel; não verificados nesta conta).** Para *rewrites* externos a Vercel espera até **120 s** pelo primeiro byte ([changelog](https://vercel.com/changelog/cdn-origin-timeout-increased-to-two-minutes)); portanto o `proxyTimeout: 300_000` do Next **não vale** lá e relatórios acima disso falhariam em produção. O limite de corpo para uploads de até 50 MB por *rewrite* também **não foi confirmado**.

**Pendências administrativas (instruções objetivas).** (1) Painel Vercel: confirmar projeto/domínio, variáveis (`BACKEND_URL` `https://`, `NEXT_PUBLIC_API_URL=/api`, `NEXT_PUBLIC_WS_URL` `wss://`; **remover `GOOGLE_MAPS_KEY` do front**, que agora não é usada), duração máxima e headers customizados. (2) Painel Railway: variáveis novas do backend (`GOOGLE_PLACES_KEY`, `OSRM_BASE_URL`, `MAPS_QUOTA_*`, opcionais). (3) Com autorização para tocar o domínio: `curl -sI https://www.hortifrutisl.zone.id/login` (HSTS, CSP com nonce, ausência de `x-powered-by`, duplicatas) e `curl -sI http://www.hortifrutisl.zone.id/` (redirecionamento para HTTPS). **Nenhuma dessas verificações foi feita.**

### 28.5 P-04 — `SameSite`

Mapeamento: **autenticação HTTP** (`auth_token`, `refresh_token`, `device_token`) usa cookie `HttpOnly` pela propriedade `auth.cookie.samesite` (`None` em `prod`/`hml`, `Lax` no padrão); o **WebSocket não usa cookie**: o handshake consome um ticket de uso único obtido por `POST /api/realtime/ws-ticket` (same-origin). O navegador só fala com o domínio do front (`check-env` falha o build se `NEXT_PUBLIC_API_URL` não for relativo em produção), e o cookie, emitido pela resposta do rewrite, é host-only desse domínio. O pareamento (`/dispositivo/vincular`) também é same-origin; `device_token` usa a mesma propriedade.

Testes (`e2e/cookies.spec.ts`, 14, Chrome, backend simulado; `localhost` × `127.0.0.1` são sites distintos): para **`None` e `Lax`**: atributos, host-only, expiração, invisível a `document.cookie`, **tráfego same-origin leva o cookie**, escrita same-origin (POST/PUT/DELETE) leva cookie e `Origin` do front, **o cookie de refresh só vai a `/api/auth/*`** (`Path`), logout apaga ambos. Diferenças: com `None`, um **POST cross-site leva o cookie de acesso e o de refresh**; com `Lax`, **não leva nenhum dos dois**; com `Lax`, um GET cross-site (link) continua levando o cookie.

**Recomendação:** `Lax` é tecnicamente compatível com todos os fluxos mapeados e mais seguro (fecha o caso de requisição sem `Origin`); `None` não é necessário. **Não alterei a configuração.** Para trocar: uma linha em `application-hml.properties` (e depois `-prod`). **Validação em homologação (no domínio real) antes de produção:** login, refresh, logout, navegação, pareamento pelo celular (inclusive abrindo o QR de outro aplicativo), WebSocket, expiração. **Não** inclui o teste da troca obrigatória de senha (não autorizado). Limite: só Chrome local, backend simulado; outros navegadores e o domínio real não foram exercitados.

### 28.6 FRONT-008 — Error boundaries e dashboard

**Causa encontrada (reproduzida no Chrome).** `BankBalanceCard` fazia `balance.saldoDisponivel.toLocaleString(...)` sobre um 2xx de formato inesperado → `TypeError` de renderização → como não havia `error.tsx`/`global-error.tsx`/`not-found.tsx`, o Next mostrava a **página padrão** ("This page couldn't load"), cujo `<style>` inline era bloqueado pela CSP. `/trocar-senha` mostrava o mesmo erro porque redirecionava ao dashboard.

**Correção.** (1) Na origem: `bankBalanceService` e `dashboardService` validam o formato e lançam `InvalidResponseError` (o cartão já exibia erros de serviço). (2) Defesa em profundidade: `app/error.tsx`, `app/(shell)/error.tsx` (mantém cabeçalho/menu), `app/global-error.tsx`, `app/not-found.tsx`, com `utils/uiError.ts`: **sessão** (401 → "Entrar novamente", link para `/login`, **sem redirecionamento automático, portanto sem laço**), **permissão** (403, sem "tentar de novo"), **backend** (5xx/rede/timeout) e **inesperado**; mensagens **fixas** (nunca `error.message`), "Código" opaco (`digest`) para casar com o log do servidor, "Tentar novamente" só por ação do usuário. Apenas classes CSS (nenhum `style=""`/`<style>`): **sem enfraquecer a CSP**.

**Testes.** Unitários: `uiError.test.ts` (4: classificação e nunca expor mensagem), `RouteError.test.tsx` (5), `bankBalanceService.test.ts` (7). Chrome (`e2e/erros.spec.ts`): dashboard com HTTP 500, 503, 403, 2xx `[]`, saldo inválido (a página continua utilizável, erro dentro do cartão, **0 violações de CSP**), HTTP 401 (**um** refresh, sem laço, permanece no dashboard), rede inalcançável, recuperação pelo botão de atualizar, **erro de renderização real forçado** (tela amigável dentro do shell, sem o texto "SEGREDO"/SQL/caminho, estilizada, 0 violações, **recupera** ao tentar de novo) e 404 próprio (status 404). **Limite:** o `global-error` só é exibido quando o layout raiz falha; não há como forçá-lo sem alterar código de produção, então está coberto apenas por revisão (reusa os mesmos componentes dos testes unitários).

### 28.7 P-08 — CI/CD

**Estado encontrado.** Só `frontend-ci.yml` (tipos, Biome, build e Vitest em 2 fusos) e `sync-to-public.yml` (espelho). Faltavam: `npm audit`, Playwright e **todo o backend**. Nenhum `|| true`/`continue-on-error`.

**Alterações.** `frontend-ci.yml`: jobs novos `audit` (`npm audit`, **qualquer severidade**) e `e2e` (`npx playwright install --with-deps chrome` + `npm run test:e2e`; traces como artefato em caso de falha); o check agregador **`Tipos, lint, testes e build`** (nome preservado) agora depende dos 4 jobs. **`backend-ci.yml`** (novo): JDK 25 Temurin, `spotless:check`, `mvn verify` com Docker do runner (Testcontainers `mysql:8.4`, a mesma imagem dos testes), relatórios Surefire como artefato; check `Backend (Spotless e testes)`. Ambos: `permissions: contents: read`, sem `paths` (check obrigatório confiável), **sem segredos**, apenas valores fictícios/`.invalid`; falhas propagam (`validate` usa `test ... = success` para cada job).

**Validação.** `actionlint` (imagem oficial, via Docker): **sem erros** nos dois workflows (um aviso informativo do ShellCheck SC2016 em `sync-to-public.yml`, preexistente e não modificado). O backend foi verificado numa **cópia sem `.env`** com `env -i` (ambiente vazio), o equivalente ao runner: **1091 testes, 0 falhas, `spotless:check` OK**. Isso encontrou e corrigiu um problema que só a verificação completa pegaria: o teste `ApplicationStartupTest` (contrato congelado de rotas) exigia registrar as 3 rotas novas.

**NÃO executado no GitHub.** Nada foi enviado. Pendente de ação autorizada: publicar o branch e observar a primeira execução (pontos de atenção: instalação do Chrome no runner; baixa de `mysql:8.4` do Docker Hub; fontes do Google Fonts no build). **Configurações do GitHub que o repositório não prova:** se os checks `Tipos, lint, testes e build` e `Backend (Spotless e testes)` são **obrigatórios** na proteção de branch (precisa do painel) e se há segredos desnecessários em PRs (os workflows não usam nenhum).

### 28.8 P-09 — Dependências

`npm audit`: **0**. **Playwright** 1.56.1 → **1.66.1** (aplicado): justificativa técnica — `playwright.config.ts` usa `channel: "chrome"` (o Chrome estável, que evolui a cada mês), então manter o driver 10 versões atrás aumenta o risco de incompatibilidade de protocolo; compatível com Node 22.24; **48/48 testes de navegador passam**; mudou só `package.json`/lock (nenhuma API usada mudou). Changelogs oficiais **não foram lidos**; a compatibilidade foi comprovada pela execução. **Biome** 2.5.2 → 2.6.11 (**adiado**): 25 erros, dos quais ~19 são **formatação** (reformatar vários arquivos), 2 de `noUnsafeOptionalChaining` em testes, 1 de `noComponentHookFactories` em `FreightConfigsModal.tsx` (apontamento legítimo e preexistente: componente/hook definido dentro de render) e 3 avisos `useMathMinMax` preexistentes; sem benefício de segurança, e a atualização exigiria uma rodada de reformatação ampla, que a etapa pediu para evitar.

**Dívida técnica (sem vulnerabilidade):** `@biomejs/biome` 2.6.11, `tailwindcss`/`@tailwindcss/postcss` 4.3.5, `chart.js` 4.6.3, `react-toastify` 11.2.0, `@types/*` (patch/minor); `react`/`react-dom` 19.3.1 (peer do Next aceita `^19`); majors **não** aplicados: `vitest` 5, `jsdom` 31, `typescript` 7, `lucide-react` 1.x, `react-chartjs-2` 6, `@types/node` 26, `jest-dom` 8. Sem pacotes sem uso (MUI/Emotion removidos na 5.1). **Backend:** não há varredura de vulnerabilidades de dependências Maven configurada; a tentativa de listar atualizações (`versions-maven-plugin`) não retornou resultado utilizável nesta máquina. **Lacuna registrada:** executar OWASP Dependency-Check ou OSV-Scanner (envia coordenadas das dependências a uma base pública; **decisão sua**) e, de preferência, fazê-lo na CI.

### 28.9 Auditoria final de segurança

| Área | Resultado |
| --- | --- |
| Cookies | `HttpOnly`, `Secure` em prod/hml, host-only, `Path` de refresh restrito; `SameSite` ver 28.5 |
| Sessão | `sessionEpoch` (5.1): logout e novo login abortam tudo o que estava em voo; 16 testes + mutação |
| Server Actions | **Nenhuma** (removidas); teste estático impede o retorno |
| Rotas protegidas / autorização | `/maps/*` pela regra `anyRequest` (MANAGER/EMPLOYEE), provado com a cadeia real (anônimo 401, token inválido 401); matriz de autorização do backend (`AuthorizationMatrixCharacterizationTest`) segue passando |
| CSRF | `Origin` checada no backend; sem `unsafe-inline`; `Lax` recomendado (28.5) |
| XSS | 0 `dangerouslySetInnerHTML`/`innerHTML`/`eval`; CSP sem `unsafe-inline` nem `unsafe-eval`; `window.open` com `noopener` |
| SSRF | hosts do Google fixos; OSRM por configuração do servidor (não do usuário); **redirecionamentos recusados** (testado com servidor de loopback); resposta validada antes de voltar ao cliente |
| CORS / CSP / HSTS / headers | ver 28.4; CSP: 0 violações nas rotas e nas páginas de erro cobertas |
| Rate limiting | por IP (filtro) + por pessoa (cota); **em memória, por instância** (28.2) |
| Upload | multipart 50 MB no Spring; validações de tipo e tamanho por tela existem no frontend (10 MB); **não foi feita auditoria nova de upload** nesta etapa |
| Segredos | build com valor-canário: nenhuma ocorrência em `.next`; a chave do Google não existe mais no frontend; `NEXT_PUBLIC_*` sem nomes de segredo (teste) |
| Logs (frontend) | 0 `console.*` fora do `logger` (teste estático); logger mascara JWT, Bearer, `key=`, CPF/CNPJ, e-mail, números longos |
| Logs (backend) | `PlacesClient`/`OsrmClient` registram só o **tipo** da exceção e redigem `key=`; **observação residual:** `BBToken` registra o corpo da resposta de falha do endpoint de token do BB (`log.error("... {}", ex.getResponseBodyAsString())`) e `SicoobToken` registra a exceção; o corpo normalmente é o erro do provedor, **não** o token, mas não foi verificado contra o provedor real e **não alterei** integrações bancárias sem como testá-las |
| Mensagens de erro | `sanitizeErrorMessage` (5.1); telas de erro com texto fixo |
| Dados pessoais | coordenadas: ver 28.3; o log não registra nome/login de pessoas (5.1) |
| Dependências | frontend: `npm audit` 0; backend: **sem varredura** (28.8) |

### 28.10 Riscos restantes e ações externas

| Risco | Tipo | Próxima ação | Responsável |
| --- | --- | --- | --- |
| Cota por pessoa é **por instância** | Infraestrutura (só se escalar) | Trocar `UsageQuota` por implementação com Redis/MySQL (Bucket4j) | Decisão do responsável |
| Chaves do Google sem restrição/cota/alerta verificados | Google Cloud | Itens (1)–(5) de 28.2; criar `GOOGLE_PLACES_KEY` | Responsável pelo Google Cloud |
| OSRM público (demonstração, coordenadas a terceiro) | Decisão de negócio | Escolher A/B/C (28.3); B/C exigem orçamento | Responsável pelo produto |
| HSTS (`includeSubDomains`, `preload`) e hospedagem não confirmados | Acesso administrativo | Painéis + `curl` (28.4) | Responsável pela infraestrutura |
| Timeout de 120 s (Vercel) × relatórios longos; limite de upload | Validação em ambiente publicado | Medir um relatório e um upload de ~50 MB em homologação | Infraestrutura |
| `SameSite=None` em produção | Decisão + homologação | Adotar `Lax` em `hml` e validar (28.5) | Responsável técnico |
| CI nunca executada no GitHub; checks obrigatórios | Acesso administrativo + autorização de publicar | Publicar o branch (com sua autorização) e configurar proteção de branch | Responsável pelo repositório |
| Varredura de vulnerabilidades do backend ausente | Decisão (envia dependências a base pública) | Adotar OWASP Dependency-Check/OSV na CI | Responsável técnico |
| `BBToken` registra corpo de erro do provedor | Código, baixo | Aplicar o mascaramento do logger também ao backend, com teste | Equipe do backend |
| Biome 2.6.11, `noComponentHookFactories` em `FreightConfigsModal` | Dívida técnica | Rodada de manutenção com reformatação | Equipe do frontend |
| `global-error.tsx` sem teste de navegador | Código, baixo | Teste de integração quando houver gancho de teste | Equipe do frontend |

### 28.11 Validações executadas

| Comando | Ambiente | Resultado |
| --- | --- | --- |
| `npm ci` | Node 22.24.0 / npm 10.9.11 | OK |
| `tsc --noEmit`, `biome check` | idem | 0 erros; 331 arquivos |
| `vitest run` (`America/Sao_Paulo`, `UTC`, `Asia/Tokyo`) | idem | **54 arquivos, 880 testes, 0 falhas** nos 3 fusos |
| `next build` | `BACKEND_URL=https://backend.invalid` | OK |
| `playwright test` | Chrome, build de produção, backend **simulado** | **48/48** (7 operações, 13 segurança/CSP, 14 cookies, 14 erros/autocomplete) |
| `npm audit` / `npm ls` | | 0 vulnerabilidades; sem pacotes inválidos |
| `mvn -B spotless:check verify` | JDK 25.0.5, Docker, MySQL 8.4 (Testcontainers), **cópia sem `.env` e ambiente vazio** | **1091 testes, 0 falhas, 0 erros, 3 ignorados por desenho**, BUILD SUCCESS (2 min 19 s) |
| `actionlint` | imagem oficial | workflows novos sem erros |
| `git diff --check` | | limpo |

**Não executado:** CI remota; Firefox/WebKit; qualquer serviço real (Google, OSRM, bancos); o site publicado; varredura de CVEs do backend; teste da troca obrigatória de senha em homologação (não autorizado). **Atenção metodológica:** durante a etapa usei por reflexo `git rm --cached` seguido de `git reset -q` sobre arquivos que depois removi; verifiquei em seguida que o índice estava vazio, o HEAD era o mesmo e nenhuma alteração do working tree foi perdida.

### 28.12 Parecer

**CONCLUÍDA COM DEPENDÊNCIAS EXTERNAS.** Os defeitos solucionáveis no código estão corrigidos e testados: o rate limit compartilhado foi reproduzido e eliminado, as Server Actions saíram, a chave do Google saiu do frontend, o dashboard não depende mais da página padrão do Next, a CI está completa no repositório e o backend inteiro passa em ambiente equivalente ao do runner. O que resta **não é defeito de código**: configuração do Google Cloud, painéis da Vercel/Railway/GitHub, decisão sobre o serviço de rotas, validação de `SameSite=Lax` e do HSTS no domínio publicado, e a primeira execução da CI no GitHub. A cota por pessoa é em memória (adequada à implantação com uma instância), com o caminho de evolução documentado. Itens do código ainda abertos e de baixa gravidade: mascaramento de logs de integrações bancárias no backend, varredura de CVEs do backend e a dívida do Biome.
