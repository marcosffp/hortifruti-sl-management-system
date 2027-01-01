<img width="1600" style="height:auto; border-radius: 12px;" alt="banner" src="Documentacao/images/banner.png" />

# Hortifruti SL

> Sistema de gestão para o Hortifruti Santa Luzia LTDA, focado em automatizar processos manuais críticos: conciliação bancária via extração de dados de PDF e agrupamento de vendas por cliente. O software visa eliminar tarefas repetitivas, centralizar informações e fornecer controle operacional, modernizando a gestão do negócio e promovendo eficiência.

---

## 🛠️ Stack Principal

![Java](https://img.shields.io/badge/Java-25-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2.1-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Next.js](https://img.shields.io/badge/Next.js-16.5-000000?style=for-the-badge&logo=nextdotjs&logoColor=white)
![React](https://img.shields.io/badge/React-19.1-61DAFB?style=for-the-badge&logo=react&logoColor=black)
![TypeScript](https://img.shields.io/badge/TypeScript-5-3178C6?style=for-the-badge&logo=typescript&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-9.7-4479A1?style=for-the-badge&logo=mysql&logoColor=white)
![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-4-06B6D4?style=for-the-badge&logo=tailwindcss&logoColor=white)
![JWT](https://img.shields.io/badge/JWT-Auth0-000000?style=for-the-badge&logo=jsonwebtokens&logoColor=white)
![Swagger](https://img.shields.io/badge/Swagger-OpenAPI_3-85EA2D?style=for-the-badge&logo=swagger&logoColor=black)
![Sicoob](https://img.shields.io/badge/Sicoob-Boletos-00A651?style=for-the-badge&labelColor=00A651)
![Banco do Brasil](https://img.shields.io/badge/Banco_do_Brasil-Extratos-F9DD16?style=for-the-badge&labelColor=0038A8)
![Focus NFe](https://img.shields.io/badge/Focus_NFe-NF--e-FF7A00?style=for-the-badge)
![Google Drive](https://img.shields.io/badge/Google_Drive-Backup-4285F4?style=for-the-badge&logo=googledrive&logoColor=white)
![SendGrid](https://img.shields.io/badge/SendGrid-E--mail-1A82E2?style=for-the-badge)
![OpenWeather](https://img.shields.io/badge/OpenWeather-Forecast-EB6E4B?style=for-the-badge)
![Docker](https://img.shields.io/badge/Docker-Multi--stage-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Cloudflare R2](https://img.shields.io/badge/Cloudflare_R2-Storage-F38020?style=for-the-badge&logo=cloudflare&logoColor=white)
![Railway](https://img.shields.io/badge/Railway-Backend-0B0D0E?style=for-the-badge&logo=railway&logoColor=white)
![Vercel](https://img.shields.io/badge/Vercel-Frontend-000000?style=for-the-badge&logo=vercel&logoColor=white)


---

## 📑 Sumário

- [Sobre o projeto](#-sobre-o-projeto)
- [Acesso ao sistema](#-acesso-ao-sistema)
- [Estrutura do repositório](#-estrutura-do-repositório)
- [Equipe](#-equipe)
- [Sprints do projeto](#-sprints-do-projeto)
- [Instalação e execução](#-instalação-e-execução)
- [Como trabalhamos](#-como-trabalhamos)
- [Funcionalidades e integrações](#-funcionalidades-e-integrações)
- [Tecnologias e dependências](#-tecnologias-e-dependências)

---

## 📖 Sobre o projeto

O **Hortifruti SL** é um sistema de gestão desenvolvido para o Hortifruti Santa Luzia LTDA, com o objetivo de digitalizar e automatizar processos administrativos e financeiros que hoje são feitos manualmente. Entre os principais focos estão a **conciliação bancária** (extração e categorização automática de transações a partir de extratos em PDF, com consulta de saldo em tempo real via API do Banco do Brasil), o **agrupamento de vendas por cliente** para geração de cobranças consolidadas, a **emissão de boletos** (Sicoob) e **notas fiscais eletrônicas** (Focus NFe) — inclusive de forma combinada (NF-e + boleto vinculado em um único fluxo) e com anulação de notas emitidas com destinatário incorreto —, a **captura de notas de compra por foto** (extração com Gemini, fila de revisão e celular pareado), a **tabela de preços por cliente**, os **recebimentos de cartão** (CSVs da Cielo), o **cálculo de frete**, **recomendações de compra** baseadas em previsão do tempo e um **dashboard** com visão consolidada do negócio — tudo isso com notificações automáticas por e-mail e WhatsApp e armazenamento de arquivos (boletos, XMLs, extratos) na nuvem via Cloudflare R2.

O sistema é dividido em duas aplicações independentes que se comunicam via API REST:

| Aplicação | Stack | Documentação |
|---|---|---|
| **Backend** | Java 25 + Spring Boot 4.2 + MySQL | [`Codigo/Back/README.md`](Codigo/Back/README.md) |
| **Frontend** | Next.js 16 + React 19 + TypeScript + Tailwind CSS | [`Codigo/Front/README.md`](Codigo/Front/README.md) |

---

## 🌐 Acesso ao Sistema

**Site em Produção:** https://www.hortifrutisl.zone.id

### 👤 Credenciais de Acesso

Em **produção e homologação** não há usuário nem senha padrão: quando o banco está vazio, o backend cria o usuário `admin` (Gestor) com a senha da variável `BOOTSTRAP_ADMIN_PASSWORD` e exige a troca no primeiro login — ver [`Codigo/Back/README.md`](Codigo/Back/README.md#-administrador-inicial-bootstrap_admin_password). Peça o acesso a quem administra o sistema.

Apenas no perfil **`local`** (desenvolvimento) existem contas de teste:

| Papel | Usuário | Senha |
|---|---|---|
| Gestor | `root` | `root` |
| Funcionário | `admin` | `admin` |

---

## 🗂️ Estrutura do repositório

```
plf-es-2025-2-ti4-1247100-hortifruti-sl/
├── Artefatos/        # Atas, modelagem (ER, casos de uso, classes), planejamento de sprints, protótipos
├── Codigo/
│   ├── Back/         # API REST — Java + Spring Boot
│   └── Front/        # Aplicação web — Next.js + TypeScript
├── Divulgacao/
│   ├── Apresentacao/ # Slides e materiais de apresentação
│   └── Video/        # Vídeos demonstrativos e da Mostra
├── Documentacao/     # Relatório técnico (PDF), CI/CD (ci-cd.md), gerência de configuração (gcs.md) e imagens
├── scripts/          # instalar-hooks.sh (hooks do Git + diagnóstico do ambiente)
├── .githooks/        # Hook de pré-commit (Biome, Spotless, tsc, testes afetados)
├── .github/          # Workflows do GitHub Actions, scripts dos gates e modelos de issue e PR
├── CONTRIBUTING.md   # Ambiente de desenvolvimento: versões, testes e hooks
├── CHANGELOG.md      # Baselines anteriores (releases atuais ficam no GitHub)
└── README.md         # Este arquivo
```

Cada diretório possui seu próprio `README.md` detalhando seu conteúdo — veja [`Artefatos`](Artefatos/README.md), [`Codigo`](Codigo/README.md), [`Divulgacao/Apresentacao`](Divulgacao/Apresentacao/README.md), [`Divulgacao/Video`](Divulgacao/Video/README.md) e [`Documentacao`](Documentacao/README.md).

---

## 👥 Equipe

### Alunos integrantes

* Bernado Souza Alvim
* Carlos José Gomes Batista Figueiredo
* Gabriela Alvarenga Cardoso
* Marcos Alberto Ferreira Pinto
* Mateus Araujo Santos
* Rafael Ganascini de Moura

### Professores responsáveis

* Soraia Lúcia da Silva
* Lucila Ishitani

---

## 🚀 Sprints do projeto

### Sprint 1 — Planejamento e Definições Iniciais

Nesta sprint inicial, a equipe realizou o Kick Off com o cliente Vlanney Gualberto para compreender as necessidades do Hortifruti Santa Luzia LTDA. Foram definidos os requisitos funcionais e não funcionais do projeto, além da escolha das tecnologias a serem utilizadas: Java com Spring Boot para o backend e Next.js com TypeScript para o frontend. Também foram elaborados documentos essenciais como a Ata de Acordo, Termo de Sigilo e Confidencialidade, e a Procuração NIT.

A organização inicial do repositório GitHub foi estabelecida, criando a estrutura de pastas para Artefatos, Código, Divulgação e Documentação. A equipe preparou os slides da primeira apresentação e iniciou a documentação do projeto no Overleaf, estabelecendo as bases para o desenvolvimento nas sprints seguintes.

### Sprint 2 — Fundamentos do Sistema

Durante a Sprint 2, foram criados os diagramas fundamentais do sistema: Diagrama de Entidade-Relacionamento (ER) e Diagrama de Caso de Uso. Os protótipos de telas foram desenvolvidos para validação com o cliente. A implementação iniciou com funcionalidades essenciais como o cadastro e gerenciamento de usuários (RF001), cadastro e edição de clientes (RF002-RF004), e a tela de login junto com a home page.

Também foram implementadas funcionalidades críticas para o negócio: upload e visualização de extratos bancários (RF005-RF006), cálculo e visualização de frete (RF007-RF008), cadastro de produtos (RF009) e o sistema de recomendação de compras (RF010). Esta sprint estabeleceu a base operacional do sistema com os módulos de usuários, clientes e a estrutura inicial de lançamentos financeiros.

### Sprint 3 — Gestão de Compras e Dashboard

A Sprint 3 focou na expansão das funcionalidades de gestão comercial. Foi implementado o upload de notas de compra (RF014), listagem de arquivos (RF015) e a seleção de clientes com configuração de período (RF016-RF017). O módulo de visualização de informações do cliente (RF018) permitiu centralizar dados importantes para análise.

O dashboard do Hortifruti (RF024) foi desenvolvido, oferecendo uma visão consolidada das operações do negócio. A sprint também incluiu a conclusão do cadastro de produtos e visualização de recomendações de compra. Os diagramas de Caso de Uso, ER e Lógico foram atualizados para refletir as novas funcionalidades implementadas.

### Sprint 4 — Boletos e Notificações

Esta sprint concentrou-se no sistema de boletos e comunicação com clientes. Foram implementados filtros por tipo/categoria (RF011), busca de lançamentos (RF012), envio de arquivos (RF019) e personalização de mensagens (RF020). O sistema de notificações ganhou canal de envio configurável (RF021) e alertas automáticos de vencimento (RF022).

O módulo de agrupamento de vendas foi finalizado com confirmação e cancelamento de agrupamentos (RF023, RF025). A geração de boletos (RF026) com download em PDF (RF027), baixa de boleto (RF028) e consulta de boletos pendentes via WhatsApp (RF029-RF030) completaram o ciclo financeiro. Requisitos não funcionais como verificação automatizada de vencimentos, backup automatizado e monitoramento de capacidade também foram implementados.

> **Nota (descontinuação):** RF029-RF030 (chat interativo/menu de opções via WhatsApp para o cliente consultar boletos) foram removidos em refatoração posterior. O WhatsApp passou a ser usado exclusivamente como canal de envio (outbound) de notificações e documentos — ver `service/notification/whatsapp/`.

### Sprint 5 — Documentação e Entrega Final

A Sprint 5 foi dedicada à finalização do projeto e preparação para entrega. A documentação completa foi atualizada no Overleaf, incluindo metodologia, resultados obtidos, conclusão e referências bibliográficas. A ata da reunião final com o cliente foi preparada para formalizar a entrega do sistema.

A equipe elaborou os slides da apresentação final e conduziu avaliação pelos usuários através de questionário para validar a aceitação do sistema. O resumo para a Mostra foi preparado, o vídeo demonstrativo foi criado, e a organização final do GitHub Classroom foi realizada para garantir a entrega adequada de todos os artefatos do projeto.

---

## 🚀 Instalação e execução

### Pré-requisitos e versões

**JDK 25**, **Node 24** (npm 11), **Docker** em execução e **MySQL 9.7** (o `docker-compose.yml` do backend sobe um). O Maven vem
junto, pelo Maven Wrapper (`./mvnw`): não há Maven global a instalar. Versões, instalação por sistema operacional,
hooks do Git, testes e solução de problemas: **[`CONTRIBUTING.md`](CONTRIBUTING.md)** (fonte única; não são repetidas aqui). Pipelines e publicação: [`Documentacao/ci-cd.md`](Documentacao/ci-cd.md); branches, versionamento e releases: [`Documentacao/gcs.md`](Documentacao/gcs.md).

### Visão geral

```bash
# 1. Clone o repositório e prepare o ambiente (hooks do Git + diagnóstico do que falta)
git clone https://github.com/ICEI-PUC-Minas-PPLES-TI/plf-es-2025-2-ti4-1247100-hortifruti-sl.git
cd plf-es-2025-2-ti4-1247100-hortifruti-sl
bash scripts/instalar-hooks.sh

# 2. Backend — configure o .env e suba a API (porta 8080)
cd Codigo/Back
# crie e preencha o .env — ver Codigo/Back/README.md
docker compose up -d mysql
./mvnw spring-boot:run

# 3. Frontend — em outro terminal, configure o .env e suba a aplicação (porta 3000)
cd Codigo/Front
# crie e preencha o .env — ver Codigo/Front/README.md
npm ci
npm run dev
```

As instruções completas de configuração — incluindo todas as variáveis de ambiente, integrações externas, scripts de build, padrões de código e deploy — estão documentadas em cada subprojeto:

- 🔧 **Backend**: [`Codigo/Back/README.md`](Codigo/Back/README.md) — endpoints REST, módulos, variáveis de ambiente, Docker e deploy no Railway
- 🎨 **Frontend**: [`Codigo/Front/README.md`](Codigo/Front/README.md) — rotas, papéis de acesso, componentes, hooks/serviços e deploy na Vercel

### Banco de Dados

1. Suba o **MySQL 9.7** (`docker compose up -d mysql` em `Codigo/Back`) ou use uma instalação própria compatível
2. O **schema** é versionado por migrations Flyway (`src/main/resources/db/migration`, V1–V40). **As migrations sozinhas não constroem um banco vazio** (a V23 altera `combined_scores` sem que a tabela exista; coberto por `EmptyDatabaseBootstrapMysqlTest`). `ddl-auto=validate` em produção e em `hml` (o schema só muda por migration; a aplicação não sobe se uma entidade divergir); só o perfil `local` usa `update`
3. **Primeira execução com banco vazio** — carregue o esquema real de produção (estado após a V27) e deixe o Flyway aplicar V28–V40, com a baseline na versão 27. Em `Codigo/Back`, com o MySQL do Compose no ar e o `.env` preenchido:

   ```bash
   set -a; source .env; set +a
   # carrega o esquema (FKs suspensas só durante a carga) e descarta o histórico vazio que o dump traz
   ( echo "SET FOREIGN_KEY_CHECKS=0;"; cat src/test/resources/schema/schema-producao-2026-12-15.sql ) \
     | docker exec -i -e MYSQL_PWD="$LOCAL_MYSQLPASSWORD" hortifruti-mysql mysql -uroot "$LOCAL_MYSQLDATABASE"
   docker exec -e MYSQL_PWD="$LOCAL_MYSQLPASSWORD" hortifruti-mysql \
     mysql -uroot "$LOCAL_MYSQLDATABASE" -e "DROP TABLE flyway_schema_history"
   # só nesta primeira execução: a baseline padrão (11) é a do histórico antigo e colide com este esquema
   SPRING_FLYWAY_BASELINE_VERSION=27 SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
   ```

   O banco precisa já existir (o Compose o cria por `MYSQL_DATABASE`). Nas execuções seguintes **não** use `SPRING_FLYWAY_BASELINE_VERSION`: o histórico já existe. O teste `EmptyDatabaseBootstrapMysqlTest` executa esta sequência (dump → baseline 27 → V40 → validação das entidades) em MySQL 9.7 real
4. **Timezone**: `America/Sao_Paulo` · **Formato de data**: `dd/MM/yyyy`

### Troubleshooting

| Sintoma | Verificação |
|---|---|
| Erro de conexão com banco | MySQL está rodando e as credenciais do prefixo correspondente ao ambiente ativo (`LOCAL_`/`HML_`/`PROD_MYSQLUSER`/`MYSQLPASSWORD`) estão corretas |
| Erro de JWT | `LOCAL_JWT_SECRET` / `HML_JWT_SECRET` / `PROD_JWT_SECRET` (o do ambiente ativo) tem pelo menos 32 caracteres |
| Erro de certificado Sicoob/BB | Arquivo `.pfx` está corretamente codificado em Base64 em `DOCUMENT_PFX` (certificado mTLS compartilhado entre Sicoob e Banco do Brasil) |
| Falha em integrações externas | Chaves de API (Sicoob, Banco do Brasil, Google, Gemini, Focus NFe, SendGrid, Ultramsg, OpenWeather, Cloudflare R2) válidas e com permissões necessárias |

---

## 🤝 Como trabalhamos

Existe uma única branch de integração, a **`prod`**. Cada mudança segue o mesmo caminho:

1. **Issue** (formulário "Solicitação de mudança") e **branch curta** a partir da `prod`.
2. **Pull Request** para a `prod`, com os commits no padrão `tipo(escopo): descrição`.
3. **CI** no GitHub Actions: tipos, lint, testes (2 fusos), E2E, segurança (Gitleaks, Semgrep, SpotBugs, `npm audit`) e imagem Docker. A `prod` só aceita o PR com os dois checks obrigatórios verdes e a branch atualizada.
4. **Merge** na `prod`: os CIs rodam de novo e, se passarem, uma cópia sanitizada é publicada no repositório público.
5. **Versão** = tag `vX.Y.Z` (SemVer), criada pelo workflow *Release · baseline* sobre um commit validado. A publicação real está congelada até o responsável autorizar.

Detalhes: [`Documentacao/ci-cd.md`](Documentacao/ci-cd.md) (o que cada pipeline faz e como investigar uma falha) e [`Documentacao/gcs.md`](Documentacao/gcs.md) (mudanças, branches, versões, releases e responsabilidades).

---

## 🔧 Funcionalidades e integrações

#### Módulos do sistema

- **Gestão de Usuários**: cadastro e autenticação JWT, controle por papéis (Gestor e Funcionário), troca obrigatória de senha no primeiro acesso, bloqueio progressivo de login e refresh token rotativo
- **Gestão de Clientes**: CRUD completo com informações de contato e histórico de compras
- **Conciliação Bancária**: upload e processamento automático de extratos em PDF
- **Gestão de Compras**: upload de notas, compra manual, agrupamento de vendas por cliente (*combined scores*, com recálculo e troca de cliente)
- **Captura de Notas por Foto**: celular pareado envia a foto, o Gemini extrai os itens e o PC revisa numa fila, com atualização em tempo real (WebSocket)
- **Tabela de Preços por Cliente**: import do CSV oficial do cliente, revisão do casamento de produtos, reprecificação das compras e exportação CSV/PDF
- **Recebimentos de Cartão**: import dos CSVs da Cielo e consulta dos valores por data de pagamento
- **Sistema de Boletos**: integração com Sicoob para geração, consulta, baixa manual/automática e cancelamento de cobranças
- **Nota Fiscal Eletrônica**: integração com Focus NFe para emissão, DANFE, XML, cancelamento e anulação — inclusive emissão combinada de NF-e + boleto vinculado
- **Saldo Bancário**: consulta em tempo real do saldo em conta via API do Banco do Brasil
- **Notificações**: envio por e-mail (SendGrid, Gmail SMTP ou Gmail API) e WhatsApp (Ultramsg), avulso e em massa, com idempotência e resultado incerto tratado sem reenvio automático
- **Gestão de Produtos**: cadastro, catálogo fiscal, conversão caixa→kg e recomendações de compra baseadas em clima
- **Cálculo de Frete**: distância via Google Maps, endereço via Google Places e rota via OSRM (consultados pelo backend), visualização em mapa interativo
- **Dashboard**: visão consolidada das operações com gráficos financeiros
- **Backup**: armazenamento automatizado no Google Drive

#### Integrações externas

| Integração | Uso |
|---|---|
| **Sicoob** | Geração e consulta de boletos bancários (mTLS com certificado digital) |
| **Banco do Brasil** | Consulta de saldo e extrato da conta corrente (API Extratos, mTLS com o mesmo certificado do Sicoob) |
| **Focus NFe** | Emissão e gestão de notas fiscais eletrônicas |
| **Google Maps / Places** | Cálculo de frete (Distance Matrix) e autocomplete de endereços |
| **OSRM** | Linha da rota no mapa de frete |
| **Google Gemini** | Extração dos itens de notas de compra a partir de foto |
| **Cielo** | Recebimentos de cartão (CSVs exportados do portal) |
| **Google Drive** | Armazenamento de backups do banco de dados |
| **Cloudflare R2** | Armazenamento de boletos, XMLs de NF-e e extratos bancários (S3-compatible) |
| **SendGrid / Gmail** | Envio de e-mails transacionais (provedor plugável) |
| **Ultramsg** | Envio de mensagens via WhatsApp |
| **OpenWeather** | Previsão do tempo para recomendações de compra (Santa Luzia/MG) |

#### Segurança

- Autenticação via **JWT** entregue em cookie `httpOnly` (não em `localStorage`), com o frontend chamando a API em same-origin (`/api/*`) via *rewrite* do Next.js — evita bloqueio de cookies cross-site em navegadores como Safari/iOS
- Controle de acesso por papel (`@PreAuthorize` no backend, `RoleGuard` no frontend)
- Cabeçalhos de segurança (CSP com nonce, HSTS, `X-Frame-Options`) aplicados via *middleware* do Next.js
- Rate limiting por IP real do cliente (resolvido via `X-Forwarded-For`, considerando os proxies do Railway e do Next.js)
- Certificados digitais (`.pfx`) para integração bancária (Sicoob e Banco do Brasil)
- Segredos e credenciais sempre via variáveis de ambiente — nunca versionados

---

## 📦 Tecnologias e dependências

| Camada | Tecnologias principais |
|---|---|
| **Backend** | Java 25 · Spring Boot 4.2 (Web, WebSocket, Security, Data JPA) · MySQL + HikariCP + Flyway · JWT (Auth0) · Springdoc OpenAPI (Swagger UI) · MapStruct · Bucket4J (rate limiting) · Apache PDFBox/POI · Apache HttpComponents Client5 · AWS SDK S3 (Cloudflare R2) |
| **Frontend** | Next.js 16 (App Router) · React 19 · TypeScript · Tailwind CSS 4 · Chart.js · Leaflet/OSRM · Biome |
| **Integrações bancárias/fiscais** | Sicoob (boletos, mTLS) · Banco do Brasil (extratos, mTLS) · Focus NFe (NF-e) |
| **Integrações de suporte** | Google Drive (backup) · Google Maps/Places e OSRM (frete) · Gemini (extração de notas) · SendGrid/Gmail (e-mail) · Ultramsg (WhatsApp) · OpenWeather (clima) |
| **Infraestrutura** | MySQL · Cloudflare R2 (storage) · Docker (multi-stage) · Railway (backend) · Vercel (frontend) |
| **Qualidade** | Spotless + Google Java Format, ArchUnit, Testcontainers (backend) · Biome, Vitest, Playwright (frontend) · Semgrep, SpotBugs, Gitleaks (CI) |

> A lista completa de dependências e versões está nas tabelas "Tecnologias e dependências" de cada subprojeto: [Backend](Codigo/Back/README.md#-tecnologias-e-dependências) · [Frontend](Codigo/Front/README.md#-tecnologias-e-dependências)

---

<div align="center">
  <img width="70%" alt="pucminas" src="Documentacao/images/banner-institucional.svg"/>
</div>
<p align="center">Fonte do banner: <a href="https://github.com/joaopauloaramuni">João Paulo Carneiro Aramuni</a></p>

---
