<img width="1600" style="height:auto; border-radius: 12px;" alt="banner" src="../../Documentacao/images/banner.png" />

# Frontend

> Interface web do sistema de gestão do Hortifruti Santa Luzia LTDA — dashboard financeiro, gestão de clientes e compras, conciliação bancária, recebimentos de cartão, tabela de preços por cliente, cálculo de frete com mapas, geração de boletos e notas fiscais, captura de notas por foto, notificações e controle de acesso por papéis, tudo em uma SPA construída com Next.js e TypeScript.

---

## 🛠️ Stack Principal

![Next.js](https://img.shields.io/badge/Next.js-16.5-000000?style=for-the-badge&logo=nextdotjs&logoColor=white)
![React](https://img.shields.io/badge/React-19.1-61DAFB?style=for-the-badge&logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-5-3178C6?style=for-the-badge&logo=typescript&logoColor=white)
![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-4-06B6D4?style=for-the-badge&logo=tailwindcss&logoColor=white)
![Chart.js](https://img.shields.io/badge/Chart.js-4.5-FF6384?style=for-the-badge&logo=chartdotjs&logoColor=white)
![Leaflet](https://img.shields.io/badge/Leaflet-1.9-199900?style=for-the-badge&logo=leaflet&logoColor=white)
![Vitest](https://img.shields.io/badge/Vitest-4.1-6E9F18?style=for-the-badge&logo=vitest&logoColor=white)
![Playwright](https://img.shields.io/badge/Playwright-1.66-2EAD33?style=for-the-badge&logo=playwright&logoColor=white)
![Biome](https://img.shields.io/badge/Biome-2.5-60A5FA?style=for-the-badge&logo=biome&logoColor=white)
![Vercel](https://img.shields.io/badge/Vercel-Deploy-000000?style=for-the-badge&logo=vercel&logoColor=white)

---

## 📑 Sumário

- [Sobre o projeto](#-sobre-o-projeto)
- [Arquitetura](#-arquitetura)
- [Estrutura de pastas](#-estrutura-de-pastas)
- [Rotas e papéis de acesso](#-rotas-e-papéis-de-acesso)
- [Módulos e funcionalidades](#-módulos-e-funcionalidades)
- [Camada de serviços e hooks](#-camada-de-serviços-e-hooks)
- [Variáveis de ambiente](#-variáveis-de-ambiente)
- [Instalação e execução](#-instalação-e-execução)
- [Deploy em nuvem](#-deploy-em-nuvem)
- [Padrão de código](#-padrão-de-código)
- [Tecnologias e dependências](#-tecnologias-e-dependências)

---

## 📖 Sobre o projeto

O frontend do **Hortifruti SL** é uma SPA em **Next.js (App Router) + TypeScript** que dá acesso visual a toda a operação gerenciada pelo backend: dashboard financeiro com gráficos de fluxo de caixa e saldo bancário em tempo real, cadastro e acompanhamento de clientes e compras (inclusive compra manual, troca de cliente e recálculo de agrupamentos), captura de notas de compra por foto (celular pareado, fila de revisão e extração automática), tabela de preços oficial por cliente, conversão caixa→kg, conciliação de extratos bancários, recebimentos de cartão (Cielo), cálculo de frete com mapas interativos (Leaflet/OSRM e Google Places, ambos consultados pelo backend), geração e consulta de boletos (incluindo listagem de boletos em aberto e baixa manual) e notas fiscais eletrônicas (com anulação), central de notificações (e-mail/WhatsApp, com envio idempotente e resultado incerto tratado na tela), backup do banco de dados e administração de usuários — tudo protegido por autenticação JWT (em cookie `httpOnly`, via proxy same-origin para a API) e controle de acesso por papéis (**Gestor** e **Funcionário**).

---

## 🏛️ Arquitetura

A aplicação segue o modelo de rotas do **App Router** do Next.js, separando páginas públicas (login, landing, acesso negado, troca obrigatória de senha e vínculo de dispositivo) de um *layout* autenticado (*route group* `(shell)`) que aplica guarda de sessão a todas as telas internas; o controle por papel é aplicado ponto a ponto (itens do menu, seções de página) via `RoleGuard`.

A autenticação é feita por **cookie `httpOnly`**, não por token em `localStorage`. O navegador chama a API sempre em same-origin (`NEXT_PUBLIC_API_URL=/api`), e o próprio Next.js faz o *proxy* servidor-a-servidor para o backend real (`rewrites` em `next.config.ts`, usando `BACKEND_URL`). Isso faz o cookie de sessão ser first-party do ponto de vista do navegador — sem isso, Safari/iOS bloqueiam cookies em chamadas cross-site e o login nunca "gruda".

```
┌────────────────────────────────────────────────────────────────┐
│                        app/ (rotas)                            │
│   /login · /landing · /acesso-negado · /trocar-senha ·         │
│   /dispositivo/vincular                (públicas)              │
│   (shell)/...                          (autenticadas)          │
│       └─ AuthGuard (sessão) → Sidebar + Header + página        │
│            └─ RoleGuard (papel), aplicado por item/seção       │
└───────────────────────────┬────────────────────────────────────┘
                            │ hooks (estado, loading, erro)
┌───────────────────────────▼────────────────────────────────────┐
│                          services/                              │
│   fetch(..., { credentials: "include" }) → /api/* (same-origin) │
└───────────────────────────┬─────────────────────────────────────┘
                            │ rewrite server-to-server (next.config.ts)
                            ▼
                   Backend real (BACKEND_URL)
```

**Padrões centrais:**

| Padrão | Onde se aplica |
|---|---|
| Guarda de rota (`AuthGuard`) | Chama `GET /auth/me` (cookie); redireciona para `/login` quando não há sessão válida e para `/trocar-senha` quando a troca de senha é obrigatória (`mustChangePassword`); tolera indisponibilidade do backend sem deslogar |
| Guarda de papel (`RoleGuard`) | Redireciona para `/acesso-negado` (ou oculta o conteúdo) quando o usuário não tem o papel exigido |
| *Route group* `(shell)` | Agrupa todas as telas internas sob um layout único com `Sidebar` + `Header` |
| Hooks por domínio (`use*`) | Encapsulam estado de *loading*/erro e chamam os `services` correspondentes |
| Proxy same-origin (`next.config.ts` + `src/proxy.ts`) | *Rewrite* de `/api/*` para `BACKEND_URL` (server-to-server) e injeção de cabeçalhos de segurança (CSP com nonce, HSTS, `X-Frame-Options`) em toda resposta |
| `services` + `credentials: "include"` | Cada chamada `fetch` inclui o cookie de sessão automaticamente — não há token para anexar manualmente |
| Validação de ambiente no build (`scripts/check-env.mjs`) | Falha o build se `NEXT_PUBLIC_API_URL`/`BACKEND_URL` não estiverem definidas ou não seguirem o formato esperado em produção (caminho relativo / `https://`) |
| Notificações via *toast* | `notificationService` envolve o `react-toastify` para feedback consistente de sucesso/erro |
| Cliente HTTP único (`services/http`) | `apiClient` (refresh automático em 401 e repetição de `GET` em falha de rede) sobre `transport` (timeout por tipo de operação, cancelamento, **resultado incerto** em escrita sem resposta — nunca reenvia escrita sozinho) |
| Operações idempotentes | Envio de notificações e importação de extratos registram o lote antes (`services/operation`, `useOperationTracker`) e mostram sucesso/falha/incerto por destinatário, sem reenvio automático |
| Tempo real (WebSocket) | `useRealtimeSocket` abre `/ws/realtime` com ticket de curta duração (`POST /realtime/ws-ticket`); atualiza a fila de capturas e o pareamento sem recarregar |
| Tokens de design via CSS variables | Cores e papéis (verde = Gestor, laranja = Funcionário) definidos em `globals.css` |

---

## 📁 Estrutura de pastas

```
Front/
├── public/
│   ├── leaflet/                      # Ícones de marcador do Leaflet
│   └── ocr/                          # Dados do Tesseract (OCR do cartão CNPJ, no navegador)
├── scripts/
│   ├── check-env.mjs                 # Valida variáveis de ambiente obrigatórias antes do build
│   └── e2e.mjs                       # Roda os testes de navegador em duas fases (paralelos e seriais)
├── e2e/                              # Testes Playwright + backend simulado (mock-backend.mjs)
├── src/
│   ├── proxy.ts                      # Middleware: CSP com nonce e cabeçalhos de segurança
│   ├── config/                       # api.ts (API_BASE_URL), publicPages.ts, securityHeaders.ts
│   ├── contexts/                     # AuthContext (sessão, refresh silencioso, papéis)
│   ├── app/
│   │   ├── layout.tsx                # Layout raiz (ToastContainer, fontes)
│   │   ├── page.tsx                  # Redireciona para /landing ou /login
│   │   ├── globals.css               # Tailwind + tokens de cor/tema por papel
│   │   ├── login/ · landing/ · acesso-negado/ · trocar-senha/   # Públicas
│   │   ├── dispositivo/vincular/     # Público: celular confirma o código de pareamento
│   │   ├── error.tsx · global-error.tsx · not-found.tsx
│   │   └── (shell)/                  # Grupo de rotas autenticadas (AuthGuard + RoleGuard)
│   │       ├── layout.tsx            #   Sidebar + Header + guardas
│   │       ├── dashboard/            #   Visão financeira consolidada (gráficos)
│   │       ├── lancamentos/          #   Transações bancárias e importação de extratos
│   │       ├── recebimentos-cartao/  #   Recebimentos de cartão (Cielo)
│   │       ├── comercio/
│   │       │   ├── clientes/         #     Listagem, criação e edição (inclui import do cartão CNPJ)
│   │       │   ├── compras/          #     Compras, agrupamentos, fila de notas pendentes
│   │       │   ├── capturar-nota/    #     Captura de nota por foto (celular)
│   │       │   ├── boletos/          #     Cobranças: boletos e notas fiscais
│   │       │   ├── frete/            #     Cálculo de frete com mapa
│   │       │   ├── recomendacoes/    #     Recomendações de compra por clima
│   │       │   ├── nota-fiscal-xml/  #     Consulta e download de XMLs de NF-e
│   │       │   ├── conversao-caixa/  #     Import do peso de referência caixa→kg
│   │       │   └── tabela-preco-cliente/ # Tabela de preços por cliente (import, revisão, export)
│   │       ├── notificacoes/         #   Central de notificações (e-mail/WhatsApp)
│   │       ├── acesso/               #   Usuários, permissões e dispositivos vinculados
│   │       ├── admin/                #   Painel administrativo
│   │       ├── backup/               #   Disparo e acompanhamento de backups
│   │       └── perfil/               #   Perfil do usuário
│   ├── components/
│   │   ├── auth/                     # AuthGuard, RoleGuard, GestorOnly
│   │   ├── layout/                   # Sidebar, Header, HeaderBalance, MobileQuickAccess
│   │   ├── ui/                       # Button, ButtonLink, Tabs, Card, Loading, campos com máscara…
│   │   ├── errors/                   # ErrorScreen, RouteError
│   │   ├── forms/                    # ClientForm
│   │   ├── acesso/                   # DispositivosVinculados
│   │   ├── modals/<domínio>/         # Modais: billet, invoice, purchase, finance, freight, product, common
│   │   ├── modules/<domínio>/        # Blocos de tela: dashboard, purchase, finance, freight, maps, cielo, notification, product
│   │   └── landing/                  # Componentes da página de apresentação
│   ├── hooks/<domínio>/              # useX por domínio (+ common: useLatestQuery, useCountUp)
│   ├── services/<domínio>/           # Chamadas à API por domínio (+ http/: apiClient e transport)
│   ├── types/<domínio>/              # Tipos por domínio (+ common)
│   ├── utils/<domínio>/              # Utilitários por domínio (+ common: formatação, datas, logger, httpError…)
│   └── test/                         # Setup do Vitest e testes estruturais (architecture, contracts, security)
│   # Os domínios espelham o back (`controller/`, `service/`, `dto/`): backup, billet, cielo, dashboard,
│   # device, finance, freight, invoice, maps, notification, operation, product, purchase, realtime, user.
├── biome.json                        # Configuração do linter/formatter Biome
├── vitest.config.ts · playwright.config.ts
├── next.config.ts                    # Rewrite /api → backend, buildId = SHA do commit, cabeçalhos
├── package.json · .nvmrc (Node 24)
├── .env.example                      # Modelo do .env
└── .env                              # Nunca versionar em produção
```

---

## 🔐 Rotas e papéis de acesso

Todas as rotas internas ficam sob o *route group* `(shell)` e são protegidas por `AuthGuard` (sessão) e `RoleGuard` (papel). Os dois papéis do sistema são **MANAGER** (Gestor) e **EMPLOYEE** (Funcionário).

| Rota | Tela | Papéis com acesso |
|---|---|---|
| `/login`, `/landing`, `/acesso-negado` | Autenticação, apresentação e página 403 | Pública |
| `/trocar-senha` | Troca obrigatória de senha (primeiro login do `admin` inicial ou senha redefinida); enquanto pendente, o restante do sistema fica bloqueado | Sessão com troca pendente |
| `/dispositivo/vincular` | O celular confirma o código de 6 dígitos de pareamento | Pública |
| `/dashboard` | Visão financeira (fluxo de caixa, receitas, top produtos) | Gestor |
| `/lancamentos` | Transações bancárias, importação de extratos (Sicoob/BB) e relatórios | Gestor |
| `/recebimentos-cartao` | Recebimentos de cartão: envio dos CSVs da Cielo e consulta por data/forma | Gestor |
| `/comercio/clientes` (+ `/novo`, `/editar/[id]`) | Cadastro e edição de clientes (com import do cartão CNPJ) | Gestor, Funcionário |
| `/comercio/compras` | Compras, agrupamentos (criar, recalcular, trocar cliente) e fila de notas pendentes | Gestor, Funcionário |
| `/comercio/capturar-nota` | Captura rápida de nota de compra por foto (celular) | Gestor, Funcionário |
| `/comercio/boletos` | Cobranças: geração, listagem (inclusive em aberto), baixa manual e cancelamento de boletos; emissão, cancelamento e anulação de NF-e | Gestor, Funcionário |
| `/comercio/frete` | Cálculo de frete com mapa interativo (configuração só para Gestor) | Gestor, Funcionário |
| `/comercio/recomendacoes` | Recomendações de compra por clima | Gestor |
| `/comercio/nota-fiscal-xml` | Armazenamento e download de XMLs de NF-e | Gestor |
| `/comercio/conversao-caixa` | Import do peso de referência de caixa (CSV `COD,UNIDADE,KG`) | Gestor |
| `/comercio/tabela-preco-cliente` | Tabela de preços por cliente: importar, revisar, confirmar, duplicar e exportar | Gestor |
| `/notificacoes` | Central de notificações (e-mail/WhatsApp) | Gestor, Funcionário |
| `/acesso` (+ `/novo`, `/editar/[id]`) | Gestão de usuários, permissões e dispositivos vinculados | Gestor |
| `/admin` | Painel administrativo | Gestor |
| `/backup` | Disparo e monitoramento de backups | Gestor |
| `/perfil` | Perfil do usuário autenticado | Gestor, Funcionário |

---

## 🧩 Módulos e funcionalidades

| Módulo | Componentes-chave | Destaques |
|---|---|---|
| **Dashboard** | `CashFlow` (gráficos Chart.js), `BankBalanceCard` | Fluxo de caixa mensal, receitas por tipo, categorias de gasto, top produtos, saldo bancário em tempo real (BB) |
| **Clientes** | `ClientCard`, `ClientForm`, `ClientSelector`, `ClientSummaryCards` | CRUD completo, import do cartão CNPJ (OCR/PDF no navegador), resumo de compras e seleção rápida para agrupamentos |
| **Compras e agrupamentos** | `EnhancedUploadNotes`, `CreateManualPurchaseModal`, `CriarAgrupamentoModal`, `EditGroupingModal`, `CombinedScoresCards`, `GroupedProductsModal` | Upload e compra manual, edição de produtos por nota, criação/recálculo de agrupamentos, troca de cliente e PDF de fotos |
| **Captura de notas** | `CapturaNotaCamera`, `NotasPendentesFila`, `NotaRevisaoModal`, `DispositivosVinculados` | Foto pelo celular pareado, extração automática, revisão lado a lado com a foto original, reprocessamento e atualização em tempo real |
| **Tabela de preços** | `modules/purchase/tabela-preco-cliente` | Import do CSV do cliente, revisão do casamento de produtos, duplicação para outra competência e exportação CSV/PDF |
| **Conversão caixa→kg** | `modules/product/conversao-caixa` | Import do peso de referência por produto, com conflitos e alterações reportados |
| **Conciliação bancária** | `StatementResultCard`, hooks `useStatementImport`, `useTransaction` | Importação de extratos (Sicoob/BB) por API com resultado incerto tratado, lançamentos, edição e exportação |
| **Recebimentos de cartão** | `modules/cielo/recebimentos-cartao`, `useCieloRecebimentos` | Envio dos CSVs da Cielo (erros bloqueantes, confirmação de substituição) e consulta por data e forma |
| **Frete** | `Map` (Leaflet), `AddressAutocomplete`, `FreightConfigInfo`, `FavoritesModal` | Autocomplete e rota via backend (`/maps/*`, com cota por usuário), custo de frete e endereços favoritos |
| **Boletos** | `ShowBilletModal`, `ShowBilletDataModal`, `WildcardBilletModal` | Geração, boletos em aberto, 2ª via, baixa manual e cancelamento (Sicoob) |
| **Notas fiscais** | `ShowInvoiceModal`, `ShowInvoiceDataModal`, `ShowInvoiceAndBilletModal`, `AnnulInvoiceModal`, `ManualCancelModal` | Emissão (inclusive combinada com boleto), DANFE, XML, cancelamento, anulação e relatórios fiscais |
| **Notificações** | `SendGroupingDocumentsModal`, `BulkSendStatus`, `RecipientField`, `bulkNotificationService` | E-mails/WhatsApp avulsos e em massa, idempotentes, com estado por destinatário (enviado, falhou, incerto, não tentado) |
| **Backup** | tela `/backup` + `useBackup` | Disparo manual e consulta do uso de armazenamento do banco |
| **Acesso** | `UserCard`, `RoleGuard`, `GestorOnly` | Cadastro, edição e papéis dos usuários; pareamento e revogação de dispositivos |

---

## 🔌 Camada de serviços e hooks

A comunicação com a API é centralizada em `src/services`. Toda chamada passa por `services/http/apiClient` (sobre `transport`), que usa `fetch` com `credentials: "include"` contra `API_BASE_URL` (`src/config/api.ts`, lido de `NEXT_PUBLIC_API_URL`) — o cookie de sessão `httpOnly` é enviado pelo navegador, então não há token para anexar em headers. O `apiClient` renova a sessão em `401` (uma vez, sem laço), repete só `GET` em falha de rede, aplica timeout por tipo de operação (leitura 30 s, escrita 60 s, transferência 120 s) e trata escrita sem resposta como **resultado incerto** (nunca reenvia sozinho). Cada domínio tem hooks (`src/hooks/<domínio>`) que encapsulam estado de carregamento/erro sobre o respectivo `service`; a sessão vem do `AuthContext` (`useAuth`, `hasRole`):

| Hook | Service | Responsabilidade |
|---|---|---|
| `useAuth` (`AuthContext`) | `authService` | Login, logout, refresh silencioso, sessão (`/auth/me`) e papéis (`hasRole`) |
| `useClient` | `clientService` | CRUD de clientes, clientes com última compra, resumo |
| `usePurchase`, `useCombinedScore`, `useUpload` | `purchaseService`, `combinedScoreService` | Compras, agrupamentos (criar, recalcular, trocar cliente) e upload com progresso |
| `useCapturaNota` | `capturaNotaService` | Captura por foto, fila de pendentes, reprocessar, confirmar e descartar |
| `useTabelaPrecoCliente` | `tabelaPrecoClienteService` | Tabela de preços por cliente: import, revisão, confirmação, duplicação e exportação |
| `useConversaoCaixa`, `useFiscalProduct` | `conversaoCaixaService`, `fiscalProductService` | Conversão caixa→kg e catálogo de produtos fiscais |
| `useDashboard` | `dashboardService` | Dados agregados do dashboard |
| `useBankBalance` | `bankBalanceService` | Saldo bancário em tempo real (`/finance/bank-balance`) |
| `useTransaction`, `useStatementImport` | `transactionService`, `statementApiService` | Lançamentos (filtros, totais, exportação) e importação de extratos por API |
| `useCieloRecebimentos` | `cieloService` | Envio dos CSVs da Cielo e consulta dos recebimentos |
| `useBillet` | `billetService` | Geração, consulta, boletos em aberto, baixa manual, 2ª via e cancelamento |
| `useInvoice`, `useReport` | `invoiceService`, `reportService`, `fiscalNoteXmlStorageService` | Emissão (inclusive combinada), consulta, DANFE, XML, cancelamento, anulação e relatórios |
| `useBulkNotificationSend`, `useAccountingRecipients` | `bulkNotificationService` | Envio em massa idempotente e destinatários da contabilidade |
| `useOperationTracker`, `useBulkSendOperation` | `operationService` | Acompanha o estado real de uma operação registrada (e cancelamento) |
| `useFreightConfig`, `useCep` | `freightService`, `mapsService`, `cepService` | Configuração de frete, autocomplete/rota via backend e consulta de CEP |
| `useBackup` | `backupService` | Disparo e acompanhamento de backups |
| `useRealtimeSocket` | `dispositivoService` | WebSocket de tempo real (ticket) para pareamento e fila de capturas |
| `useLatestQuery`, `useCountUp` | — | Consulta "a última vence" (cancela a anterior, descarta resposta antiga) e animação de contadores |

---

## 🔑 Variáveis de ambiente

Crie um arquivo `.env` na raiz de `Codigo/Front/` com as variáveis abaixo. **Nunca versionar em produção.**

O build falha (`scripts/check-env.mjs`, executado no `prebuild`) se `NEXT_PUBLIC_API_URL` ou `BACKEND_URL` não estiverem definidas — ou, em produção, se `NEXT_PUBLIC_API_URL` não for um caminho relativo (ex.: `/api`) ou `BACKEND_URL` não começar com `https://`.

```dotenv
# URL real do backend (Spring Boot) — usada só no servidor Next.js para o rewrite
# de /api/* em next.config.ts. Nunca é exposta ao navegador. Em produção precisa
# começar com https://.
BACKEND_URL=http://localhost:8080

# Caminho usado pelo navegador para chamar a API. Em desenvolvimento local aponta
# direto para o backend; em produção deve ser um caminho relativo (ex.: "/api")
# para que as chamadas sejam same-origin e o cookie httpOnly de login seja
# first-party (evita o bloqueio de cookies cross-site em Safari/iOS).
NEXT_PUBLIC_API_URL=/api

# WebSocket de tempo real (pareamento de dispositivo + fila de notas — Módulo Acesso /
# Gerenciamento de Compras). Conecta direto no backend, não passa pelo rewrite de /api. Opcional
# (sem ela a tela só perde a atualização automática, funciona via refresh manual), mas em
# produção PRECISA ser wss:// — o build falha (check-env.mjs) se vier como ws:// numa build de
# produção, já que uma página https:// não pode abrir WebSocket ws:// (mixed content).
NEXT_PUBLIC_WS_URL=ws://localhost:8080

# Só pra montar o link/QR de pareamento de dispositivo quando o PC que gera o código está numa
# origem diferente da que o celular precisa acessar (ex.: dev local, PC em localhost por causa do
# cookie de sessão, celular só alcançando pelo IP da rede). Deixe vazio em produção — o código já
# cai em window.location.origin sozinho, que é a origem certa quando PC e celular usam o mesmo
# domínio público.
NEXT_PUBLIC_PAREAMENTO_URL=

# Link da planilha de controle de notas (Google Sheets)
NEXT_PUBLIC_LINK_PLANILHA_NOTINHAS=https://docs.google.com/spreadsheets/d/SEU_ID/edit

# Link da planilha de listas maiores (Google Sheets)
NEXT_PUBLIC_LINK_PLANILHA_LISTAS_MAIORES=https://docs.google.com/spreadsheets/d/SEU_ID/edit
```

---

## 🚀 Instalação e execução

### Pré-requisitos

- Node.js 24 e npm 11 (`.nvmrc`; instalação e demais versões em [`CONTRIBUTING.md`](../../CONTRIBUTING.md))
- Backend do Hortifruti SL em execução (ver [README do backend](../Back/README.md))

### Passo a passo

```bash
# 1. Navegue até a pasta do frontend
cd Codigo/Front

# 2. Crie e preencha o arquivo .env (ver seção acima)

# 3. Instale as dependências (exatamente as do package-lock.json)
npm ci

# 4. Suba o servidor de desenvolvimento
npm run dev
```

A aplicação fica disponível em `http://localhost:3000`.

### Scripts disponíveis

```bash
npm run dev           # Servidor de desenvolvimento (Next.js + Turbopack)
npm run build         # Build de produção
npm run start         # Executa o build de produção
npm run lint          # Verifica o código com Biome
npm run format        # Formata o código com Biome
npm run check-types   # Checagem de tipos TypeScript (tsc --noEmit)
npm test              # Testes automatizados (Vitest, execução única)
npm run test:watch    # Testes em modo de observação
npm run test:e2e      # Testes de navegador (Playwright + Chrome, backend simulado)
```

### Observações importantes

- ⚠️ **`BACKEND_URL`** deve apontar para o backend correspondente (local ou produção) — é o destino do *rewrite* de `/api/*`
- ⚠️ Em produção, **`NEXT_PUBLIC_API_URL`** precisa ser um caminho relativo (ex.: `/api`), **`BACKEND_URL`** precisa ser `https://`, e **`NEXT_PUBLIC_WS_URL`** (se definida) precisa ser `wss://` — o build falha caso contrário (`scripts/check-env.mjs`)
- ⚠️ O backend também precisa de **`FRONTEND_URL`**/**`BACKEND_URL`** corretos (as versões `https://` reais, não `localhost`) — além de CORS, eles definem as origens aceitas no handshake do WebSocket de tempo real (`RealtimeWebSocketConfig`)
- ⚠️ Variáveis com prefixo **`NEXT_PUBLIC_`** ficam expostas no bundle do cliente — nunca usar para segredos
- 🗺️ O módulo de frete consulta endereço (Google Places) e rota (OSRM) **pelo backend** (`/maps/*`, com sessão e cota por usuário). O frontend **não** tem mais chave do Google nem Server Actions; a chave e o servidor de rotas (`OSRM_BASE_URL`) são configurados no backend
- 🔑 A sessão é mantida em um cookie `httpOnly` emitido pelo backend — o frontend nunca lê nem decodifica o JWT, apenas chama `GET /auth/me` para saber quem está autenticado e com quais papéis

---

## 🌐 Deploy em nuvem

A aplicação está publicada na **Vercel**, com build e deploy automáticos a partir do repositório.

**Site em produção:** https://www.hortifrutisl.zone.id

| Item | Configuração |
|---|---|
| Plataforma | Vercel |
| Framework preset | Next.js (App Router) |
| Build | `npm run build` |
| Variáveis de ambiente | Configuradas no painel da Vercel (mesmas do `.env` local — `NEXT_PUBLIC_API_URL=/api` e `BACKEND_URL=https://...` são obrigatórias nesse formato em produção) |

---

## ✅ Testes e CI

### Como rodar localmente

```bash
npm ci                # instala exatamente o que está em package-lock.json
npm run check-types   # TypeScript
npm run lint          # Biome (precisa terminar sem erros)
npm test              # Vitest, execução única (use `npm run test:watch` para observar)
npm run build         # build de produção (o prebuild valida as variáveis de ambiente)
```

Para o `build` sem `.env`, use valores fictícios (domínios `.invalid` nunca resolvem):

```bash
BACKEND_URL=https://backend.invalid NEXT_PUBLIC_API_URL=/api NEXT_PUBLIC_WS_URL=wss://backend.invalid npm run build
```

Testes de navegador (rodam no CI, job `Testes de navegador (Playwright)`): `npm run test:e2e`. Exigem o Google Chrome instalado e sobem sozinhos um backend **simulado** (`e2e/mock-backend.mjs`) e o build de produção do frontend (portas 3100 e 4010); nada real é contatado. `scripts/e2e.mjs` roda duas fases, uma depois da outra: specs que só interceptam rotas no navegador (`cartao-cnpj`, `dados-populados`, `interface`, `seguranca`), em paralelo; e specs que usam o estado do backend simulado (`cookies`, `erros`, `operacoes`), um worker. Cobrem envio de notificações e importação de extratos (sucesso, cancelamento e resultado incerto), cookies de sessão, telas com dados populados, tratamento de erros, segurança dos cabeçalhos e o import do cartão CNPJ. Ver a seção 25 do diagnóstico.

O build baixa as fontes Geist do Google Fonts (`next/font/google`); precisa de internet, mas não contata nenhum backend.

### Ferramentas

[Vitest](https://vitest.dev) + [React Testing Library](https://testing-library.com/docs/react-testing-library/intro/) + `@testing-library/jest-dom`, em ambiente `jsdom`. Configuração em `vitest.config.ts`; setup compartilhado em `src/test/`. Os testes ficam ao lado do código (`*.test.ts` / `*.test.tsx`).

- Nenhum teste usa backend, rede ou credenciais reais: `fetch` é substituído por mocks (`src/test/http.ts`).
- O fuso do processo de teste é fixado (`src/test/globalSetup.ts`), para o resultado não depender da máquina. O padrão é `America/Sao_Paulo`; `TEST_TZ=UTC npm test` roda a **mesma** suíte em UTC (a CI roda os dois). Os utilitários de data não podem depender do fuso do dispositivo: a suíte deve passar nos dois.
- `restoreMocks`, `unstubGlobals` e `unstubEnvs` ficam ligados; o `apiClient` guarda estado de módulo (flag de redirecionamento), então os testes dele o carregam de módulo novo a cada caso. O `window.fetch` nunca é substituído: os testes trocam o `fetch` global por `vi.stubGlobal`.

### O que já tem teste

| Módulo | Cobertura de comportamento |
| --- | --- |
| `services/authService` | login (sucesso, mensagem do backend, `retryAfter`, corpo não-JSON, mensagem suspeita), `me`/`refresh` (`authenticated`, `unauthenticated`, `unavailable`), deduplicação de requisições simultâneas, logout |
| `services/http/apiClient` | 401 → refresh → repete uma vez, sem laço; refresh recusado redireciona para `/login`; backend indisponível não desloga; repetição só de `GET` em falha de rede (nunca de escrita, timeout ou cancelamento); 403 `PASSWORD_CHANGE_REQUIRED` avisa a UI; `apiJson`/`apiText`/`apiBlob` (corpo vazio, não-JSON, erro HTTP com `requestId`); `window.fetch` permanece nativo |
| `services/http/transport` | timeout por tipo de operação (leitura 30 s, escrita 60 s, transferência 120 s) até os cabeçalhos **e** por inatividade durante o corpo (stream, sem buffering), cancelamento do chamador (inclusive durante o corpo), classificação rede × timeout × cancelamento, resultado incerto em escrita, limpeza de timers e listeners |
| `services/http/servicesContract` | contrato dos serviços migrados (backup, boleto, notificações em lote, clientes, captura de nota, lançamentos, relatórios, CEP, autenticação): mensagem do backend preservada, escrita sem resposta = resultado incerto, nenhum reenvio automático |
| `hooks/finance/useTransaction`, `hooks/common/hooksLifecycle` | consulta "a última vence" (resposta antiga nunca sobrescreve a nova), loading por contador, cancelamento ao desmontar (leituras) e nunca de escritas, funções estáveis (sem consulta repetida por dependência instável) |
| `utils/fileDownload` | download (PDF, XML, XLSX, ZIP, CSV), nome e MIME corretos, arquivo vazio recusado, Object URL revogada, impressão |
| `test/architecture` | guarda estrutural: sem `window.fetch =`, sem `alert/confirm/prompt`, `fetch` cru só nos pontos permitidos, `createObjectURL` sempre pareada com `revokeObjectURL` |
| `hooks/common/useLatestQuery`, `hooks/common/auditedHooks` | consulta "a última vence" por chave (cancela a anterior, descarta resposta antiga mesmo se o serviço ignorar o sinal, cancela ao desmontar, loading por contador); auditoria de `useBankBalance`, `useDashboard`, `useCieloRecebimentos`, `useCep`, `useBackup`, `useTabelaPrecoCliente`, `useClient`, `useFreightConfig`, `useReport`, `useUpload` e da closure desatualizada no CEP de `useClientForm` |
| `services/notification/bulkNotificationService` (+ `hooks/notification/useBulkNotificationSend`, `useAccountingRecipients`, `SendGroupingDocumentsModal`, `utils/notification/bulkNotificationFeedback`) | envio a clientes: sucesso confirmado × falha confirmada × resultado incerto × não tentado, por destinatário; `200` com `success:false` é falha; timeout/rede/gateway/cancelamento em andamento são incertos; incerto não limpa o formulário nem convida a reenviar; nenhum reenvio automático |
| `contexts/AuthContext` | carga inicial, recuperação via refresh, indisponibilidade (tentativas em 2 s/5 s/10 s, mantém o último estado), refresh silencioso de 15 min, login (só vale com sessão confirmada por `/auth/me`; falha de credencial × rede × backend indisponível × sessão não estabelecida), logout, uso fora do provider; sem redirecionamento infinito com `AuthGuard` |
| `utils/validationUtils` | CPF, CNPJ (numérico e alfanumérico), IE de MG, telefone, CEP, e-mail, arquivos e formatadores |
| `utils/dateUtils`, `utils/dateCallSites` | datas civis × hora de parede × instante; "hoje" no calendário de Brasília; intervalos de semana (segunda a sábado) e mês; pontos de uso (boletos, agrupamento, notificações) |
| `components/modals/purchase/CombinedScoreImagesModal` | overlay da foto ampliada: semântica `<button type="button">`, clique/Escape fecham, não envia formulário ancestral (layout não é verificável em `jsdom`) |
| `utils/common/httpError`, `services/user/{userService,userAdminService}`, `services/finance/{transactionService,bankBalanceService}`, `services/purchase/combinedScoreService`, `services/billet/billetService`, `services/maps/mapsService`, `services/cielo/cieloService` | leitura padronizada de erros HTTP (`ApiError`), contratos de usuário e lançamentos, saldo bancário, agrupamentos (troca de cliente/recálculo), boletos, mapas via backend e erros da Cielo (422/409) |
| `app/trocar-senha`, `components/auth/AuthGuard`, `services/http/sessionLogout` | troca obrigatória de senha (`mustChangePassword`), bloqueio do shell, logout que invalida requisições em andamento |
| `app/login`, `app/(shell)/{lancamentos,acesso,perfil}`, `comercio/{clientes,frete,nota-fiscal-xml}`, `components/modules/dashboard/CashFlow`, `components/modules/purchase/{CapturaNotaCamera,ClientSelector,combined-scores/CombinedScoreCard}`, `components/modules/maps/AddressAutocomplete`, `components/forms/ClientForm` (import do cartão CNPJ) | estados de carregamento/erro/vazio distintos (falha de API nunca aparece como "zero" ou lista vazia), nenhum dado fabricado ("Último login", "cadastrado", "status"), lista recarregada depois de editar/excluir lançamento, metadados do lançamento preservados na edição |
| `test/contracts` | guarda de deriva: toda chamada dos serviços precisa existir (verbo + caminho) nos controllers do backend; exige o checkout completo do repositório |
| `test/security`, `config/securityHeaders`, `test/build-id` | CSP com nonce e cabeçalhos estáticos; `buildId` = SHA do commit (mesmo commit, mesmas variáveis → build idêntico) |
| `utils/client/cartaoCnpjParser`, `utils/common/{logger,uiError,gatewayFailure,dialogBehavior}`, `utils/finance/transactionForm` | leitura do cartão CNPJ (PDF, com fixtures), logs sem vazamento, mensagens de erro para a UI, falha de gateway, comportamento de diálogos e formulário de lançamento |

### Limitações conhecidas

- Parte da suíte são **testes de caracterização**: fixam o comportamento atual, inclusive onde ele é sabidamente incorreto. O de `getWeekInterval().end` deixou de ser um deles na Etapa 3 (agora fixa o sábado). `getWeekInterval`/`getLastMonthInterval` calculam no calendário de Brasília e não dependem do fuso do dispositivo.
- Só as páginas, componentes e serviços listados acima têm teste unitário (as demais telas, a de notificações inclusive, e serviços como `purchaseService`, `invoiceService` e `tabelaPrecoClienteService` não); as telas de recebimentos de cartão, tabela de preços e conversão caixa→kg não têm teste de tela. O E2E cobre só os fluxos citados, contra backend simulado. Cobertura **não é medida** e não há limite mínimo configurado.
- O redirecionamento para `/login` é verificado contra um `location` simulado; a navegação real do navegador não é exercida.

### CI

O workflow **CI · Frontend** (`.github/workflows/frontend-ci.yml`) roda em todo PR e em todo push na `prod`, sem filtro de caminhos. Cada job e o check obrigatório da `prod` (**`Tipos, lint, testes e build`**, não o renomeie) estão descritos em [`Documentacao/ci-cd.md`](../../Documentacao/ci-cd.md), seção 3.

### Hooks de Git

O hook de pré-commit fica em `.githooks/pre-commit` e é instalado por `bash scripts/instalar-hooks.sh` (ver [`CONTRIBUTING.md`](../../CONTRIBUTING.md), seção 7). Ele roda Biome, `tsc` e os testes afetados nos arquivos do commit. O antigo `prepare` com `husky`/`lint-staged` foi removido. A validação obrigatória é a CI.

---

## 🎨 Padrão de código

O projeto usa **Biome** como linter e formatter único (substitui ESLint + Prettier), configurado em `biome.json` com 2 espaços de indentação, organização automática de imports e regras recomendadas para React e Next.js.

```bash
npm run lint      # biome check — analisa o código
npm run format    # biome format --write — formata o código
```

**Regras gerais:**
- Componentes e código em inglês/TypeScript idiomático; textos de interface em pt-BR
- Estilização via Tailwind CSS, com tokens de cor centralizados em `globals.css`
- Tipagem explícita via `src/types` — `services` e `hooks` não trafegam `any`

---

## 📦 Tecnologias e dependências

| Categoria | Tecnologia | Versão |
|---|---|---|
| Framework | Next.js (App Router) | 16.5 |
| Biblioteca de UI | React | 19.1 |
| Linguagem | TypeScript | 5 |
| Estilização | Tailwind CSS | 4 |
| Ícones | Lucide React + React Icons | — |
| Gráficos | Chart.js + react-chartjs-2 | 4.5 / 5.3 |
| Mapas | Leaflet + react-leaflet (endereço e rota consultados pelo backend: Google Places e OSRM) | 1.9 / 5.0 |
| PDF e OCR no navegador | pdfjs-dist + Tesseract.js (import do cartão CNPJ) | 6.5 / 6.0 |
| QR Code | qrcode (pareamento de dispositivo) | 1.5 |
| HTTP Client | `fetch` nativo (`credentials: "include"`) sobre `services/http` (`apiClient` + `transport`) | — |
| Notificações (toast) | React Toastify | 11.0 |
| Lint & Format | Biome | 2.5 |
| Testes | Vitest 4 + React Testing Library (jsdom) · Playwright 1.66 (Chrome) | 4.1 / 1.66 |
| Build | npm + Turbopack (via Next.js) | — |
| Deploy | Vercel | — |

---

<div align="center">
  <img width="70%" alt="pucminas" src="../../Documentacao/images/banner-institucional.svg"/>
</div>
<p align="center">Fonte do banner: <a href="https://github.com/joaopauloaramuni">João Paulo Carneiro Aramuni</a></p>

---
