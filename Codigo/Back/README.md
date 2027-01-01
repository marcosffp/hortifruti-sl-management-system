<img width="1600" style="height:auto; border-radius: 12px;" alt="banner" src="../../Documentacao/images/banner.png" />

# Backend

> Sistema de gestão para o Hortifruti Santa Luzia LTDA — automatiza a conciliação bancária (extração de dados de extratos em PDF), o agrupamento de vendas por cliente, a emissão de boletos e notas fiscais, e centraliza informações operacionais do negócio em um dashboard único.

---

## 🛠️ Stack Principal

![Java](https://img.shields.io/badge/Java-25-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2.1-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-9.7-4479A1?style=for-the-badge&logo=mysql&logoColor=white)
![Maven](https://img.shields.io/badge/Maven-3.9-C71A36?style=for-the-badge&logo=apachemaven&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Multi--stage-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![JWT](https://img.shields.io/badge/JWT-Auth0-000000?style=for-the-badge&logo=jsonwebtokens&logoColor=white)
![Swagger](https://img.shields.io/badge/Swagger-OpenAPI_3-85EA2D?style=for-the-badge&logo=swagger&logoColor=black)
![Sicoob](https://img.shields.io/badge/Sicoob-Boletos_%26_Extratos-00A651?style=for-the-badge&labelColor=00A651)
![Banco do Brasil](https://img.shields.io/badge/Banco_do_Brasil-Saldo_%26_Extratos-F9DD16?style=for-the-badge&labelColor=0038A8)
![Focus NFe](https://img.shields.io/badge/Focus_NFe-NF--e-FF7A00?style=for-the-badge)
![Cloudflare R2](https://img.shields.io/badge/Cloudflare_R2-Storage-F38020?style=for-the-badge&logo=cloudflare&logoColor=white)
![Google Drive](https://img.shields.io/badge/Google_Drive-Backup-4285F4?style=for-the-badge&logo=googledrive&logoColor=white)
![E-mail](https://img.shields.io/badge/E--mail-SendGrid_%7C_Gmail-1A82E2?style=for-the-badge)
![OpenWeather](https://img.shields.io/badge/OpenWeather-Forecast-EB6E4B?style=for-the-badge)
![Railway](https://img.shields.io/badge/Railway-Deploy-0B0D0E?style=for-the-badge&logo=railway&logoColor=white)
![Gemini](https://img.shields.io/badge/Gemini-Extração_de_notas-8E75B2?style=for-the-badge&logo=googlegemini&logoColor=white)
![Flyway](https://img.shields.io/badge/Flyway-Migrations-CC0200?style=for-the-badge&logo=flyway&logoColor=white)
![Cielo](https://img.shields.io/badge/Cielo-Recebimentos_de_cartão-0091D3?style=for-the-badge)
![WebSocket](https://img.shields.io/badge/WebSocket-Tempo_real-010101?style=for-the-badge&logo=socketdotio&logoColor=white)

---

## 📑 Sumário

- [Sobre o projeto](#-sobre-o-projeto)
- [Arquitetura](#-arquitetura)
- [Estrutura de módulos](#-estrutura-de-módulos)
- [Estrutura de pastas](#-estrutura-de-pastas)
- [APIs e endpoints](#-apis-e-endpoints)
- [Variáveis de ambiente](#-variáveis-de-ambiente)
- [Instalação e execução](#-instalação-e-execução)
- [Deploy em nuvem](#-deploy-em-nuvem)
- [Padrão de código](#-padrão-de-código)
- [Regras de arquitetura](#-regras-de-arquitetura)
- [Tecnologias e dependências](#-tecnologias-e-dependências)

---

## 📖 Sobre o projeto

O backend do **Hortifruti SL** é uma API REST que sustenta toda a operação administrativa e financeira do Hortifruti Santa Luzia LTDA. Ele recebe extratos bancários e notas de compra em PDF/planilha/foto, extrai e concilia as transações automaticamente, agrupa vendas por cliente em "scores combinados" e gera boletos (Sicoob) e notas fiscais eletrônicas (Focus NFe) a partir desses agrupamentos — inclusive em um fluxo combinado que emite a NF-e e o boleto vinculado em uma única chamada, com rollback automático da NF-e se o boleto falhar, e um fluxo de reconciliação que libera o agrupamento para reemissão quando uma NF-e ficou em erro/denegada/cancelada, evitando duplicidade. A captura de notas de compra por foto conta com extração via Gemini (com retry e backoff exponencial em erros 503), fila de revisão para capturas com falha, reprocessamento reaproveitando a imagem original sem exigir nova foto, e pareamento de dispositivo móvel (código de 6 dígitos + `device_token` em cookie httpOnly) para que o celular envie fotos direto para a fila, com notificação em tempo real via WebSocket quando a extração termina. Também mantém tabelas de preços oficiais por cliente (importadas de CSV, com revisão humana e reprecificação das compras), permite trocar o cliente de uma compra/agrupamento e recalcular agrupamentos, emite NF-e de entrada para anular notas emitidas com destinatário incorreto, importa os recebimentos de cartão a partir dos CSVs da Cielo, consulta o saldo em tempo real e importa extratos (BB e Sicoob), calcula frete (Google Maps, com autocomplete de endereço via Google Places e rota via OSRM), gera recomendações de compra baseadas em previsão do tempo (OpenWeather), envia notificações por e-mail (SendGrid, Gmail SMTP ou Gmail API — provedor plugável) e WhatsApp (Ultramsg), faz backup do banco de dados no Google Drive, armazena boletos/XMLs/extratos no Cloudflare R2 e alimenta o dashboard consolidado consumido pelo frontend. Operações com efeito externo (emissão/cancelamento de NF-e, emissão de boleto, envio de notificações, importação de extratos) são registradas antes da chamada e conciliadas depois, de modo que uma falha no meio nunca gera emissão duplicada. A autenticação usa JWT de curta duração com refresh token rotativo, e o login é protegido contra brute-force com lockout progressivo e auditoria de tentativas.

---

## 🏛️ Arquitetura

A aplicação segue uma **arquitetura em camadas** (*layered architecture*), com separação clara entre apresentação, regras de negócio e persistência — favorecendo testabilidade e organização por domínio.

```
┌──────────────────────────────────────────────────────────────┐
│                        Controller                            │
│         REST Controllers · Validação · Segurança             │
└────────────────────────┬─────────────────────────────────────┘
                         │ DTOs (request/response)
┌────────────────────────▼─────────────────────────────────────┐
│                         Service                              │
│   Regras de negócio · Orquestração · Integrações externas    │
└──────┬──────────────┬──────────────┬─────────────────┬───────┘
       │              │              │                 │
  Repository      Mapper         Exception          Config
  (Spring Data   (MapStruct/    (Tratamento de    (Segurança JWT,
   JPA / MySQL)   Lombok)        domínio)          rate limit,
                                                    integrações)
```

**Padrões centrais:**

| Padrão | Onde se aplica |
|---|---|
| DTO + Mapper (MapStruct) | Conversão entre entidades JPA e objetos de request/response |
| Access token + refresh token rotativo, ambos em cookie `httpOnly` | `AuthController` emite `auth_token` (curta duração) e `refresh_token` no login; `POST /auth/refresh` rotaciona o refresh token a cada uso — reuso de um token já revogado é tratado como vazamento e derruba todas as sessões ativas do usuário (`RefreshTokenService`) |
| Proteção de login contra brute-force | `LoginProtectionService` aplica lockout progressivo (15min → 1h → 24h) por conta **e** por IP, com e-mail de alerta (`SECURITY_ALERT_EMAILS`) e auditoria de toda tentativa (`LoginAuditLog`/`LoginLockout`), sem depender de Redis |
| Controle de acesso por papel (`@PreAuthorize`) | Endpoints sensíveis restritos a `MANAGER` |
| Rate limiting | Bucket4J (`RateLimitingFilter`) protege endpoints por IP + rota; o IP real do cliente é resolvido via `X-Forwarded-For`, já que a app roda atrás dos proxies do Railway e do *rewrite* same-origin do Next.js |
| Agendamento (`@Scheduled`) | Limpeza diária de refresh tokens expirados |
| Processamento assíncrono (`@Async`) | Notificações em massa e operações de backup não bloqueiam a requisição |
| mTLS (certificados `.pfx` + `.pem`) | Autenticação mútua compartilhada entre Sicoob (boletos e extrato) e Banco do Brasil (saldo e extrato) |
| Provedor de e-mail plugável (`EmailSender`) | `EMAIL_PROVIDER` escolhe em runtime entre SendGrid, Gmail SMTP e Gmail API (reaproveitando a autorização OAuth do backup no Drive), sem trocar código |
| Armazenamento de objetos (S3-compatible) | `R2StorageService` grava/lê/move boletos, XMLs de NF-e e extratos no Cloudflare R2 |
| Fila de captura de notas + reprocessamento | Fotos de notas de compra (upload direto ou via dispositivo pareado) caem numa fila de revisão (`CapturaNotaPendenteService`); capturas com erro de extração podem ser reprocessadas reaproveitando a imagem já salva no R2, sem pedir nova foto |
| Retry com backoff exponencial | `GeminiExtractionService` reexecuta a extração em erro `503` da API do Gemini, com nº de tentativas e espera inicial configuráveis (`GEMINI_RETRY_MAX_TENTATIVAS`, `GEMINI_RETRY_ESPERA_INICIAL_MS`) |
| Reconciliação de emissões fiscais | `POST /invoices/{combinedScoreId}/reconciliar` consulta o status real na Focus NFe e libera o agrupamento para nova emissão quando a NF-e ficou em erro/denegada/cancelada, evitando NF-e ou boleto duplicados |
| Pareamento de dispositivo móvel | Código de uso único de 6 dígitos (TTL configurável) autentica o celular sem login completo; o `device_token` resultante trafega só em cookie `httpOnly` (nunca no corpo da resposta) e expira por inatividade prolongada |
| Notificação em tempo real (WebSocket) | Ticket de curta duração (`POST /realtime/ws-ticket`) autentica a conexão WebSocket que avisa a fila de capturas pendentes assim que uma extração termina |
| Operações externas e idempotentes | `ExternalOperation` (NF-e/boleto) grava a chave de correlação **antes** da chamada HTTP e é conciliada depois consultando o sistema externo (`BilletIssueReconciler`, `InvoiceOperationReconcilers`…), sem nunca repetir a ação; `IdempotentOperation` dá chave de idempotência (gerada pelo cliente) a envio de notificações e importação de extratos. Gestão manual em `/external-operations` (`MANAGER`) |
| Fronteira transacional T1 / HTTP / T2 | Chamadas a sistemas externos rodam fora de transação: T1 registra a intenção, a chamada acontece, T2 grava o resultado |
| Cota de uso por usuário | `UsageQuota` limita as consultas de mapas (autocomplete, detalhes, rota) por pessoa e por minuto; estado em memória, por instância |
| Migrações de schema versionadas (Flyway) | `spring-boot-starter-flyway` aplica os scripts de `resources/db/migration` (`V1`…`V40`) na subida; em `hml` e `prod` o Hibernate só **valida** (`ddl-auto=validate`), então o schema só muda por migration |
| Testes de arquitetura (ArchUnit) | `src/test/.../architecture` impõe as fronteiras entre camadas/domínios (ex.: controllers não acessam repositórios, `config` não depende de `service`, sem `RestTemplate`) |

---

## 🧩 Estrutura de módulos

| Módulo (`service/…`) | Responsabilidade | Integração externa |
|---|---|---|
| `user` / `auth` (`config/auth`) | Cadastro e gestão de usuários (papéis: Manager, Employee); login com JWT + refresh token rotativo, lockout progressivo por conta/IP e auditoria de tentativas | — |
| `purchase` | Clientes, compras (inclusive manuais e duplicação), agrupamento de vendas (`CombinedScore`: criação, recálculo, troca de cliente, histórico de status, PDF de fotos, inclusive "somente boleto"), produtos por nota, captura de notas por foto com fila de revisão e reprocessamento, e tabela de preços oficial por cliente (import, revisão, duplicação, exportação CSV/PDF) | Gemini (extração) |
| `cielo` | Importação dos CSVs do portal da Cielo e consulta de recebimentos de cartão (exatos e estimados), em centavos; envio atômico | — (arquivos exportados da Cielo) |
| `finance` | Importação de extratos bancários (PDF, BB e Sicoob), transações, categorização, exportação (Excel/ZIP) e consulta de saldo/extrato em tempo real (`BBSaldoService`, `finance/bb`, `finance/sicoob`) | Apache PDFBox · Apache POI · Banco do Brasil (mTLS) · Sicoob (mTLS) |
| `billet` | Geração, consulta, listagem de boletos em aberto, baixa manual (`mark-paid`), 2ª via, cancelamento por agrupamento ou por "nosso número" | Sicoob (mTLS) |
| `invoice` | Emissão, consulta, cancelamento, anulação (NF-e de entrada) e armazenamento de notas fiscais eletrônicas (XML/DANFE), emissão combinada de NF-e + boleto (`IssueInvoiceWithBilletService`), reconciliação de emissões com falha parcial (evita duplicidade) e relatórios fiscais (ICMS, vendas, pagamentos) | Focus NFe |
| `product` (`service/product`) | Catálogo de produtos fiscais (`FiscalProduct`) usado na composição de notas fiscais e import do peso de referência de caixa (conversão caixa→kg) | — |
| `storage` | Geração de chaves de objeto e upload/download/move de arquivos (boletos, XMLs, extratos, fotos de notas) | Cloudflare R2 (S3-compatible) |
| `freight` | Cálculo de distância e frete entre endereços e configuração de custos | Google Maps Distance Matrix |
| `maps` | Autocomplete e detalhes de endereço e linha da rota do mapa de frete, com cota por usuário | Google Places · OSRM |
| `operation` | Operações idempotentes e conciliação de operações externas (NF-e/boleto) | — |
| `billing` | Cancelamento e exclusão definitiva de agrupamentos | — |
| `climate` | Previsão do tempo e recomendações de compra de produtos sazonais | OpenWeather |
| `notification` | Envio de e-mails (provedor plugável), mensagens de WhatsApp e notificações em massa para clientes e contabilidade | SendGrid · Gmail (SMTP/API) · Ultramsg |
| `realtime` (`service/realtime`, `config/realtime`) | Notificação em tempo real via WebSocket para a fila de capturas de notas pendentes, autenticada por ticket de curta duração (o transporte vive em `websocket/`) | — |
| `device` (`service/device`, `controller/device`) | Pareamento de dispositivo móvel via código de 6 dígitos, permitindo que o celular envie fotos de notas sem sessão de usuário completa | — |
| `backup` | Autenticação OAuth2, geração de CSV e upload periódico (ou por período) de backups do banco | Google Drive |
| `scheduler` | Monitoramento de armazenamento do banco (`DatabaseStorageMonitorService`); o alerta de teste é acionado via `POST /api/notifications/test/database-storage-alert` | — |

---

## 📁 Estrutura de pastas

> 📄 **Cada pasta de código-fonte tem seu próprio `README.md`** com a lista de arquivos daquela pasta, o tipo de cada um (`@Service`, `@Entity`, `record`…) e sua responsabilidade específica — inclusive rotas expostas (controllers), entidades/relacionamentos (model) e quando cada exceção é lançada (exception). Para entender um pacote específico, leia o README dele em vez de abrir arquivo por arquivo; este README raiz cobre só a visão geral.

```
Back/
├── src/
│   ├── main/
│   │   ├── java/com/hortifruti/sl/hortifruti/
│   │   │   ├── HortifrutiSlApplication.java
│   │   │   ├── controller/          # Controllers REST — cada subpasta = 1 domínio (README.md em cada uma)
│   │   │   │   ├── backup/ · billet/ · billing/ · cielo/ · climate/ · dashboard/ · device/
│   │   │   │   ├── finance/ · freight/ · invoice/ · maps/ · notification/ · operation/
│   │   │   │   ├── product/ · purchase/ · realtime/ · user/
│   │   │   ├── service/             # Regras de negócio e orquestração
│   │   │   │   ├── backup/ (auth/ · folders/ · oauth/) · billet/ · billing/ · bootstrap/ · cielo/
│   │   │   │   ├── climate/ · dashboard/ · device/ · finance/ (bb/ · sicoob/ · transaction/) · freight/
│   │   │   │   ├── googleauth/ · invoice/ (annulment/ · factory/ · tax/…) · maps/ · migration/
│   │   │   │   ├── notification/ (email/ · whatsapp/) · operation/ · product/
│   │   │   │   ├── purchase/ (client/ · combinedscore/ · nota/ · tabelapreco/)
│   │   │   │   ├── realtime/ · scheduler/ · storage/ · user/
│   │   │   ├── integration/         # Clientes HTTP externos, 1 subpasta por fornecedor
│   │   │   │   ├── bb/ · sicoob/ · focus/ · gemini/ · googlemaps/ · maps/ · openweather/ · whatsapp/
│   │   │   ├── repository/          # Repositórios Spring Data JPA (subpastas espelham o model)
│   │   │   ├── model/               # Entidades JPA + enums, 1 subpasta por domínio
│   │   │   ├── dto/                 # DTOs de request/response, organizados por domínio
│   │   │   ├── mapper/              # Mappers MapStruct (entidade ⇄ DTO), por domínio
│   │   │   ├── config/              # Segurança JWT, rate limiting, RestClient, Swagger, WebSocket, mTLS, R2
│   │   │   │   ├── auth/ · email/ · freight/ · http/ · maps/ · notification/
│   │   │   │   ├── realtime/ · ssl/ · storage/
│   │   │   ├── exception/           # Exceções de domínio + GlobalExceptionHandler
│   │   │   ├── websocket/           # Transporte WebSocket de /ws/realtime
│   │   │   ├── util/                # Utilitários compartilhados (datas, fuzzy match, paginação, retry…)
│   │   │   └── tools/               # Ferramentas de manutenção pontuais
│   │   └── resources/
│   │       ├── application.properties (+ application-{local,hml,prod}.properties)
│   │       ├── db/migration/        # Scripts versionados do Flyway (V1…V40)
│   │       ├── products.yml         # Catálogo de produtos para recomendação climática
│   │       ├── static/images/       # Imagens usadas nos e-mails
│   │       └── templates/email/     # Templates HTML dos e-mails
│   └── test/java/com/hortifruti/sl/hortifruti/
│       ├── architecture/            # Regras ArchUnit de fronteira entre camadas/domínios
│       ├── schema/                  # Flyway × entidades, ddl-auto por perfil, banco vazio (Testcontainers MySQL)
│       ├── security/ · startup/     # Autenticação ponta a ponta e subida da aplicação
│       └── controller/ · service/ · integration/ · …   # Testes por camada (servidores HTTP locais, sem rede externa)
├── Dockerfile                       # Build multi-stage (Maven Wrapper + Temurin 25 JDK → Temurin 25 JRE)
├── docker-compose.yml               # MySQL local (e, com o perfil `full`, o backend em contêiner)
├── railway.json                     # Healthcheck do deploy (/actuator/health)
├── scripts/                         # format.sh / format.bat: atalhos para formatação via Spotless
├── config/spotbugs/                 # Filtros e taint config do SpotBugs (perfil sast)
├── .env.example                     # Modelo do .env (lista completa de variáveis)
├── pom.xml
└── .env                             # Nunca versionar
```

---

## 🌐 APIs e endpoints

Documentação interativa disponível em `http://localhost:8080/swagger-ui.html` após subir a aplicação.

### Autenticação e usuários

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/auth` | Login — valida credenciais (com proteção de lockout progressivo) e emite `auth_token` + `refresh_token` em cookies `httpOnly` |
| `GET` | `/auth/me` | Retorna o usuário autenticado (lido do cookie/sessão) |
| `POST` | `/auth/refresh` | Rotaciona o refresh token (revoga o atual e emite um novo) e emite novo access token |
| `POST` | `/auth/logout` | Revoga access token e refresh token e limpa os cookies |
| `POST` | `/users/register` | Cadastrar novo usuário |
| `GET` | `/users/all` | Listar usuários |
| `PUT` | `/users` · `/users/{id}` | Atualizar usuário (próprio ou por ID) |
| `GET` | `/users/count` | Contar usuários cadastrados |
| `DELETE` | `/users/delete/{username}` | Remover usuário |

### Clientes (`/clients`)

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/clients/register` | Cadastrar cliente |
| `GET` | `/clients` · `/clients/{id}` · `/clients/name/{name}` | Listar e buscar clientes |
| `PUT` | `/clients/{id}` | Atualizar cliente |
| `DELETE` | `/clients/{id}` | Remover cliente *(Gestor)* |
| `GET` | `/clients/with-last-purchase` | Clientes com dados da última compra |
| `GET` | `/clients/{id}/summary` · `/clients/for-selection` | Resumo do cliente e listagem para seleção |

### Compras e agrupamento de vendas

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/purchases/process` | Upload e processamento de notas de compra (multipart) |
| `POST` | `/purchases/manual` | Criar compra manualmente, sem upload de nota |
| `PATCH` | `/purchases/{id}/date` · `/purchases/{id}/client` | Alterar a data da compra; trocar o cliente de uma compra avulsa (reaplica a tabela de preços do novo cliente) |
| `POST` | `/purchases/{id}/duplicate` | Duplicar uma compra |
| `GET` | `/purchases/client/{clientId}/ordered` | Compras paginadas de um cliente |
| `GET` | `/purchases/{id}/products` · `/purchases/date-range` | Produtos da compra e busca por período |
| `GET` | `/purchases/{id}/imagem` | Imagem da nota associada à compra |
| `POST` | `/purchases/{id}/products` | Adicionar produtos a uma compra existente |
| `DELETE` | `/purchases/{id}` | Remover compra |
| `POST` | `/combined-scores/create` | Criar agrupamento de vendas (score combinado) |
| `POST` | `/combined-scores/create-wildcard-billet` | Criar agrupamento avulso com produto coringa (R$1/kg), para clientes "somente boleto" |
| `GET` | `/combined-scores` · `/combined-scores/last-per-client` | Listar agrupamentos paginados e o último agrupamento de cada cliente |
| `PATCH` | `/combined-scores/{id}/client` | Trocar o cliente do agrupamento (e das compras ligadas), enquanto não houve boleto nem NF |
| `POST` | `/combined-scores/{id}/recalculate` | Recalcular o agrupamento refazendo a busca das compras do período |
| `GET` | `/combined-scores/{id}/grouped-products` | Listar produtos agrupados do agrupamento |
| `GET` | `/combined-scores/{id}/imagens` · `/combined-scores/{id}/fotos/pdf` | Imagens das notas do agrupamento e PDF consolidado das fotos |
| `PATCH` | `/combined-scores/confirm-payment/{id}` · `/cancel-payment/{id}` | Confirmar ou cancelar pagamento do agrupamento |
| `DELETE` | `/combined-scores/{id}` | Cancelar agrupamento (`CombinedScoreCancellationController`) |
| `PUT` / `DELETE` | `/invoice-products/{id}` | Editar ou remover produto de uma nota |

### Captura de notas por foto (`/api/compras/notas`)

Fluxo de extração automática de notas de compra a partir de uma foto (via Gemini), com fila de revisão para capturas que falharam na extração.

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/api/compras/notas/upload` | Upload simples da foto da nota |
| `POST` | `/api/compras/notas/extrair` | Extração síncrona dos dados da nota via Gemini |
| `POST` | `/api/compras/notas/capturas` | Recebe foto de um dispositivo pareado (`DEVICE_CAPTURE`) ou de um usuário autenticado; responde `202` e processa a extração em segundo plano |
| `GET` | `/api/compras/notas/pendentes` | Listar a fila de capturas pendentes do usuário (tela do PC) |
| `GET` | `/api/compras/notas/pendentes/{id}/imagem` | Baixar a foto original da captura pendente, para comparação lado a lado na revisão |
| `POST` | `/api/compras/notas/pendentes/{id}/reprocessar` | Reprocessar uma captura com erro de extração, reaproveitando a imagem original (sem exigir nova foto); resultado chega por notificação em tempo real |
| `POST` | `/api/compras/notas/pendentes/{id}/confirmar` | Confirmar os dados revisados da captura como uma compra real |
| `GET` | `/api/compras/notas/tabela-preco-vigente` | Tabela de preços vigente do cliente, para o cross-check de preço na revisão |
| `POST` | `/api/compras/notas/pendentes/{id}/descartar` | Descartar uma captura pendente |

### Tabela de preços por cliente (`/api/compras/tabela-preco-cliente`) *(Gestor)*

Importa o CSV oficial de preços de um cliente, com revisão humana do casamento entre os produtos dele e o catálogo fiscal.

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/clientes/{clienteId}/importar` | Importar o CSV (multipart); itens com mapeamento já confirmado entram direto, os demais vão para revisão |
| `GET` | `/{tabelaId}` · `/clientes/{clienteId}` | Tabela com itens; histórico de tabelas do cliente |
| `POST` | `/{tabelaId}/itens/{itemId}/confirmar` · `/sem-correspondencia` | Confirmar o produto de um item ou marcá-lo sem correspondência |
| `POST` | `/{tabelaId}/confirmar-lote` · `/{tabelaId}/confirmar` | Confirmar itens em lote / confirmar a tabela inteira |
| `POST` | `/{tabelaId}/duplicar` | Copiar a tabela para outra competência (mês/ano) |
| `GET` | `/{tabelaId}/exportar/csv` · `/exportar/pdf` | Exportar a tabela confirmada |

### Dispositivos pareados (`/api/dispositivos`)

Permite que um celular capture fotos de notas diretamente para a fila de revisão, sem uma sessão de usuário completa — autenticado por um `device_token` próprio, em cookie `httpOnly`.

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/api/dispositivos/pareamento/iniciar` | Gerar código de pareamento de 6 dígitos (usuário autenticado no PC) |
| `POST` | `/api/dispositivos/pareamento/confirmar` | Público — celular confirma o código e recebe o `device_token` em cookie `httpOnly` |
| `GET` | `/api/dispositivos/pareamento/status` | Público — verificar se o celular já possui um `device_token` válido |
| `POST` | `/api/dispositivos/pareamento/desvincular` | Público — limpar o `device_token` local do celular |
| `GET` | `/api/dispositivos/pareamento` | Listar dispositivos vinculados ao usuário |
| `DELETE` | `/api/dispositivos/pareamento/{id}` | Revogar um dispositivo vinculado |

### Tempo real e catálogo fiscal

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/realtime/ws-ticket` | Emitir ticket de curta duração para autenticar a conexão WebSocket da fila de capturas pendentes |
| `GET` | `/fiscal-products` | Listar o catálogo de produtos fiscais usado na composição de notas fiscais |
| `POST` | `/api/produtos/conversao-caixa/importar` | Importar o CSV `COD,UNIDADE,KG` com o peso de referência de cada caixa |
| `GET` | `/actuator/health` | Healthcheck público, sem detalhes (usado pelo Railway) |

### Boletos — Sicoob (`/billet`)

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/billet/generate/{combinedScoreId}` | Gerar boleto em PDF (com vencimento opcional) |
| `GET` | `/billet/client/{clientId}` | Listar boletos de um cliente (pagador), com filtros opcionais |
| `GET` | `/billet/open` | Listar todos os boletos em aberto de todos os clientes |
| `GET` | `/billet/issue-copy/{idCombinedScore}` | Emitir 2ª via |
| `GET` | `/billet/{combinedScoreId}/file` | Baixar o PDF armazenado no R2 (sem emitir nova via no Sicoob) |
| `POST` | `/billet/cancel/{idCombinedScore}` | Cancelar (baixar) boleto pelo agrupamento |
| `POST` | `/billet/cancel-by-number` | Cancelar (baixar) boleto avulso pelo "nosso número" |
| `PATCH` | `/billet/mark-paid/{combinedScoreId}` | Marcar boleto como pago manualmente (pagamento recebido fora do Sicoob) |
| `GET` | `/billet/{combinedScoreId}` | Consultar boleto pelo agrupamento |

### Notas fiscais — Focus NFe (`/invoices`)

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/invoices/issue/{combinedScoreId}` | Emitir NF-e |
| `POST` | `/invoices/issue-with-billet/{combinedScoreId}` | Emitir NF-e e o boleto vinculado em um único fluxo (com rollback automático da NF-e em caso de falha) |
| `POST` | `/invoices/{combinedScoreId}/reconciliar` | Consultar o status real da NF-e na Focus NFe e liberar o agrupamento para nova emissão quando ela ficou em erro/denegada/cancelada, evitando duplicidade |
| `GET` | `/invoices/open` | Listar agrupamentos com NF-e emitida mas sem boleto vinculado, pendentes de confirmação manual |
| `GET` | `/invoices/consulta/{ref}` | Consultar status da nota |
| `GET` | `/invoices/{ref}/danfe` · `/invoices/{ref}/xml/download` | Baixar DANFE e XML |
| `DELETE` | `/invoices/{ref}/cancel` | Cancelar nota (`justificativa` obrigatória; `extemporaneo` opcional para cancelamento fora do prazo) |
| `GET` | `/invoices/xml-storage` · `/invoices/xml-storage/{ref}/download` | Consultar e baixar XMLs armazenados por período *(Gestor)* |
| `POST` | `/invoices/{ref}/annul` | Anular uma NF-e de venda emitida com destinatário incorreto, emitindo a NF-e de entrada correspondente |
| `GET` | `/invoices/annulments/{annulmentRef}` · `/invoices/{ref}/annulments` | Consultar uma anulação e listar as anulações de uma nota |

### Financeiro (`/statements`, `/transactions`, `/finance/bank-balance`) *(Gestor)*

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/finance/bank-balance` | Saldo disponível em conta corrente, via API do Banco do Brasil |
| `GET` | `/statements` | Listar todos os extratos importados |
| `POST` | `/statements/sicoob-api/import` | Importar extrato do Sicoob (mês/ano, dia inicial/final opcionais) |
| `GET` | `/statements/sicoob-api/export/pdf` · `/export/excel` | Baixar o extrato do Sicoob no layout original |
| `POST` | `/statements/bb-api/import` | Importar extrato do Banco do Brasil (`dataInicio`/`dataFim`, máx. 31 dias) |
| `GET` | `/statements/bb-api/export/pdf` · `/export/excel` | Baixar o extrato do BB no layout original |
| `GET` | `/transactions` | Transações filtradas e paginadas (busca/tipo/categoria) |
| `GET` | `/transactions/revenue` · `/expenses` · `/balance` | Receita, despesas e saldo por período |
| `GET` | `/transactions/categories` | Listar categorias de transação (sem restrição de papel) |
| `PUT` / `DELETE` | `/transactions/{id}` | Editar ou remover transação |
| `POST` | `/transactions/export` · `/export-complete` | Exportar transações como Excel ou ZIP com relatórios |
| `GET` | `/transactions/report/pdf` · `/report/excel` | Relatório consolidado (BB + Sicoob) por período, com padrão de mês anterior quando datas não informadas |

### Recebimentos de cartão — Cielo (`/api/recebimentos-cartao`) *(Gestor)*

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/api/recebimentos-cartao` | Recebimentos por data, forma e exato/estimado (valores em centavos) |
| `POST` | `/api/recebimentos-cartao/importar` | Enviar os CSVs do portal da Cielo; substitui o período de forma atômica (`422` com erros bloqueantes, `409` se precisa confirmar ou há envio em andamento) |

### Operações idempotentes e externas

| Método | Rota | Descrição |
|---|---|---|
| `POST` | `/api/operations` | Registrar o lote de uma operação (envio de notificações, importação de extratos) antes do primeiro envio; repetir devolve o estado atual |
| `GET` | `/api/operations/{operationId}` · `POST .../cancel` | Consultar o estado real / cancelar os itens ainda não processados (nunca reenvia nada) |
| `GET` | `/external-operations` · `/summary` · `/{id}` | Operações externas de NF-e/boleto: pendentes, incertas e confirmadas só no externo *(Gestor)* |
| `POST` | `/external-operations/{id}/reconcile` · `/resolve-not-executed` | Forçar a conciliação ou encerrar manualmente com justificativa *(Gestor)* |

### Mapas (`/maps`)

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/maps/places/autocomplete` · `/maps/places/details` | Autocomplete e detalhes de endereço (Google Places), com cota por usuário |
| `POST` | `/maps/route` | Linha da rota para o mapa (OSRM) |

### Dashboard, produtos e clima

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/dashboard` | Visão consolidada do negócio (período, mês, ano) *(Gestor)* |
| `GET` | `/dashboard/icms-report/monthly/{start}/{end}` | Relatório mensal de ICMS (ZIP) *(Gestor)* |
| `GET` / `POST` / `PUT` / `DELETE` | `/products`, `/products/{id}`, `/products/search`, `/products/paginated`, `/products/count` | CRUD, busca e paginação de produtos *(Gestor)* |
| `GET` | `/api/weather/forecast/5days` | Previsão do tempo de 5 dias (Santa Luzia/MG) |
| `GET` | `/api/recommendations/by-temperature/{category}` · `/by-date` | Recomendações de compra por clima |

### Notificações, frete e backup

| Método | Rota | Descrição |
|---|---|---|
| `GET` | `/api/notifications/accounting/recipients` | Listar destinatários da contabilidade |
| `POST` | `/api/notifications/client/documents` | Enviar documentos ao cliente (e-mail/WhatsApp/ambos) |
| `POST` | `/api/notifications/accounting/generic-files` | Enviar arquivos à contabilidade |
| `POST` | `/api/notifications/send-bulk` | Enviar notificações em massa |
| `POST` | `/api/notifications/test/database-storage-alert` | Disparar e-mail de teste com o tamanho atual do banco |
| `POST` | `/distance` · `GET /distance/freight-config` · `PATCH /distance/freight-config` | Calcular frete e consultar/atualizar configuração *(Gestor)* |
| `POST` | `/backup` | Disparar backup para o Google Drive (`startDate`/`endDate` opcionais) *(Gestor)* |
| `GET` | `/backup/storage` | Consultar tamanho atual do banco e limite máximo *(Gestor)* |
| `GET` | `/backup/oauth2callback` | Callback OAuth2 do Google Drive |

---

## 👤 Administrador inicial (`BOOTSTRAP_ADMIN_PASSWORD`)

Em **hml/prod**, quando a tabela `users` está **vazia**, a aplicação cria o usuário `admin` (MANAGER, troca de senha obrigatória no primeiro login) com a senha da variável de ambiente `BOOTSTRAP_ADMIN_PASSWORD`. A senha **nunca** é gerada, impressa nem registrada em log, e não existe valor padrão.

| Situação | Comportamento |
|---|---|
| Há usuários (qualquer um) | Sobe normalmente; a variável é ignorada e **nenhuma senha existente é alterada**, a cada reinício. |
| Banco vazio + variável válida (8–20 caracteres, mesma regra de `UserService`) | Cria `admin` com hash BCrypt, `mustChangePassword=true`. Log: só "conta administrativa inicial criada". |
| Banco vazio + variável ausente/vazia | **A aplicação não sobe**, com a mensagem `…BOOTSTRAP_ADMIN_PASSWORD não está configurada…` (sem valor). Nenhuma conta é criada. |
| Banco vazio + variável fora da regra | **Não sobe**: `BOOTSTRAP_ADMIN_PASSWORD inválida: A senha deve ter entre 8 e 20 caracteres` (sem o valor). |
| Perfil `local` | Inalterado: contas de desenvolvimento `root` (MANAGER) e `admin` (EMPLOYEE), só para uso local. |

**Primeiro bootstrap (hml/prod)**
1. No painel do Railway, em *Variables* do serviço, crie `BOOTSTRAP_ADMIN_PASSWORD` com uma senha forte gerada na hora (gerenciador de senhas). Não use o `.env` do repositório.
2. Faça o deploy. Confirme no log a linha "Conta administrativa inicial 'admin' criada…".
3. Entre como `admin` com essa senha; o sistema exige a troca imediatamente.
4. Depois da troca, **remova** a variável. É seguro: com usuários cadastrados ela nunca mais é lida. (Se a deixar, ela não tem efeito, mas é um segredo desnecessário no painel.)

**Se o bootstrap falhar / recuperação administrativa**
- Aplicação não sobe por causa da variável: corrija a variável e faça novo deploy (nada foi gravado).
- Esqueceu a senha antes de trocar, ou perdeu o acesso do único gerente, e o banco **já tem** usuários: a variável não recria nada. Opções: outro gerente redefine a senha (`PUT /users/{id}`), ou, sem nenhum gerente, atualização direta no banco do hash BCrypt de `users.password` (gerado fora do sistema) com `must_change_password=1`, por quem tem acesso ao banco, e registrar o ocorrido. Não há endpoint de recuperação da senha inicial, de propósito.
- Para refazer do zero um ambiente de **homologação** sem dados: esvazie `users`, defina a variável e reinicie.

---

## 🔑 Variáveis de ambiente

Crie um arquivo `.env` na raiz de `Codigo/Back/` com as variáveis abaixo. **Nunca versionar em produção.**

O `.env` é carregado pelo mecanismo nativo do Spring Boot (`spring.config.import=optional:file:.env[.properties]`, em `application.properties`), a partir do diretório de trabalho. Ele é lido como arquivo `.properties`: **aspas são mantidas no valor** (escreva `CHAVE=valor`, sem aspas) e `\` é caractere de escape. Variáveis do sistema operacional têm precedência sobre o `.env`.

Algumas variáveis têm uma versão por ambiente (`LOCAL_`, `HML_`, `PROD_`), selecionada pelo profile ativo (`SPRING_PROFILES_ACTIVE`): banco, `JWT_SECRET`, credenciais do R2, Banco do Brasil e Focus NFe. As demais são únicas. A lista completa e comentada está em **`.env.example`** — o resumo abaixo cobre o essencial:

```dotenv
# ── Ambiente ativo ─────────────────────────────
SPRING_PROFILES_ACTIVE=local

# ── URLs (valores do ambiente ativo) ───────────
FRONTEND_URL=http://localhost:3000
BACKEND_URL=http://localhost:8080

# ── MySQL (uma por ambiente: LOCAL_, HML_, PROD_) ─
LOCAL_MYSQLHOST=localhost
LOCAL_MYSQLPORT=3306
LOCAL_MYSQLDATABASE=hortifruti_sl
LOCAL_MYSQLUSER=root
LOCAL_MYSQLPASSWORD=root
# HML_* / PROD_* com o mesmo conjunto. Opcional: HML_MYSQL_SSL_MODE / PROD_MYSQL_SSL_MODE
# (padrão REQUIRED; meta VERIFY_CA). Deixe AUSENTE para o padrão — vazia quebra a URL.

# ── Autenticação (um segredo por ambiente, mín. 32 caracteres, nunca compartilhado) ─
LOCAL_JWT_SECRET=
HML_JWT_SECRET=
PROD_JWT_SECRET=
# E-mails avisados quando um lockout de login é ativado (throttle de 30min)
SECURITY_ALERT_EMAILS=email1@empresa.com,email2@empresa.com

# ── Google ─────────────────────────────────────
# Sem GOOGLE_REDIRECT_URI: o callback é BACKEND_URL + /backup/oauth2callback.
CREDENTIALS_GOOGLE=chave_google_maps_distance_matrix
GOOGLE_PLACES_KEY=chave_propria_do_places   # autocomplete/detalhes; restrinja só à Places API
OSRM_BASE_URL=                              # servidor compatível com OSRM (linha da rota)
MAPS_QUOTA_AUTOCOMPLETE=                    # cota por usuário/minuto, em memória por instância
MAPS_QUOTA_DETAILS=
MAPS_QUOTA_ROUTE=
GOOGLE_DRIVE_CREDENTIALS=credenciais_google_em_base64
GOOGLE_TOKENS_ENCRYPTION_KEY=               # AES-256 em Base64 (openssl rand -base64 32); criptografa os tokens OAuth no banco
GMAIL=seu_email@gmail.com
GMAIL_PASSWORD=app_password

# ── Sicoob (boletos e extrato) ─────────────────
SICOOB_CLIENT_ID=
SICOOB_API_URL=https://api.sicoob.com.br
SICOOB_AUTH_URL=https://auth.sicoob.com.br
SICOOB_SCOPE=cobranca_boletos
SICOOB_NUM_CLIENTE=
SICOOB_NUM_CONTA_CORRENTE=
# SICOOB_PROXY_URL: opcional (saída por IP fixo liberado na allowlist do Sicoob)

# ── Certificado mTLS (compartilhado por Sicoob e Banco do Brasil), em Base64 ─
DOCUMENT_PFX=
PASSWORD_PFX=
DOCUMENT_PEM=

# ── Banco do Brasil (uma por ambiente: HML_BB_*, PROD_BB_*) ─
HML_BB_AMBIENT=hml
HML_BB_APP_KEY=
HML_BB_BASIC=
HML_BB_AGENCIA=
HML_BB_CONTA=
HML_BB_SCOPE=extrato-info
# PROD_BB_* com o mesmo conjunto. *_BB_MCITESTE só vale quando *_BB_AMBIENT=hml.
# O .env.example lista também CLIENT_ID/CLIENT_SECRET/REGISTRATION_ACCESS_TOKEN por ambiente.

# ── OpenWeather ────────────────────────────────
API_TOKEN=
API_URL=https://api.openweathermap.org/data/2.5/forecast

# ── Focus NFe (HML_ e PROD_; local reaproveita HML) ─
HML_FOCUS_NFE_TOKEN=
HML_FOCUS_NFE_API_URL=https://homologacao.focusnfe.com.br
PROD_FOCUS_NFE_TOKEN=
PROD_FOCUS_NFE_API_URL=https://api.focusnfe.com.br
FOCUS_NFE_CNPJ_EMITENTE=
COMPANY_NAME=
COMPANY_CNPJ=
COMPANY_STATE_REGISTRATION=

# ── Notificações ───────────────────────────────
ULTRAMSG_TOKEN=
ULTRAMSG_INSTANCE_ID=
# sendgrid (padrão) | gmail (SMTP; bloqueado em hosts que fecham 587/465, como o Railway) | gmail-api (HTTPS, reaproveita o OAuth do backup)
EMAIL_PROVIDER=sendgrid
SENDGRID_API_KEY=
SENDGRID_FROM_EMAIL=noreply@seudominio.com
# Opcionais do Gmail SMTP: GMAIL_SMTP_HOST, GMAIL_SMTP_PORT, GMAIL_SMTP_CONNECTION_TIMEOUT_MS, GMAIL_SMTP_TIMEOUT_MS
NOTIFICATION_SENDER_NAME=
ACCOUNTING_EMAIL=contabilidade@empresa.com
ACCOUNTING_WHATSAPP=5531999999999
OVERDUE_NOTIFICATION_EMAILS=email1@empresa.com
# Classificação automática de transações (opcional, com default): nomes separados por vírgula
TRANSACTION_CATEGORY_EMPLOYEE_NAMES=
TRANSACTION_CATEGORY_FAMILY_NAMES=

# ── Cloudflare R2 ──────────────────────────────
R2_ACCOUNT_ID=
R2_ENDPOINT=https://<account_id>.r2.cloudflarestorage.com
# Credenciais e bucket por ambiente: {LOCAL,HML,PROD}_R2_ACCESS_KEY_ID / _SECRET_ACCESS_KEY / _BUCKET_NAME

# ── Gemini (extração de notas por foto) ────────
GEMINI_API_KEY=
GEMINI_MODEL=gemini-flash-latest
GEMINI_TIMEOUT_MS=60000                 # a latência real do free tier varia de ~17s a ~30s
GEMINI_RETRY_MAX_TENTATIVAS=3           # retry com backoff exponencial em erro 503
GEMINI_RETRY_ESPERA_INICIAL_MS=2000

# ── Captura de notas: matching e consistência (opcionais, têm default em application.properties) ─
# NOTA_MATCHING_LIMIAR, NOTA_MATCHING_CLIENTE_LIMIAR, NOTA_MATCHING_CLIENTE_CONFIANCA_ALTA,
# NOTA_MATCHING_CLIENTE_PRODUTO_LIMIAR, NOTA_MATCHING_CLIENTE_PRODUTO_CONFIANCA_ALTA, NOTA_CONSISTENCIA_MARGEM

# ── Pareamento de dispositivo (captura de notas via celular) ─
DISPOSITIVO_PAREAMENTO_TTL_MINUTOS=5    # validade do código de 6 dígitos
DISPOSITIVO_INATIVIDADE_MAX_DIAS=90     # inatividade até revogar o device_token

# ── Administrador inicial (hml/prod) ───────────
# Só no primeiro boot, com a tabela de usuários vazia — ver a seção "Administrador inicial".
BOOTSTRAP_ADMIN_PASSWORD=
```

---

## 🚀 Instalação e execução

### Pré-requisitos

JDK 25 (o `maven-enforcer-plugin` falha o build fora dele), MySQL 9.7 e Docker em execução (MySQL local e testes de integração). O Maven é o do Wrapper (`./mvnw`, 3.10.3).
Versões, instalação e o fluxo de contribuição: [`CONTRIBUTING.md`](../../CONTRIBUTING.md) na raiz. Pipeline de CI/CD e deploy: [`Documentacao/ci-cd.md`](../../Documentacao/ci-cd.md).

### Passo a passo

```bash
# 1. Navegue até a pasta do backend
cd Codigo/Back

# 2. Crie o .env a partir do modelo e preencha (ver seção acima)
cp .env.example .env

# 3. Suba o MySQL local (imagem mysql:9.7.4.1, porta só em 127.0.0.1)
docker compose up -d mysql

# 4. Formate o código (recomendado antes de qualquer commit)
./scripts/format.sh        # ou scripts/format.bat no Windows

# 5. Suba a aplicação
./mvnw spring-boot:run
```

Com `docker compose --profile full up`, o backend também sobe em contêiner (perfil `local`, falando com o MySQL pelo nome do serviço).

O servidor sobe em `http://localhost:8080`. No perfil `local` o Hibernate ajusta o schema (`ddl-auto=update`) e o Flyway aplica as migrations; em `hml`/`prod` o schema só muda por migration. A documentação interativa da API fica disponível em `http://localhost:8080/swagger-ui.html`.

### Testes

```bash
./mvnw test                      # testes; os *MysqlIntegration* sobem MySQL 9.7 em Docker (Testcontainers)
./mvnw verify                    # o que o CI roda (compila, testes, JaCoCo)
./mvnw verify -Dtest.tz=UTC      # a mesma suíte no fuso do servidor (o CI roda America/Sao_Paulo e UTC)
```

A suíte inclui regras de arquitetura (ArchUnit), testes de schema (Flyway × entidades, banco vazio, `ddl-auto` por perfil), autenticação ponta a ponta e testes de integração contra servidores HTTP/HTTPS locais — nenhum teste fala com sistema externo real.

### Build e empacotamento

```bash
# Gerar o JAR
./mvnw clean package -DskipTests

# Build da imagem Docker (multi-stage: Temurin 25 JDK + Maven Wrapper no builder, Eclipse Temurin 25 JRE no runtime, base Ubuntu noble fixada por digest)
docker build -t hortifruti-backend .
```

### Observações importantes

- ⚠️ **MySQL** precisa estar acessível antes de iniciar a aplicação (`ddl-auto=validate` em `prod` e `hml` — o schema só muda por migration Flyway e a aplicação não sobe se uma entidade divergir do banco; só `local` usa `update`)
- ⚠️ **`LOCAL_JWT_SECRET` / `HML_JWT_SECRET` / `PROD_JWT_SECRET`** devem ter pelo menos 32 caracteres e ser diferentes entre ambientes
- ⚠️ **Certificados Sicoob/BB (`DOCUMENT_PFX` e `DOCUMENT_PEM`)** devem estar em Base64 — usados para autenticação mútua (mTLS) na emissão de boletos e na consulta de saldo/extrato do Banco do Brasil e do Sicoob
- ⚠️ **Swagger UI** e a documentação OpenAPI ficam desabilitados em produção (`springdoc.*.enabled=false`) — disponíveis apenas em `local`/`hml`
- 📁 Diretórios temporários (`temp/cert`, `temp/cert/bb_upload`, `temp/google`, `temp/notifications`) são criados automaticamente
- 🕐 **Timezone**: `America/Sao_Paulo` · **Formato de data**: `dd/MM/yyyy`

---

## 🌐 Deploy em nuvem

A aplicação é empacotada via **Docker multi-stage** (build com Maven + runtime em Eclipse Temurin 25 JRE, executando como usuário não-root) e publicada no **Railway**, que injeta a variável `PORT` dinamicamente.

```
Build (Maven Wrapper 3.10.3 + Temurin 25)
    │  ./mvnw clean package -DskipTests
    ▼
Runtime (Eclipse Temurin 25 JRE · usuário não-root)
    │  JAVA_OPTS=-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+UseG1GC
    │  SPRING_PROFILES_ACTIVE=prod
    ▼
java -Dserver.port=$PORT -jar app.jar     ← Railway injeta $PORT
```

| Item | Configuração |
|---|---|
| Imagem base (build) | `eclipse-temurin:25-jdk-noble`, fixada por digest (o Maven vem do Wrapper) |
| Imagem base (runtime) | `eclipse-temurin:25-jre-noble`, fixada por digest |
| Usuário | `appuser` (não-root, uid/gid 1000) |
| Diretórios voláteis | `/app/temp/{cert,cert/bb_upload,google,notifications}` |
| Variável injetada pela plataforma | `PORT` |
| Healthcheck | `GET /actuator/health` (`railway.json`, timeout de 100s) — público e sem detalhes |
| Pipeline | PR e push na `prod` rodam os CI do back e do front; merge verde na `prod` dispara o deploy (ver [`Documentacao/ci-cd.md`](../../Documentacao/ci-cd.md)) |

---

## 🎨 Padrão de código

O projeto usa **Google Java Format** via **Spotless**, com atalhos prontos:

```bash
./scripts/format.sh             # ou scripts/format.bat — formata o código (mvnw spotless:apply)
./mvnw spotless:check   # valida a formatação sem alterar arquivos
```

**Regras gerais:**
- Código em inglês
- Comentários, logs e mensagens de exceção em pt-BR
- DTOs e mapeamentos via MapStruct — entidades JPA não são expostas diretamente nos controllers

---

## 🔒 Regras de arquitetura

| Regra | Motivação |
|---|---|
| `spring.jpa.hibernate.ddl-auto` definido por perfil (`application-{local,hml,prod}.properties`) | Cada ambiente controla sua própria estratégia de schema — hoje `validate` em `prod` e `hml` (o schema só muda por migration Flyway) e `update` só em `local` |
| Migrations do Flyway (`resources/db/migration`, `V1`…`V40`) | Evolução do schema versionada e auditável; requer `spring-boot-starter-flyway` (o `flyway-core` puro não integra sozinho com `spring.flyway.*`). `baseline-on-migrate=true` (versão 11) serve a bancos antigos sem histórico e é **desligado em `prod`** |
| `device_token` de dispositivo pareado nunca trafega no corpo da resposta, só em cookie `httpOnly` | Mesma proteção contra XSS aplicada aos tokens de usuário; a authority `DEVICE_CAPTURE` não é um valor do enum `Role` — é resolvida por essa autenticação separada |
| `open-in-view=false` | Previne sessões Hibernate abertas durante a renderização da resposta (N+1 fora da camada de serviço) |
| Controllers nunca acessam `repository` diretamente | Toda regra de negócio passa pela camada `service` |
| Endpoints sensíveis exigem `@PreAuthorize("hasRole('MANAGER')")` | Controle de acesso por papel centralizado na camada de segurança |
| `SecurityFilter`/`JwtAuthenticationFilter` nunca são *bypassados* | Endpoints públicos são declarados explicitamente na configuração de segurança |
| Access e refresh token trafegam em cookies `httpOnly` | Reduz exposição a XSS em relação a manter o token em `localStorage` |
| Reuso de refresh token já revogado derruba todas as sessões do usuário | Detecção de possível vazamento/roubo de token (`RefreshTokenService`) |
| Lockout progressivo por conta e por IP no login, com mensagem de erro genérica | Mitiga brute-force e enumeration attack; toda tentativa é auditada em `LoginAuditLog` |
| Integração com Sicoob e Banco do Brasil via certificados `.pfx`/`.pem` compartilhados (mTLS) | Exigência das próprias instituições financeiras para boletos, saldo e extratos |
| Chamada a sistema externo nunca roda dentro de transação de banco, e a intenção é registrada antes (`ExternalOperation`/`IdempotentOperation`) | Evita transação presa em I/O e emissão duplicada quando o desfecho é incerto; conciliação posterior só consulta, nunca reenvia |
| Operações de notificação e backup executam via `@Async` | Evita bloquear a thread da requisição HTTP em chamadas a serviços externos |
| Variáveis sensíveis somente via `.env` / variáveis de ambiente | Nunca *hardcoded* — chaves, tokens e certificados nunca expostos no código |

---

## 📦 Tecnologias e dependências

| Categoria | Tecnologia | Versão |
|---|---|---|
| Linguagem | Java | 25 |
| Framework | Spring Boot (Web, WebSocket, Validation, Security, Data JPA, Actuator) | 4.2.1 |
| Banco relacional | MySQL + HikariCP | 9.7 |
| Segurança JWT | java-jwt (Auth0) | 4.6.2 |
| Documentação | Springdoc OpenAPI (Swagger UI) | 3.3.1 |
| Mapeamento DTO | MapStruct + Lombok | 1.7.0 / 1.18.48 |
| Variáveis de ambiente | `spring.config.import=optional:file:.env[.properties]` (nativo do Spring Boot) | — |
| Migrations de schema | Flyway (spring-boot-starter-flyway + flyway-mysql) | gerenciada pelo Boot |
| Extração de notas por foto | Google Gemini (REST, `gemini-flash-latest`) | — |
| Rate limiting | Bucket4J (`bucket4j-core`, em memória) | 8.10.1 |
| PDF | Apache PDFBox | 3.0.8 |
| Planilhas | Apache POI OOXML | 6.0.1 |
| Compressão | `java.util.zip` (JDK) | — |
| Metadados de imagem | metadata-extractor | 2.22.0 |
| HTTP Client | Spring `RestClient` sobre Apache HttpComponents Client5 (+ httpcore5 5.5.1 fixado, ver `pom.xml`) | 5.7 |
| CSV | Apache Commons CSV | 1.14.1 |
| Google APIs (Drive/OAuth/Maps/Gmail) | google-api-client / google-api-services-drive / google-api-services-gmail (Guava fixado em 33.8.0-jre, ver `pom.xml`) | 2.9.4 / v3-rev20261211-2.9.4 / v1-rev20261201-2.9.4 |
| Storage (S3-compatible) | AWS SDK for Java (S3) — usado com Cloudflare R2 (checksums em `WHEN_REQUIRED`, ver `config/storage/README.md`) | 2.61.9 |
| E-mail | SendGrid Java · Spring Boot Starter Mail (Gmail SMTP) · Gmail API | 4.10.0 / — / — |
| WhatsApp | Ultramsg (REST) | — |
| NF-e | Focus NFe (REST) | — |
| Boletos | Sicoob (REST + mTLS) | — |
| Extratos bancários | Banco do Brasil — API Extratos e Sicoob — API Conta Corrente (REST + mTLS) | — |
| Clima | OpenWeather (REST) | — |
| Mapas | Google Places (autocomplete) e OSRM (rota) | — |
| Cartão | Cielo (CSV exportado do portal) | — |
| JSON | Jackson | — |
| Formatação | Spotless + Google Java Format | 3.12.0 / 1.36.1 |
| Testes | JUnit 5 · ArchUnit · Testcontainers (MySQL 9.7.4.1) | gerenciada pelo Boot |
| SAST | Semgrep e SpotBugs + FindSecBugs (perfil `sast`) | — |
| Cobertura de testes | JaCoCo (só relatório, sem limite mínimo) | 0.8.16 |
| Build | Maven (+ Maven Enforcer 3.8.0: JDK 25 e dependências proibidas) | 3.9+ |
| Containers | Docker (multi-stage) | — |
| Deploy | Railway | — |

---

<div align="center">
  <img width="70%" alt="pucminas" src="../../Documentacao/images/banner-institucional.svg"/>
</div>
<p align="center">Fonte do banner: <a href="https://github.com/joaopauloaramuni">João Paulo Carneiro Aramuni</a></p>

---
