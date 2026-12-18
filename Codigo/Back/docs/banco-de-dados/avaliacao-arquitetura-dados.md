# Avaliação independente da arquitetura de dados — Hortifruti SL

Data da análise: 15/12/2026 · Branch `marcosffp/sandtiger` · Análise somente leitura.

> **Atualização (15/12/2026):** já foram corrigidos no código: backup como cópia, XML fiscal preservado no cancelamento, exclusão de compra agrupada recusada, vínculo atômico compra→agrupamento, cliente só inativado (V26) e cancelamento lógico de agrupamento com documento. As recomendações abaixo sobre esses pontos descrevem o estado auditado; o que falta está em `plano-correcao-n01-n02-n04.md`.

---

## 1. Resumo executivo

**Veredito.** O modelo atual é adequado como *base de um sistema de gestão de um único estabelecimento* e não precisa sZddl-auto=update` nos três perfis, inclusive prod) e Flyway (`baseline-version=11`) escrevem juntos. As migrations precisam de guardas `INFORMATION_SCHEMA` porque, num banco novo, as tabelas ainda não existem quando o Flyway roda. Esse mecanismo já causou um incidente de engenharia visível: V9, V12, V13 e V14 não surtiram efeito até V15 descobrir que a coluna era `ENUM` nativo.
2. **O domínio financeiro-fiscal está modelado por flags e `Long` soltos, não por entidades.** `CombinedScore` acumula quatro papéis (fatura, título a receber, vínculo com boleto, vínculo com NF). Não existe o conceito de **pagamento**: não há data de pagamento, valor pago, meio, nem ligação entre uma `Transaction` bancária e o título que ela liquidou. Esse é o maior limitador para os módulos que o próprio escopo antevê (conciliação, recebíveis, outros bancos, cartão).
3. **A integridade é garantida pelo código Java.** Das relações de negócio relevantes, só `purchases→clients`, `invoice_products→purchases`, `grouped_product→combined_scores` e `transactions→statements` têm FK. Todo o restante é `BIGINT` solto, por convenção declarada em V16.

**O que eu NÃO recomendo** (divergências em relação às análises anteriores estão marcadas com ⚑ na seção 13): DDD completo, CQRS, particionamento, réplica de leitura, banco NoSQL complementar, nem herança JPA generalizada. Nenhuma evidência de volume ou de gargalo medido justifica isso.

**Três correções que valem fazer antes de qualquer refatoração estrutural:**

- Criar o vínculo compra→agrupamento de forma atômica (um `UPDATE … WHERE combined_score_id IS NULL` com checagem de linhas afetadas), eliminando a corrida de criação sem precisar de `@Version` nem de bloqueio de linhas.
- Impedir a exclusão do XML de uma NF *cancelada* (hoje o hard delete de agrupamento o apaga).
- Parar de segurar `SELECT … FOR UPDATE` durante chamadas HTTP externas.

### 1.5 Verificação no banco de produção (15/12/2026, somente leitura)

Depois da primeira versão deste documento, o banco de produção foi consultado (MySQL 9.7.4, sessão `READ ONLY`, apenas metadados e contagens agregadas; nenhum dado de cliente foi lido). **Duas correções de premissa:**

1. **O código analisado estava defasado em relação à produção.** O Flyway de produção está na **V25** (V11 baseline, V12–V25 aplicadas com sucesso), mas o branch analisado só tem migrations até a V18. As V19–V25 existem em branches de feature (`marcosffp/cielo-import-batch`, `fix/annulment-migration-v25`) e criam: logs de troca de cliente (`combined_score_client_change_log`, `purchase_client_change_log`), recálculo de agrupamento (`period_start/period_end` + `combined_score_recalculation_log`), **módulo Cielo** (7 tabelas) e **anulação de NF** (`fiscal_note_annulment`). Tudo o que está nas seções 3 a 13 sobre *código* vale para o branch analisado; tudo o que está abaixo sobre *esquema e dados* vale para produção.
2. **O módulo de cartão (Cielo) já existe**, o que muda a seção 9.2 (ver lá).

**Resultados que confirmam ou refutam hipóteses** (volumes: `combined_scores` 505, `purchases` 871, `grouped_product` 4.563, `invoice_products` 5.224, `transactions` 10.620, `cielo_venda` 2.188, `clients` 22 — ordem de grandeza pequena):

| Hipótese | Resultado em produção | Efeito na avaliação |
| --- | --- | --- |
| **H1** enums nativos | **Confirmado.** `combined_scores.status`, `billet_files.status`, `fiscal_note_xml_storage.status`, `statements.bank/origin`, `users.role`, `capturas_nota_pendentes.status` etc. são `ENUM(...)`. A lista de `combined_scores.status` já inclui os 5 valores (alguém a ajustou), então hoje funciona; o risco é no *próximo* valor novo. | F-01 sobe de risco para problema comprovado |
| **H2** órfãos | **12 `combined_scores` apontam para cliente inexistente** (clientes 1–32, só 22 existem; 8 PAGO, 1 PAGO com NF); **6 `combined_score_photo_files` ACTIVE sem agrupamento**; **19 linhas de `fiscal_note_xml_storage` ACTIVE sem agrupamento** (jul–dez/2026). Sem órfãos em `billet_files`, preços, mapeamento, tokens. | F-06 é problema comprovado, com impacto em histórico já PAGO |
| **H3** duplicatas | `invoice_ref`: 0; `our_number`: 0; **`your_number`: 13 valores duplicados (até 16 agrupamentos com o mesmo número)**, majoritariamente PAGO; **1 documento de cliente duplicado** (após remover máscara) | `UNIQUE` em `invoice_ref`/`our_number` é seguro agora; `your_number` não |
| **H5** tabelas sem entidade | **`chat_session` existe, vazia** (0 linhas, 2 enums nativos). `oauth_credential_entries` também vazia (verificar se ainda é usada pelo código de produção). | Confirmado: resíduo de `ddl-auto=update` |
| **H8** índices | **`combined_scores` não tem nenhum índice além da PK, nem FK.** `transactions` só tem PK, `hash` único e FK; sem índice por data ou categoria. `fiscal_note_xml_storage` tem `ref` UNIQUE **e** `idx_ref` (redundante). `users` tem **dois índices únicos em `username`** (`uk_users_username` e outro gerado). | F-13 confirmado |
| Flags × status | **10 agrupamentos `CANCELADO` ainda com `has_billet=1` e `has_invoice=1`**; 8 `CANCELADO_BOLETO` com `has_invoice=1` mas sem boleto, etc. | F-08 passa a ter evidência de divergência real |
| NF cancelada sem XML (F-03) | Dos 31 agrupamentos `CANCELADO` com `invoice_ref`, **14 não têm linha em `fiscal_note_xml_storage`**; dos 2 `CANCELADO_NOTA_FISCAL`, **2 não têm**. | **Indício, não prova**: o hard delete remove o agrupamento junto, então estes não foram hard-deleted. Podem nunca ter tido XML (emissões antigas) ou ter sido apagados por outro caminho. Investigar origem. |
| Legado binário (F-14) | **19 de 21 `statements` ainda em `LONGBLOB`** (sem `object_key`); **71 de 218 NF** ainda com `xml_content` no banco | O "fallback" é a maioria dos extratos, não exceção |
| Rastreabilidade compra→agrupamento | **369 de 505 agrupamentos (73%) não têm nenhuma compra vinculada** (todos têm `grouped_product`); 364 foram criados em 12/08/2026 (data em que `created_at` passou a existir) | Duas explicações possíveis, não distinguíveis aqui: agrupamentos anteriores ao vínculo `purchases.combined_score_id`, ou compras já purgadas pelo backup. Em ambos os casos, **só 27% do histórico permite voltar do agrupamento às compras**. |
| Integridade de totais | `combined_scores.total_value` = soma de `grouped_product` em **todos** (0 divergências); `purchases.total` = soma dos itens em todos; 1 item com `total_value ≠ price×quantity` | O modelo de valores derivados está **sendo mantido corretamente**: F-18 rebaixado |
| `purchase_date` | **871 de 871 têm hora ≠ 00:00** | Responde à pergunta 6: a hora é usada; **manter `DATETIME`** (recomendação de `DATE` na seção 8 retirada) |
| Dinheiro | `cielo_*` guarda valores em **centavos `BIGINT`** (`valor_bruto_cent`); o resto em `DECIMAL(15,2)` | Duas representações de dinheiro no mesmo banco (nova seção 8) |
| Permissões | O acesso usado na consulta tinha privilégios administrativos amplos | A aplicação provavelmente usa conta com privilégios amplos (H7): ver F-21 |

**Pontos positivos novos em produção:** as tabelas V19–V25 seguem o padrão bom de V17: `UNIQUE` com nome (`uk_cielo_venda`, `uk_fiscal_note_annulment_active`), **FKs reais** nas tabelas Cielo, `VARCHAR` em vez de `ENUM`, e um *slot* de unicidade (`active_slot`) para permitir só uma anulação ativa por NF. A equipe já está convergindo para o padrão que este documento recomenda; falta só aplicá-lo ao núcleo antigo.

---

## 2. Escopo e metodologia

### 2.1 O que foi examinado (fonte principal)

| Área | Arquivos |
| --- | --- |
| Entidades | 30 classes em `model/**` (leitura integral das financeiras/faturamento/preços; por trechos das de segurança) |
| Migrations | V1–V18 em `db/migration` (leitura de V1, V3, V5–V7, V15–V17; demais por assunto) |
| Configuração | `application*.properties` (JPA, Flyway, Hikari), `pom.xml` |
| Repositórios | `CombinedScoreRepository` (integral), `PurchaseRepository`, `TransactionRepository` (por trechos), lista dos 25 repositórios |
| Serviços | `CombinedScoreService.createCombinedScore`, `CombinedScoreHardDeleteService`, `PurchaseService.deletePurchaseById`/`deleteAllByCreatedAtBetween`, `ClientService.deleteClient`/`getAllClients`, `EntityCleanupService`, `BackupService`, `IssueInvoice` (trecho), `BilletService` (trecho) |
| Testes | `src/test` (10 classes) |
| Diagramas | `Artefatos/Modelagem/*.svg` |

### 2.2 Fundamentos didáticos (referência complementar)

Repositório `Projetos-PUCMINAS/2-Periodo/BancoDados`: unidades 1 (SGBD), 2 (MER e MER estendido), 3 (modelo relacional, integridade referencial, projeto lógico), 4 (normalização 1FN–BCNF), 5 (DDL, índices/visões, DML, junções, agrupamento, subconsultas) e 6 (segurança/DCL). Li os resumos `.md` de cada unidade; **não li os PDFs** das aulas.

### 2.3 Independência

Os dois documentos anteriores foram lidos como contexto. Cada afirmação usada aqui foi refeita no código; onde discordo ou refino, isso é dito. Nenhuma conclusão foi aceita por constar neles.

### 2.4 Limitações (importante)

- **O banco de produção foi consultado só depois da primeira versão** (seção 1.5), em modo leitura e apenas metadados/contagens. As seções 3–13 foram escritas a partir do código e das migrations do branch analisado (até V18); onde a produção confirmou ou refutou algo, isso está na 1.5. **Homologação não foi consultada.**
- **Há contagens de linhas, mas não há dados de desempenho** (tempo de consulta, `EXPLAIN`, uso do pool). Nenhuma afirmação de lentidão é medida.
- **Código e produção divergem:** o branch analisado não contém as V19–V25 (Cielo, anulação de NF, logs de troca de cliente, recálculo). Esses módulos foram vistos só pelo esquema real e pelo SQL das migrations, não pelo código Java.
- Não li integralmente: geradores de PDF/Excel, `service/climate`, `service/googleauth`, `TransactionSpecifications`, integrações com e-mail/WhatsApp, `config/**`.
- Os PDFs didáticos não foram lidos.

### 2.5 Classificação usada

**[P]** Problema comprovado · **[R]** Risco arquitetural · **[O]** Oportunidade · **[H]** Hipótese (depende do banco real).

---

## 3. Caracterização da arquitetura atual

**Stack:** Spring Boot 4.1.0, Hibernate 7, MySQL (driver `mysql-connector-j`), Flyway via `spring-boot-starter-flyway`, Hikari (pool máx. 10), `open-in-view=false`. Arquivos grandes no Cloudflare R2 (o banco guarda `object_key`).

**Topologia:** monólito, um banco, um único estabelecimento (sem coluna de tenant em nenhuma tabela).

**Como o esquema nasce:**

```mermaid
flowchart LR
  E[Entidades JPA] -->|ddl-auto=update<br/>local, hml, prod| DB[(MySQL)]
  M[Flyway V1..V18<br/>baseline-version=11] -->|roda ANTES do Hibernate| DB
  M -. guarda INFORMATION_SCHEMA .-> G{tabela existe?}
  G -- não --> N[no-op; Hibernate cria depois]
  G -- sim --> A[aplica ALTER/UPDATE]
```

Só `fiscal_note_xml_storage`, `billet_files`, `product_box_weight_history`, `tabelas_preco_cliente`, `tabela_preco_cliente_itens` e `cliente_produto_mapeamento` nascem de DDL versionado. As demais dependem do Hibernate.

**Modelo atual (como o código o descreve):** `||--o{` com FK real; `..` sem FK (apenas `BIGINT`).

```mermaid
erDiagram
  CLIENTS ||--o{ PURCHASES : "FK client_id"
  PURCHASES ||--|{ INVOICE_PRODUCTS : "FK purchase_id"
  CLIENTS }o..o{ COMBINED_SCORES : "client_id sem FK"
  PURCHASES }o..o| COMBINED_SCORES : "combined_score_id sem FK"
  COMBINED_SCORES ||--|{ GROUPED_PRODUCT : "FK combined_score_id"
  COMBINED_SCORES ||..o{ BILLET_FILES : "sem FK"
  COMBINED_SCORES ||..o{ COMBINED_SCORE_PHOTO_FILES : "sem FK"
  COMBINED_SCORES }o..o| FISCAL_NOTE_XML_STORAGE : "invoice_ref (texto) = ref"
  STATEMENTS ||--o{ TRANSACTIONS : "FK statement_id"
  CLIENTS ||..o{ TABELAS_PRECO_CLIENTE : "sem FK"
  TABELAS_PRECO_CLIENTE ||..o{ TABELA_PRECO_CLIENTE_ITENS : "sem FK"
  FISCAL_PRODUCTS ||..o{ TABELA_PRECO_CLIENTE_ITENS : "sem FK"
  CLIENTS ||..o{ CLIENTE_PRODUTO_MAPEAMENTO : "sem FK"
  FISCAL_PRODUCTS ||..o{ CLIENTE_PRODUTO_MAPEAMENTO : "sem FK"
  FISCAL_PRODUCTS ||..o{ PRODUCT_BOX_WEIGHT_HISTORY : "sem FK"
  USERS ||..o{ REFRESH_TOKENS : "sem FK"
  USERS ||..o{ DISPOSITIVOS_VINCULADOS : "sem FK"
  USERS ||..o{ CAPTURAS_NOTA_PENDENTES : "sem FK"
```

**Estado do ciclo de vida do agrupamento:** `status` ∈ {PENDENTE, PAGO, CANCELADO, CANCELADO_BOLETO, CANCELADO_NOTA_FISCAL} + `has_billet` + `has_invoice` + três textos (`our_number`, `your_number`, `invoice_ref`). Os valores válidos do conjunto são reduzidos por código, não pelo banco.

---

## 4. Fundamentos didáticos aplicados à avaliação

Usei a teoria como lente, não como checklist. O que cada unidade rendeu aqui:

| Conceito (unidade) | Onde ilumina o projeto |
| --- | --- |
| **Integridade referencial; "reações do banco" (3.2)**: FK deve referenciar PK válida ou ser nula; exclusão pode restringir ou anular | Só 4 relações têm FK. As demais dependem do código para impedir órfãos. É a lacuna estrutural mais direta em relação ao conteúdo. |
| **Entidade fraca (2.2, 3.3)**: PK composta pela chave da forte + parcial | `invoice_products`, `grouped_product`, `tabela_preco_cliente_itens`, `transactions` são entidades fracas; as duas primeiras e a última têm FK. `tabela_preco_cliente_itens` e os arquivos (`billet_files`, `combined_score_photo_files`) não têm, apesar de dependerem existencialmente do pai. |
| **Atributo derivado (2.1)** | `combined_scores.total_value`, `purchases.total`, `grouped_product.total_value`, `clients.last_purchase_date`, `has_billet`/`has_invoice`. |
| **Atributo composto e multivalorado (2.1; 1FN em 4)** | `clients.address` (composto em texto livre); `products.peak_sales_months`/`low_sales_months` (multivalorado em coluna). |
| **Generalização/especialização, 3 formas de mapeamento (2.2, 3.3)** | Cliente PF/PJ (tabela única, correto); Boleto/NF como "documento do agrupamento" (hoje 3 tabelas irmãs sem supertipo). |
| **N:N → tabela associativa (3.3)** | `cliente_produto_mapeamento` é exatamente isso, com atributos próprios (`confirmado_em`, `confirmado_por`). Bem modelada, mas sem FKs. |
| **Relacionamento ternário (2.2)** | `tabela_preco_cliente_itens` relaciona tabela de preços × produto do cliente × produto fiscal; mantido como entidade fraca: decisão adequada. |
| **3FN (4)**: dependência transitiva | `fiscal_note_xml_storage.client_name`/`total_value` dependem do agrupamento, não da chave da NF. |
| **Domínio e integridade de domínio (3.2)** | Enums como `VARCHAR`/`ENUM` sem `CHECK`; datas de negócio como `DATETIME`. |
| **Índices: quando criar, custo em DML (5.1)** | Falta de índices em `combined_scores` para os filtros mais usados; ao mesmo tempo, índice redundante `idx_ref` ao lado de `UNIQUE ref` em V1. |
| **Visões (5.1)** | Úteis para relatórios (fechamento por cliente), sem mudar o esquema. |
| **Segurança/DCL (6)** | O material cobre `GRANT`/`REVOKE`/roles. A aplicação provavelmente usa uma única conta com todos os privilégios (não verifiquei; é hipótese, seção 13). |

---

## 5. Diagnóstico independente da modelagem

### 5.1 O que está bem e deve ser preservado

1. **Instantâneos fiscais (`grouped_product`, `invoice_products`).** Guardam `code`, `name`, `price` copiados do catálogo. Pela teoria seria "redundância"; na prática, é **desnormalização justificada**: o que foi faturado não pode mudar quando o catálogo muda. Não normalizar.
2. **Compra → itens com FK e `orphanRemoval`.** Composição correta.
3. **`transactions.hash` único.** Idempotência de importação de extrato garantida pelo banco, não só pelo código.
4. **Reconciliação por identificador próprio** (`ref` da NF, `seuNumero` do boleto) após timeout: robustez contra duplicidade em integrações externas.
5. **`tabelas_preco_cliente` (V17).** É a parte mais bem projetada do esquema: `UNIQUE (cliente_id, competência, versão)`, índice de vigência, `NULL` com semântica documentada ("não cotado ≠ 0"), histórico por versão. Serve de **modelo para o restante**, exceto pela ausência de FK.
6. **`cliente_produto_mapeamento`.** `UNIQUE (cliente_id, codigo_produto_cliente)`: memória persistente de de/para bem escolhida (chave = código estável do cliente, não o nome).
7. **Arquivos grandes fora do banco.** Decisão correta para MySQL.
8. **`open-in-view=false`** e consultas agregadas dedicadas (`sumTotalGroupedByClientId`): removem o N+1 que mais custaria.

### 5.2 Leitura conceitual do domínio

O negócio real é: **vender hortifruti a clientes, agrupar compras de um período, faturar (NF e/ou boleto), receber, conciliar com o banco, e emitir relatórios fiscais/financeiros.** O modelo tem entidades para vender e faturar, e para importar extratos. **Não tem entidade para "receber"** e nem para ligar o extrato ao faturamento. Hoje isso é inferido por status (`PAGO`) e pelo `SicoobOpenBilletReconciler`.

```mermaid
flowchart LR
  V[Vender<br/>purchases] --> A[Agrupar<br/>combined_scores] --> F[Faturar<br/>NF + boleto]
  F --> R[Receber<br/>??? só um status]
  R --> C[Conciliar<br/>transactions]
  style R stroke-dasharray: 5 5
  style C stroke-dasharray: 5 5
```

As caixas tracejadas são conceitos que existem no negócio, mas não como entidades ligadas ao restante.

---

## 6. Análise de entidades, atributos e relacionamentos

### 6.1 Relacionamentos: decisão por relação

Cardinalidade (C) e participação (P): `1`/`N` e obrigatória (●) ou opcional (○). "Situação" = o que existe hoje.

| # | Relação | C / P | Situação | Recomendação | Classe |
| --- | --- | --- | --- | --- | --- |
| R1 | `purchases → clients` | N:1 ● | FK real, `@ManyToOne` | Manter | — |
| R2 | `invoice_products → purchases` | N:1 ● | FK real, composição | Manter | — |
| R3 | `grouped_product → combined_scores` | N:1 ● | FK real, composição | Manter | — |
| R4 | `transactions → statements` | N:1 ● | FK real, composição | Manter | — |
| R5 | `combined_scores → clients` | N:1 ● | `BIGINT`, sem FK | FK `RESTRICT` | [P] (o código trata "Cliente não encontrado") |
| R6 | `purchases → combined_scores` | N:1 ○ | `BIGINT`, sem FK | FK `SET NULL`?: ver 6.2 | [R] |
| R7 | `billet_files`, `combined_score_photo_files → combined_scores` | N:1 ● | `BIGINT` + índice | FK `RESTRICT` | [R] |
| R8 | `fiscal_note_xml_storage ↔ combined_scores` | N:1 ● (hoje 1:1 por texto) | liga por `ref`/`invoice_ref` (string) | Coluna `combined_score_id` + FK | [R] |
| R9 | `tabelas_preco_cliente → clients` | N:1 ● | `BIGINT`, sem FK | FK `RESTRICT` | [R] |
| R10 | `tabela_preco_cliente_itens → tabelas_preco_cliente` | N:1 ● (entidade fraca) | `BIGINT`, sem FK | FK `CASCADE` (composição) | [R] |
| R11 | `…itens → fiscal_products` | N:1 ○ | `BIGINT`, sem FK | FK `SET NULL` | [R] |
| R12 | `cliente_produto_mapeamento → clients, fiscal_products` | N:1 ● ×2 | sem FK | FK `RESTRICT` ×2 | [R] |
| R13 | `product_box_weight_history → fiscal_products` | N:1 ● | sem FK (V16 declara por convenção) | FK `CASCADE` ou `RESTRICT` (histórico) | [O] |
| R14 | `refresh_tokens`, `dispositivos_vinculados → users` | N:1 ● | sem FK | FK `CASCADE` (credencial sem dono não tem uso) | [O] |
| R15 | `capturas_nota_pendentes → users`, `→ dispositivos` | N:1 ●/○ | sem FK | FK `RESTRICT` / `SET NULL` | [O] |
| R16 | `importado_por`, `confirmado_por` → `users` | N:1 ○ | `BIGINT` | FK `SET NULL` | [O] |
| R17 | `login_audit_logs` → `users` | — | `username` texto | **Não criar FK**: log deve sobreviver ao usuário | decisão correta |

**Observação sobre R1 e a exclusão de cliente (verificado).** `ClientService.deleteClient` chama `deleteById`. Como `purchases.client_id` tem FK real, a exclusão de cliente com compras falha no banco (violação de FK) e a mensagem do erro vem do driver, sem tratamento de domínio. Já os agrupamentos avulsos (boleto sem compras) não bloqueiam a exclusão, porque R5 não tem FK: o cliente some e o agrupamento fica órfão. É a evidência concreta de que R5 é problema, não só convenção.

**Observação sobre R17 e logs.** A decisão de não ter FK em log append-only é correta. Mas `refresh_tokens` não é log: é credencial.

### 6.2 Decisão que depende do negócio: compra × agrupamento (R6)

Hoje: `purchases.combined_score_id` nulo = livre; não nulo = pertence a agrupamento ativo. Quando o agrupamento é excluído, `clearCombinedScoreId` zera o campo. Isso modela **"no máximo um agrupamento ativo por compra"** com uma coluna. É simples e adequado **se a regra for essa**.

Se o negócio quiser manter histórico de a qual agrupamento uma compra já pertenceu (reagrupamento após cancelamento), a coluna perde a informação. Nesse caso a representação certa é uma **tabela associativa** `combined_score_purchases (combined_score_id, purchase_id, vinculado_em, desvinculado_em)`. Não recomendo antecipar: manter a coluna e perguntar ao negócio (seção 17).

### 6.3 Entidades candidatas a existir

| Conceito | Hoje | Avaliação | Quando criar |
| --- | --- | --- | --- |
| **Pagamento/Liquidação** | `status = PAGO` + `confirmed_at` (que é a data de *agrupamento*, não de pagamento) | **Ausente.** Sem data de pagamento, valor pago, meio, origem (Sicoob, manual, extrato). | Quando houver pagamento parcial, meio além de boleto/manual, ou conciliação automática. Ver 9.2 |
| **Documento de cobrança (boleto)** | `our_number`, `your_number`, `has_billet` em `combined_scores` + `billet_files` (só o PDF) | Dados do boleto estão no agrupamento. Um agrupamento só comporta um boleto "ativo"; boletos antigos/cancelados somem. | Ao precisar de histórico de reemissão (R8 e 9.1) |
| **Documento fiscal (NF)** | `invoice_ref`, `has_invoice` + `fiscal_note_xml_storage` | Tentativas rejeitadas se perdem (`clearInvoiceAfterRejection` apaga `invoice_ref`). | Idem |
| **Histórico de status** | Nenhum | Para fiscal/financeiro, trilha imutável é desejável. | Roadmap etapa B |
| **Tipo de documento de cliente (PF/PJ)** | `document` string + `state_indicator` | Generalização mapeada em tabela única: aceitável. | Só se surgirem atributos exclusivos |

### 6.4 Entidades a simplificar ou separar

- **`CombinedScore` mistura quatro papéis** (cabeçalho de fatura, título a receber, vínculo com boleto, vínculo com NF). Não é um problema *por si*: é uma entidade pequena e funciona. Torna-se problema quando um dos papéis precisa evoluir (por exemplo, pagamento parcial) sem mexer nos outros.
- **`products` (clima)** é um domínio à parte, com nome genérico que colide com `fiscal_products`. Renomear para `climate_products` é barato (já tocado por migrations futuras).
- **`freight_config`** é uma linha de configuração. Se for singleton, o modelo deve impedir mais de uma linha (ou usar a entidade como propriedade de aplicação).

---

## 7. Avaliação de normalização e integridade

### 7.1 Normalização (com o veredito prático)

| Forma | Achado | Veredito |
| --- | --- | --- |
| **1FN** | `products.peak_sales_months`/`low_sales_months`: lista em uma coluna via conversor. | Violação formal. **Aceitável**: dado de referência, pequeno, nunca consultado por mês. Corrigir só se virar filtro ("produtos com pico em março"). |
| **1FN** | `clients.address`: atributo composto em texto livre; existe `ClientAddressParser` para reinterpretá-lo. | Violação *funcional*: o código precisa reparsear. **Oportunidade** média: relevante se houver cálculo de frete por endereço (já há `service/freight`) ou emissão de NF que exige município/UF. |
| **2FN** | Todas as tabelas têm PK simples (`id`). | 2FN trivialmente satisfeita. As chaves naturais compostas aparecem como `UNIQUE` (corretas). |
| **3FN** | `fiscal_note_xml_storage.client_name`, `total_value`: determinados pelo agrupamento. | Redundância. **Justificável como instantâneo fiscal** (nome e valor *na emissão*), desde que seja assumido como tal e que `combined_score_id` exista para a ligação. Hoje a ligação é por texto. |
| **3FN / derivados** | `combined_scores.total_value` (soma dos itens), `grouped_product.total_value` (`price×qty`), `purchases.total`, `clients.last_purchase_date`. | Atributos derivados armazenados. **Aceitáveis** porque as linhas fiscais são imutáveis depois de emitidas; **arriscados** onde são mutáveis (`purchases.total`, `last_purchase_date`). |
| **BCNF** | Nenhuma tabela apresentou determinante que não seja chave candidata, exceto os casos acima. | Sem achados adicionais. |

**Conclusão sobre normalização:** o modelo está majoritariamente em 3FN. Os desvios são, em sua maioria, **decisões defensáveis** (snapshots fiscais). Não recomendo uma rodada de normalização. O problema de integridade não é de forma normal; é de **ausência de restrições** (seção 6).

### 7.2 Integridade que o banco não garante hoje

| Regra de negócio | Quem garante hoje | Classe | Proteção possível |
| --- | --- | --- | --- |
| Compra em no máximo um agrupamento | Código: checa `combinedScoreId == null`, depois grava; **sem trava e sem `@Version`** (busca por `@Version`/`@Lock` nas entidades: nenhuma ocorrência) | [R] | `UPDATE … WHERE combined_score_id IS NULL` atômico (ver 13, F-02) |
| Compra agrupada não pode ser excluída | **Ninguém**: `deletePurchaseById` apenas busca e apaga | [P] | Checagem no serviço; FK `RESTRICT` quando R6 tiver FK |
| Agrupamento não existe sem cliente | Ninguém (R5) | [P] | FK |
| `invoice_ref` e `our_number` únicos | Ninguém; o repositório retorna `List` e `Optional` conforme o caso | [R] | `UNIQUE` após limpeza |
| Status ∈ domínio | Enum Java (+ `ENUM`/`VARCHAR` sem `CHECK`) | [O] | `CHECK` (MySQL 8.0.16+) ou `VARCHAR` + teste |
| `has_billet` consistente com `status` | Ninguém: `updateStatus(id, status)` altera só o status | [R] | Eliminar as flags (derivar) ou `CHECK` |
| `vigencia_inicio ≤ vigencia_fim` | Código | [O] | `CHECK` |
| `due_date ≥ confirmed_at` | Código | [O] | `CHECK` |
| `total > 0` em compra | Código (`PurchaseService:122`) | [O] | `CHECK (total > 0)` |

**Sobre exclusão física e documentos fiscais (verificado, e mais estreito do que dito antes).** `hardDeleteLocally` **recusa** agrupamentos com `status = PAGO` ou com `hasInvoice`/`hasBillet` ativos. Portanto o hard delete *não apaga NF ativa*. O problema real é outro: ao **cancelar** uma NF, o código faz `hasInvoice = false` **mas preserva `invoiceRef`**; um agrupamento cancelado pode então ser excluído, e `deleteFiscalNoteXml(invoiceRef)` apaga a linha de `fiscal_note_xml_storage` **e os objetos XML/DANFE no R2**. Resultado: o XML de uma **NF cancelada** é destruído. Documentos fiscais cancelados também precisam ser guardados (a obrigação de guarda alcança o XML do evento de cancelamento; confirmar prazo exato com a contabilidade, não verifiquei a legislação aplicável). Classe **[P]**, severidade alta, correção barata.

**Sobre o backup que apaga.** `BackupService.performBackupForPeriod` gera CSV, envia e então chama `cleanupEntitiesForPeriod`, que executa `deleteAll` em `invoice_products`, `purchases`, `transactions` e `statements` filtrando **só por `created_at`**, sem excluir compras com `combined_score_id` não nulo. O período é informado pelo operador (não há agendamento). Como `grouped_product` é instantâneo, o valor faturado sobrevive, mas a rastreabilidade compra→agrupamento e as fotos de comprovante por agrupamento se perdem. **[R]**: depende do operador escolher período que inclua compras agrupadas.

---

## 8. Avaliação dos tipos de dados

| Tema | Observado | Classe | Avaliação |
| --- | --- | --- | --- |
| **Dinheiro** | `DECIMAL(15,2)` em totais; `(10,4)` em preço/quantidade; `(12,4)` em `grouped_product.total_value` e em `freight_config` | [O] | `DECIMAL` é o tipo certo. A inconsistência de escala é a questão: o total do item tem 4 casas e o do cabeçalho, 2. A soma de totais de 4 casas arredondada para 2 pode diferir da soma dos totais arredondados. Definir **uma** regra (onde arredonda) e documentá-la. |
| **Quantidade** | `(10,4)` | — | Adequado para kg; para caixas/unidades é mais do que precisa, sem custo relevante. |
| **Datas de negócio** | `purchases.purchase_date` é `DATETIME(6)` | — | **Verificado em produção: 871 de 871 compras têm hora diferente de 00:00.** A hora é dado real; manter `DATETIME`. (A sugestão anterior de `DATE` foi retirada.) |
| **Dinheiro: duas representações** | `cielo_venda`/`cielo_recebimento` usam **centavos em `BIGINT`** (`valor_bruto_cent`, `taxa_cent`); o restante usa `DECIMAL(15,2)` | [O] | Ambas são válidas, mas conviver exige conversão em toda conciliação Cielo × extrato/agrupamento. Escolher uma convenção para o que ainda vai ser criado; **não** converter o que já existe. `DECIMAL` é a convenção do núcleo e do MySQL para valores exatos; centavos inteiros também são exatos. O risco real é o erro de ×100 na fronteira. |
| **Instantes** | Tudo `DATETIME` + fuso da aplicação (`America/Sao_Paulo`, definido manualmente em 20 entidades) | [O] | Funciona num único fuso. Risco de horário de verão histórico e de um servidor com outro fuso. Não é urgente; padronizar o fuso em **um** lugar já resolve a maior parte. |
| **Identificadores** | `BIGINT AUTO_INCREMENT` | — | Correto para MySQL/InnoDB. |
| **Identificadores expostos** | IDs sequenciais em rotas públicas para o celular (captura, dispositivo) | [R] | A autorização por usuário protege; sequência enumerável é o risco secundário. UUID público (`public_id`) só se houver exposição fora de sessão autenticada (não verifiquei). |
| **Documento fiscal do cliente** | `clients.document` string livre, sem `UNIQUE`, sem normalização | [R] | Pode haver o mesmo CPF/CNPJ com e sem máscara. Guardar só dígitos e validar dígito verificador. `UNIQUE` só após auditar duplicatas. |
| **Chave de NF/ref** | `VARCHAR(100)` `UNIQUE` | — | Adequado. |
| **Estados** | `@Enumerated(STRING)`: coluna `ENUM` nativo quando criada pelo Hibernate | [P]/[H] | **Evidência direta:** V15 documenta que `transactions.category` era `ENUM` nativo congelado. **Evidência indireta:** o diagrama ER em `Artefatos/Modelagem` (gerado do banco, nov/2025) mostra `combined_scores_status_enum` e `chat_session_*_enum`, ou seja, enums nativos em outras tabelas. Como `Status` ganhou valores depois (`CANCELADO_BOLETO`, `CANCELADO_NOTA_FISCAL`), a coluna só os aceita se alguém a alterou à mão. **Verificar com `SHOW CREATE TABLE`.** |
| **JSON** | `extracao_json TEXT` | [O] | Funciona. Tipo `JSON` do MySQL só vale se for consultado por caminho. Hoje parece ser lido e gravado inteiro. |
| **Binário legado** | `statements.file_path LONGBLOB`, `fiscal_note_xml_storage.xml_content LONGTEXT` mantidos "como fallback" após migração para R2 (V5, V6) | [R] | Duas fontes da verdade por linha; leituras precisam decidir qual usar. Definir prazo para esvaziar e remover. |
| **Booleanos de estado** | `has_billet`, `has_invoice` | [R] | Ver 12.3 |
| **`BIT(1)`/`DOUBLE`** | `confianca_matching DOUBLE` | — | Aceitável (heurística, não dinheiro). |

---

## 9. Extensibilidade e evolução do modelo

### 9.1 Documentos de cobrança e fiscais

Hoje, adicionar um **novo tipo de documento** (NFS-e, recibo, boleto de outro banco, PIX cobrança) exige: nova coluna(s) em `combined_scores` + nova tabela de arquivo + novos `if` nos seis serviços que alteram `status`. É o ponto onde o custo de evolução é maior. Alternativas na seção 12.1.

### 9.2 Financeiro: o que cada evolução plausível exigiria

| Evolução | Já suportada? | O que falta no modelo |
| --- | --- | --- |
| **Outro banco no extrato** | Parcial: `Bank` é enum; há `service/finance/bb` e `sicoob` | Novo valor de enum + migration (se `ENUM` nativo, `ALTER`) + novo parser. Modelo OK; mecanismo de "tipo = enum" é o limitador. |
| **Conciliação automática** | Não | Vínculo `transaction ↔ título/pagamento`. Hoje `Transaction` não referencia nada de faturamento (`document` é texto livre). |
| **Pagamento parcial / múltiplos meios** | Não | Entidade `Pagamento` (N por agrupamento). Hoje `status` binário (pago/não pago). |
| **Cartão/adquirente (recebíveis)** | **Sim, em produção** (V24, módulo Cielo): `cielo_venda` (bruto, taxa, líquido, data prevista de pagamento, `UNIQUE` por estabelecimento+dia+forma+NSU), `cielo_recebimento` + `cielo_recebimento_dia_venda` (liquidação agrupada), `cielo_recusada`, `cielo_alerta`, `cielo_carga`, `cielo_importacao_log`; com FKs reais | O que falta é a **ponte** entre esse módulo e o restante: nada liga uma venda/recebimento Cielo a uma `Transaction` do extrato nem a um `combined_score`. São dois subsistemas financeiros paralelos. Cielo também é o único que carrega `estabelecimento` (noção de multi-estabelecimento), enquanto o restante não tem. |
| **Histórico financeiro** | Parcial | Sem trilha de mudanças de status; `updated_at` sobrescreve. |
| **Relatórios gerenciais** | Parcial | Consultas agregadas por período existem; sem visões; `findAll` + filtro em memória em alguns pontos. |
| **Novos produtos/serviços** | `fiscal_products` com NCM/CFOP/ICMS | Para serviços (NFS-e) faltam código de serviço/ISS; extensível por tabela nova, sem quebrar o atual. |
| **Multi-estabelecimento** | Não | Sem coluna de tenant. **Só relevante se o negócio disser que haverá.** Não antecipar. |

### 9.3 Proposta mínima para sustentar a evolução financeira (sem overengineering)

Não criar tudo. O primeiro passo útil e pequeno é **uma tabela de pagamentos**, quando a primeira dessas necessidades se materializar:

```sql
CREATE TABLE pagamentos (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  combined_score_id BIGINT NOT NULL,
  valor DECIMAL(15,2) NOT NULL CHECK (valor > 0),
  pago_em DATE NOT NULL,
  meio VARCHAR(20) NOT NULL,          -- BOLETO, PIX, DINHEIRO, TRANSFERENCIA...
  origem VARCHAR(20) NOT NULL,        -- SICOOB_RECONCILIADOR, MANUAL, EXTRATO
  transaction_id BIGINT NULL,         -- liga ao extrato quando conciliado
  criado_em DATETIME NOT NULL,
  CONSTRAINT fk_pag_cs  FOREIGN KEY (combined_score_id) REFERENCES combined_scores(id),
  CONSTRAINT fk_pag_trx FOREIGN KEY (transaction_id)    REFERENCES transactions(id),
  INDEX idx_pag_cs (combined_score_id)
);
```

`status = PAGO` passa a ser derivável (`SUM(valor) >= total_value`). Isso é **aditivo** (expand), não exige reescrever o resto.

---

## 10. Escalabilidade e desempenho

**Base de comparação.** Volumes reais em produção (seção 1.5): maiores tabelas `transactions` ≈ 10,6 mil, `invoice_products` ≈ 5,2 mil, `grouped_product` ≈ 4,6 mil, `cielo_venda` ≈ 2,2 mil, `combined_scores` 505, histórico desde nov/2025 (~13 meses). Isso dá **cerca de 800 transações/mês e ~40 agrupamentos/mês**. Mesmo com crescimento de 10×, **MySQL único é suficiente por uma margem enorme**; particionamento, réplica ou outro SGBD não têm base. Tempo de consulta não foi medido, mas varredura completa em tabelas dessa ordem custa milissegundos: os índices ausentes são dívida, não incidente.

### 10.1 Achados de consulta e índice

| Item | Evidência | Classe | Comentário |
| --- | --- | --- | --- |
| `combined_scores` sem índices declarados | A entidade não declara nenhum; `CombinedScoreRepository` filtra por `client_id`, `status`, `due_date`, `has_billet`, `invoice_ref`, `your_number`, `our_number`, `confirmed_at` | [R]/[H] | Sem FK em `client_id` não há índice automático. Em produção, índices podem ter sido criados à mão (desconhecido). Com milhares de agrupamentos o custo é baixo; cresce linearmente. |
| `findLastGroupingPerClient` | `WHERE id IN (SELECT MAX(id) … GROUP BY client_id)` | [O] | Resolve-se bem com índice `(client_id, id)`. |
| `findAllWithInvoiceRef` | `findAll()` + filtro em memória (verificado) | [P] (pequeno) | Trocar por `WHERE has_invoice = true AND invoice_ref IS NOT NULL`. |
| `CsvGeneratorService` | `invoiceProductService.findAll()` sem período (verificado) | [R] | Exporta tudo; cresce com o histórico. Usado no backup. |
| `TransactionProcessingService` | `transactionRepository.findAll()` em um caminho | [R] | Idem. |
| `purchases` | Índice por FK `client_id` já existe (InnoDB cria para FK). Consulta `client_id + purchase_date BETWEEN` é atendida pelo índice de `client_id` e filtra o resto | [O] | `(client_id, purchase_date)` melhora quando um cliente tiver muitas compras. Baixa prioridade. ⚑ |
| `findAll()` de `clients`/`fiscal_products` em *matching* | `ClienteMatchingService`, `ProdutoMatchingService` | — | **Aceitável**: catálogos pequenos; varredura só no caminho de falha do match exato. Não é problema. |
| `fiscal_note_xml_storage` | `INDEX idx_ref` redundante com `UNIQUE (ref)` (V1) | [O] | Índice duplicado: custo de escrita sem benefício. |
| N+1 | `getAllClients` usa soma agregada (corrigido). `CombinedScoreMapper` não consulta repositório (verificado por grep) | — | Sem achado de N+1 nos pontos verificados. |

### 10.2 Concorrência e conexões

| Item | Evidência | Classe |
| --- | --- | --- |
| **`SELECT … FOR UPDATE` durante HTTP** | `IssueInvoice.issueInvoice` é `@Transactional`, chama `findByIdForUpdate` e depois `focusNfeApiClient.sendRequest` (verificado); `BilletService` tem o mesmo padrão com Sicoob | [R] |
| **Pool = 10** | `maximum-pool-size=10`, `connection-timeout=60000` | contexto |

O impacto prático: cada emissão segura 1 conexão e 1 linha travada durante a chamada externa. Dez emissões simultâneas lentas esgotam o pool; **com um operador, a probabilidade é baixa**, mas uma lentidão da Sefaz somada a retentativas de pollers pode chegar lá. O padrão correto (registrar intenção → commit → chamar → gravar resultado) já tem a rede de segurança necessária (reconciliação por `ref`).

### 10.3 Crescimento de tabelas

| Tabela | Crescimento | Observação |
| --- | --- | --- |
| `login_audit_logs` | Contínuo (um por tentativa) | Única candidata natural a **retenção** (ex.: purgar > N meses). Índice em `created_at` já existe. |
| `transactions` | Mensal, depende dos extratos | `hash` único é o índice dominante; confirmar índice por data/categoria nos filtros de `TransactionSpecifications` (não analisei). |
| `invoice_products` | Proporcional às compras | Ver CSV sem filtro. |
| `grouped_product`, `fiscal_note_xml_storage` | Proporcional aos agrupamentos | Retenção legal: **não purgar**. |

### 10.4 Quando o MySQL atual deixa de bastar (sinais concretos)

Evoluir **só** se algum destes aparecer, medido:

- `Threads_running`/espera do pool Hikari saturando em horário normal (não só em picos de emissão);
- consultas dos relatórios > alguns segundos após índices corretos e `EXPLAIN` revisado;
- tabelas com dezenas de milhões de linhas (não é o caso previsível);
- necessidade de relatórios pesados concorrendo com o operacional → aí **réplica de leitura** (ou instância de relatório), não antes;
- necessidade de busca textual avançada → `FULLTEXT` do MySQL antes de um motor externo.

Particionamento por data só teria sentido em `transactions`/logs com volume muito maior e consulta quase sempre por período. Armazenamento complementar (documento/objeto) já existe de fato: o R2.

---

## 11. Manutenibilidade e organização

| Tema | Observação | Classe |
| --- | --- | --- |
| **Duplicação de auditoria** | `BRAZIL_ZONE`, `createdAt`/`updatedAt`, `@PrePersist`/`@PreUpdate` repetidos em ~20 entidades; nenhum `@MappedSuperclass` | [O] |
| **Nomenclatura mista** | `grouped_product` (singular) × `combined_scores`; `criada_em`/`created_at`; `cliente_id`/`client_id`; `products` (clima) × `fiscal_products`; português e inglês | [O] |
| **Migrations ilegíveis por causa das guardas** | Cada migration carrega `SET @stmt … PREPARE`; V9–V15 sobre um único valor de enum | [P] (consequência de C1) |
| **Cobertura de persistência** | 10 classes de teste; nenhuma com `@DataJpaTest`, Testcontainers ou execução de migrations contra um banco | [P] |
| **Diagramas desatualizados** | `Modelo de Entidade Relacional.svg` (último commit: 12/11/2025) mostra `chat_session`, `chat_session_context_enum`, `decimal(38,2)`, `bit(1)`; **não existe entidade `ChatSession` no código** (`service/chatbot` só tem README) | [P] |
| **Comentários que carregam a convenção** | "Sem FK explícita, seguindo o padrão já usado no projeto" (V16), "combinedScoreId não é uma FK real (ver convenção do projeto)" | contexto: a ausência de FK é *decisão consciente*, não esquecimento |
| **Onboarding** | Bom nível de comentários explicando o *porquê* (ex.: V15). Falta um modelo de dados de referência e atualizado. | [O] |

**Sobre a hipótese das tabelas fantasma:** o diagrama sugere que `chat_session` existiu em algum momento. Com `ddl-auto=update`, o Hibernate **nunca remove tabelas/colunas**; se a entidade foi apagada do código, a tabela segue no banco de produção. É **[H]**: confirmar com `SHOW TABLES` e comparar com as entidades.

---

## 12. Alternativas arquiteturais avaliadas

### 12.1 Documentos do agrupamento: coluna × tabela especializada × herança

| | A. Manter flags e colunas (hoje) | B. Duas tabelas independentes (`boletos`, `notas_fiscais`) com FK | C. Supertipo `documentos` (JOINED) + subtipos |
| --- | --- | --- | --- |
| **Como funciona** | `has_*`, `our_number`, `invoice_ref` em `combined_scores` | `boletos(combined_score_id FK, nosso_numero, seu_numero, status, …)`; `notas_fiscais(combined_score_id FK, ref, número, status, …)` | `documentos` (id, cs_id FK, tipo, status, object_key) + `boletos`/`notas` herdando a PK |
| **Resolve** | — | Histórico de reemissão e NF rejeitada; `UNIQUE` por tipo; flags viram consulta; FK real | Idem B + consulta única "todos os documentos" |
| **Custo** | Nenhum | Migração com backfill; mudança em 6 serviços | B + JOIN em toda leitura; mapeamento JPA mais complexo |
| **Manutenção** | Piora a cada novo documento | Novo documento = nova tabela, sem tocar nas demais | Novo documento = nova subtabela + enum de tipo |
| **Desempenho** | Melhor para leitura simples | Ótimo (sem JOIN para o caso comum) | JOIN extra |
| **Quando** | Se não houver novos documentos nem reemissão com histórico | **Recomendada** quando houver novo tipo de documento ou necessidade de histórico | Só se aparecerem consultas que cruzem tipos (ex.: "tudo que vence esta semana, de qualquer documento") |

Pela teoria (3.3, generalização com 3 mapeamentos): C = "supertipo + subtipos", B = "tabelas separadas por subtipo". B é suficiente aqui e é o caminho para C se for necessário depois.

### 12.2 Estado: flags booleanas × estado explícito × derivação

| | Flags + status (hoje) | Estado explícito por documento | Derivação por consulta |
| --- | --- | --- | --- |
| Problema | Combinações inválidas possíveis (ex.: `PAGO` sem `has_*`; `updateStatus` não toca flags) | Cada documento carrega seu estado; o agrupamento só tem o estado de pagamento | `has_billet` = existe boleto ativo; `PAGO` = soma de pagamentos ≥ total |
| Custo | Nenhum | Depende de 12.1 B | Depende de 12.1 B e 9.3 |
| Quando | Enquanto funcionar sem divergência medida | Com 12.1 B | Com 12.1 B e pagamentos |

**Passo intermediário barato** (sem esquema novo): encapsular as transições em **um** lugar do domínio (métodos `registrarBoleto`, `cancelarBoleto`, `registrarNota`, `confirmarPagamento` em `CombinedScore`) e esconder os setters de `status`/flags. É **Oportunidade [O]** com bom custo-benefício e é reversível.

### 12.3 Enum × tabela de domínio × `VARCHAR` + `CHECK`

| | `ENUM` nativo (Hibernate cria hoje) | `VARCHAR` explícito + enum Java (sem `CHECK`) | `VARCHAR` + `CHECK` | Tabela de domínio + FK |
| --- | --- | --- | --- | --- |
| Evolução | `ALTER TABLE` a cada valor novo; **`ddl-auto=update` não altera** (causa de V9–V15) | Sem `ALTER` | `ALTER … DROP/ADD CHECK` a cada valor | `INSERT` na tabela |
| Proteção no banco | Sim, mas rígida | Nenhuma | Sim | Sim (FK) |
| Uso | — | **Padrão mais simples** | Quando se quer defesa em profundidade | Quando o **negócio** edita a lista (ex.: categorias de transação) |

**Recomendação:** `VARCHAR` explícito para todos (e `@Enumerated(STRING)` com `columnDefinition = "VARCHAR(n)"` ou, com Flyway dono do esquema, DDL explícito). Tabela de domínio **só** para `Transaction.category` se o negócio quiser criar categorias; hoje é enum Java e não há evidência dessa necessidade.

### 12.4 Herança × composição na JPA

| | Herança | Composição / interface |
| --- | --- | --- |
| Auditoria (timestamps) | `@MappedSuperclass` **resolve bem**: sem JOIN, sem impacto no esquema | `@Embeddable` também serve, mas os callbacks ficam repetidos |
| Arquivos do R2 | `@MappedSuperclass` `StoredFile` | Interface `ArquivoArmazenado` |
| `InvoiceProduct` × `GroupedProduct` | **Não**: ciclo de vida diferente (um mutável, outro instantâneo) | Interface `ItemFaturavel` |
| `FiscalProduct` × `ClimateProduct` | **Não**: conceitos distintos | Separar nomes |

Regra aplicada: herança só quando as subclasses *são* o supertipo e compartilham ciclo de vida. A superclasse de auditoria é o **único caso claro**.

### 12.5 Histórico: sobrescrita × tabela de histórico × versionamento

Para o que é fiscal/financeiro: **sobrescrita é insuficiente** (perde-se quem mudou o status e quando). Uma tabela `combined_score_status_history (combined_score_id, de, para, em, por, motivo)` alimentada no mesmo ponto onde o status muda (por isso importa centralizar as transições, 12.2) atende à auditoria sem *event sourcing*. Para tabelas de preço o projeto **já** versiona (`versao`), correto.

### 12.6 Armazenamento complementar

O R2 já cumpre o papel de "armazenamento especializado" para arquivos. **Não há evidência** que justifique outro banco (documentos, séries temporais, busca). Reavaliar só com os sinais da seção 10.4.

---

## 13. Problemas e oportunidades identificados

Prioridade: **P0** corrigir agora (integridade/obrigação) · **P1** logo · **P2** planejado · **P3** só com necessidade.
Complexidade e risco: **B**aixa/**M**édia/**A**lta.

---

### F-01 · Esquema com dois donos · [P] · P1 · Compl. M · Risco M

- **Contexto:** `ddl-auto=update` em `application-prod.properties`, `-hml` e `-local`; Flyway com `baseline-on-migrate=true` e `baseline-version=11`.
- **Evidência:** guardas `INFORMATION_SCHEMA` em V2, V6, V7, V15, V16; V15 descreve por que V9/V12/V13/V14 não funcionaram; comentário em V7 reconhece que `statements.origin` foi criada pelo Hibernate, não por migration.
- **Problema:** o esquema de produção não é reproduzível só pelo repositório; renomear/estreitar coluna ou alterar `ENUM` nunca é aplicado pelo Hibernate.
- **Consequência prática:** correções de dados silenciosamente ineficazes (já ocorreu); bancos novos diferem dos antigos.
- **Recomendação:** baseline real (`mysqldump --no-data` de prod → migration `V19`), `ddl-auto=validate`, remover guardas nas migrations futuras. **Antes**, versionar o `SHOW CREATE TABLE` de prod e hml (Fase 0).
- **Alternativas:** manter `update` apenas em `local`, com Flyway nos demais (menor mudança, ainda deixa dois donos onde mais importa → descartada); migrar para Liquibase (sem ganho).
- **Observação:** é também a condição para tudo mais ser seguro.

### F-02 · Compra pode entrar em dois agrupamentos · [R] · P0 · Compl. B · Risco B

- **Evidência:** `CombinedScoreService.createCombinedScore` lê as compras, filtra `combinedScoreId != null`, grava; sem lock, sem `@Version` (nenhuma entidade usa `@Version` ou `@Lock` além do `findByIdForUpdate` do agrupamento). O comentário no próprio código cita "duplo clique" como cenário.
- **Consequência:** receita contada em dobro e faturamento duplicado.
- **Recomendação (⚑ diferente das análises anteriores):** não precisa de `@Version` nem de `FOR UPDATE` por cliente/período. Torne o vínculo **atômico**:

```java
@Modifying
@Query("UPDATE Purchase p SET p.combinedScoreId = :csId " +
       "WHERE p.id IN :ids AND p.combinedScoreId IS NULL")
int vincular(@Param("csId") Long csId, @Param("ids") List<Long> ids);
// se retorno != ids.size() → lançar exceção e reverter a transação
```

  O banco serializa as duas transações pela linha; a segunda afeta 0 linhas e reverte. Sem esquema novo, sem coluna de versão.
- **Alternativas:** `@Version` em `Purchase` (exige coluna e backfill, protege contra *lost update* em geral, mas aqui o problema é de reivindicação, não de edição concorrente); `SELECT … FOR UPDATE` das compras (funciona, trava mais).

### F-03 · XML de NF cancelada é apagado pelo hard delete · [P] · P0 · Compl. B · Risco B

- **Evidência:** `CombinedScoreService` (cancelamento de NF) faz `hasInvoice=false` e mantém `invoiceRef`; `CombinedScoreHardDeleteService.hardDeleteLocally` só barra `PAGO` e `has*` ativos; depois `deleteFiscalNoteXml(invoiceRef)` remove linha e objetos R2.
- **Consequência:** perda de documento fiscal cancelado que deve ser guardado.
- **Recomendação:** nunca apagar `fiscal_note_xml_storage`/R2 nesse fluxo; se o agrupamento for excluído, **manter** o XML (o vínculo por `combined_score_id` com `ON DELETE` não cascata). Se a regra for "agrupamento com qualquer NF emitida na história não pode ser excluído", barrar a exclusão.
- **Alternativas:** exclusão lógica do agrupamento (F-09).

### F-04 · Compra agrupada pode ser excluída · [P] · P1 · Compl. B · Risco B

- **Evidência:** `PurchaseService.deletePurchaseById` busca e apaga; `updatePurchaseDate`, ao contrário, recusa compra agrupada.
- **Consequência:** perda de rastreabilidade; `grouped_product` preserva o valor faturado (⚑ por isso classifiquei como P1, não crítico: o dinheiro faturado não se perde).
- **Recomendação:** mesma checagem de `updatePurchaseDate`; depois FK `RESTRICT` (F-06).

### F-05 · Backup exclui dados operacionais por `created_at` · [R] · P1 · Compl. B · Risco B

- **Evidência:** `EntityCleanupService.cleanupEntitiesForPeriod` → `deleteAll(findByCreatedAtBetween(...))` em `purchases`, `invoice_products`, `transactions`, `statements`, sem filtrar compras agrupadas.
- **Consequência:** ver 7.2. O CSV deve ser verificado como completo *antes* de purgar; `docs/auditoria-backend.md` (AUD-006) já cataloga o backup incompleto seguido de purga.
- **Recomendação:** não purgar compras com `combined_score_id` e extratos conciliados; idealmente separar "exportar" de "purgar" (operações distintas, a segunda com confirmação).
- **Alternativa:** manter tudo (custo de armazenamento é pequeno nesta escala).

### F-06 · Relações de negócio sem FK · [R] · P1 · Compl. M · Risco M

- **Evidência:** tabela 6.1 (R5–R16). Verificado: exclusão de cliente com agrupamento avulso deixa órfão.
- **Recomendação:** primeiro **diagnosticar órfãos** (F-H2) e só então criar FKs, por contexto (faturamento → preços → captura). Ações: `RESTRICT` em relações de negócio, `CASCADE` em composições (itens de tabela de preço), `SET NULL` em autoria e produto opcional.
- **Alternativa considerada:** manter a convenção "sem FK". Seus custos: órfãos, fallback "Cliente não encontrado", sem proteção quando o código esquece uma checagem (F-04). Seu benefício (flexibilidade de remoção em massa) é justamente o que F-05 mostra ser perigoso. **Descartada para relações de negócio**; mantida para logs.

### F-07 · Ligação NF ↔ agrupamento por texto · [R] · P2 · Compl. M · Risco M

- **Evidência:** `fiscal_note_xml_storage.ref` (único) ↔ `combined_scores.invoice_ref`; `clearInvoiceAfterRejection` zera `invoice_ref`.
- **Consequência:** relação 1:N de tentativas (rejeitadas) não é representável; histórico se perde.
- **Recomendação:** `fiscal_note_xml_storage.combined_score_id` (FK) + status da NF no próprio registro (ver 12.1 B).

### F-08 · Estado do agrupamento em múltiplos campos · [R] · P2 · Compl. M · Risco M

- **Evidência:** `status` + `has_billet` + `has_invoice`; `updateStatus` altera só o status; `Status` mistura pagamento e cancelamento por tipo de documento.
- **Recomendação:** passo 1 (barato): centralizar transições em métodos de domínio. Passo 2: com 12.1 B, separar estado de pagamento do estado de cada documento. Passo 3: pagamentos (9.3), se as necessidades surgirem.

### F-09 · Exclusão física de agrupamento · [R] · P2 · Compl. M · Risco B

- **Evidência:** `combinedScoreRepository.delete(combinedScore)` em `hardDeleteLocally`; `clearCombinedScoreId` zera o vínculo das compras.
- **Observação (⚑):** o fluxo atual é *deliberado e defensivo* (recusa quando há documento ativo ou pagamento). Para um agrupamento **sem documento emitido nunca**, exclusão física é razoável. O que deve mudar é só: agrupamentos com qualquer documento no histórico → cancelamento lógico (F-03).

### F-10 · `SELECT … FOR UPDATE` durante chamada externa · [R] · P2 · Compl. M · Risco M

- **Evidência:** 10.2.
- **Recomendação:** registrar a intenção (status `PROCESSANDO`) e fazer commit antes da chamada; gravar resultado em segunda transação; a reconciliação por `ref`/`seuNumero` (já existente) cobre a janela. Exige teste de concorrência. **Só com F-08 em andamento**, porque mexe na mesma lógica.
- **Alternativa:** reduzir o `connection-timeout`/timeouts do cliente HTTP e aumentar o pool (paliativo barato).

### F-11 · Efeito colateral no R2 antes do commit · [R] · P2 · Compl. B · Risco B

- **Evidência:** `deleteR2Quietly` chamado dentro de `hardDeleteLocally` (`@Transactional`) antes do fim da transação.
- **Recomendação:** `@TransactionalEventListener(phase = AFTER_COMMIT)`. Fica irrelevante se F-03 retirar a exclusão dos fiscais; permanece para fotos/boletos.

### F-12 · Identificadores de documento sem unicidade · [R] · P2 · Compl. B · Risco M

- **Evidência:** `findAllByYourNumber` retorna `List` "porque não é único"; `findByInvoiceRef` retorna `Optional`.
- **Recomendação:** `UNIQUE` em `invoice_ref` e `our_number` (nulos permitidos no MySQL) **depois** de contar duplicatas. Para `your_number`, entender a origem da duplicata antes (reemissão sem limpar valor antigo, segundo o comentário do repositório).

### F-13 · Índices ausentes/redundantes · [R]/[H] · P2 · Compl. B · Risco B

- **Evidência:** 10.1. **Não afirmo** que produção não os tenha.
- **Recomendação:** conferir `SHOW INDEX`; adicionar (`client_id, id`), `(status, due_date)`, `invoice_ref`, `your_number`, `our_number`; remover `idx_ref` redundante.

### F-14 · Colunas binárias legadas coexistem com R2 · [R] · P2 · Compl. B · Risco M

- **Evidência:** V5 e V6 mantêm `xml_content`/`file_path` "como fallback".
- **Recomendação:** medir quantas linhas ainda dependem do fallback, migrar o restante e planejar a remoção.

### F-15 · Ausência de testes de persistência · [P] · P1 · Compl. M · Risco B

- **Evidência:** `src/test` sem `@DataJpaTest`/Testcontainers; sem teste que suba o banco só com migrations.
- **Recomendação:** um teste de integração que suba MySQL (Testcontainers), aplique Flyway e rode `ddl-auto=validate`. É o que teria evitado V9–V15 e o que permite F-01.

### F-16 · Diagrama ER desatualizado · [P] · P2 · Compl. B · Risco B

- **Evidência:** 11. `chat_session` no diagrama sem entidade correspondente.
- **Recomendação:** regenerar a partir do esquema real *depois* de F-01; manter junto das migrations.

### F-17 · Repetição de auditoria nas entidades · [O] · P3 · Compl. B · Risco B

- **Recomendação:** `@MappedSuperclass AuditedEntity` e relógio único. Não muda o esquema. Valor: centraliza a regra do fuso.

### F-18 · Atributos derivados mutáveis · [O] · P3 · Compl. B · Risco B

- **Evidência:** `clients.last_purchase_date` (zerado em `@PrePersist`), `purchases.total`.
- **Recomendação:** manter; garantir por teste que quem altera itens recalcula o total. Considerar calcular `last_purchase_date` sob demanda se divergir.

### F-19 · Endereço do cliente em texto livre · [O] · P3 · Compl. M · Risco M

- **Recomendação:** colunas estruturadas só se frete ou NF precisarem. Exige parse e conferência dos dados existentes. Não prioritário.

### F-20 · Escala monetária inconsistente · [O] · P2 · Compl. B · Risco M

- **Recomendação:** definir a regra única de arredondamento (4 casas no item, 2 no total) e testá-la; não mudar colunas sem reconciliar valores já emitidos.

### F-21 · Conta de aplicação/diagnóstico com privilégios excessivos · [R]/[H] · P2 · Compl. B · Risco B

- **Evidência:** o acesso usado na consulta tinha privilégios administrativos amplos (além de leitura). Não confirmei qual conta a *aplicação* usa.
- **Recomendação:** conta da aplicação só com `SELECT/INSERT/UPDATE/DELETE` e, se `ddl-auto`/Flyway rodarem na aplicação, privilégios de DDL só no schema do projeto; conta separada, somente leitura, para diagnóstico e relatórios. Trocar a credencial administrativa usada para diagnóstico depois do uso. É o ponto onde a unidade 6 do material (GRANT/roles) se aplica diretamente.

### F-22 · Duas fontes de "dinheiro recebido" sem ligação · [R] · P2 · Compl. M · Risco B

- **Evidência:** extrato bancário (`transactions`, 10.620 linhas), recebimentos Cielo (`cielo_recebimento`) e `combined_scores.status = PAGO` não se referenciam.
- **Recomendação:** antes de modelar pagamentos (9.3), definir *qual* conciliação importa (boleto×extrato, cartão×extrato). A tabela `pagamentos` deve nascer com `origem` e FK opcional para a fonte (`transaction_id` ou `cielo_recebimento_id`).

### Hipóteses (estado após consulta à produção)

Itens marcados ✔ foram **confirmados** (seção 1.5); ✘ **refutados**; os demais continuam abertos.

| # | Hipótese | Estado |
| --- | --- | --- |
| H1 ✔ | Enums nativos | Confirmado |
| H2 ✔ | Órfãos | Confirmado (12 agrupamentos, 6 fotos, 19 XML) |
| H3 ✔ | Duplicatas | `your_number` e 1 documento; `invoice_ref`/`our_number` limpos |
| H4 ✘ | Compras apontando para agrupamento inexistente | **0** (`purchases com combined_score inexistente`) |
| H5 ✔ | Tabelas sem entidade | `chat_session` (e `oauth_credential_entries`, a verificar) |
| H6 | Colunas mortas | Não verificado |
| H7 ✔ | Privilégios amplos | Confirmado para a conta de acesso externo |
| H8 ✔ | Índices | `combined_scores` só com PK |

*(Tabela original, mantida para referência dos critérios de confirmação.)*

| # | Hipótese | Como confirmar |
| --- | --- | --- |
| H1 | Colunas `ENUM` nativas em `combined_scores`, `users`, `statements`, `capturas_nota_pendentes` etc. (evidência indireta: diagrama + V15) | `SHOW CREATE TABLE` em cada uma |
| H2 | Há linhas órfãs (R5, R7, R9–R12) | `LEFT JOIN` contra os pais |
| H3 | Duplicatas em `invoice_ref`, `our_number`, `your_number` | `GROUP BY … HAVING COUNT(*) > 1` |
| H4 | Compras em mais de um agrupamento, ou com `combined_score_id` apontando para agrupamento inexistente | Consulta de integridade |
| H5 | Tabela `chat_session` e outras sem entidade (resíduo de `ddl-auto=update`) | `SHOW TABLES` × entidades |
| H6 | Colunas mortas (ex.: `total_purchase_value` citado nas análises anteriores) | `INFORMATION_SCHEMA.COLUMNS` × entidades |
| H7 | A aplicação usa uma única conta MySQL com privilégios totais (unidade 6 do material) | `SHOW GRANTS` |
| H8 | Índices existentes em `combined_scores`/`transactions` além dos declarados | `SHOW INDEX` |

---

## 14. Recomendações priorizadas

| Ordem | Ação | Resolve | Esquema muda? |
| --- | --- | --- | --- |
| 1 | **Fase 0:** `SHOW CREATE TABLE`/`SHOW INDEX`/consultas de órfãos e duplicatas em prod e hml | H1–H8 | Não |
| 2 | Vínculo compra→agrupamento atômico | F-02 | Não |
| 3 | Não apagar XML de NF cancelada | F-03 | Não |
| 4 | Bloquear exclusão de compra agrupada | F-04 | Não |
| 5 | Backup: não purgar compras agrupadas; separar exportar/purgar | F-05 | Não |
| 6 | Teste de integração com MySQL + Flyway + `validate` | F-15 | Não |
| 7 | Baseline Flyway + `ddl-auto=validate` + enums em `VARCHAR` | F-01, H1 | Sim |
| 8 | Índices e remoção do redundante | F-13 | Sim |
| 9 | FKs por contexto, após limpeza de órfãos | F-06 | Sim |
| 10 | Encapsular transições de estado no domínio | F-08 (passo 1) | Não |
| 11 | `UNIQUE` em identificadores de documento | F-12 | Sim |
| 12 | Centralizar R2 pós-commit; reduzir trava durante HTTP | F-10, F-11 | Não |
| 13 | Documentos como tabelas com FK (12.1 B) e histórico de status | F-07, F-08 | Sim |
| 14 | Pagamentos (9.3) e conciliação | Evolução financeira | Sim |

---

## 15. Roadmap de evolução

### Etapa A: Correções necessárias de integridade e consistência

Itens 1–6 da seção 14. **Dependências:** nenhuma entre 2–5; 6 só precisa do acesso ao Docker nos testes. **Benefício:** fecha as perdas de dado e a corrida de faturamento sem tocar no banco. **Risco:** baixo; mudanças pontuais em serviços, reversíveis por *revert*.

### Etapa B: Melhorias estruturais de baixo risco

Itens 7–11. **Dependências:** A1 (diagnóstico) antes de 9 e 11; 6 antes de 7. **Ordem interna:** baseline e `validate` primeiro em `local`, depois `hml`, depois `prod`. **Risco:** médio em 7 (o boot falha se entidade e tabela divergirem; é o objetivo, mas ensaiar em `hml`). FKs e `UNIQUE` só depois de limpar os dados que as violam.

### Etapa C: Evoluções de médio prazo

Itens 12–13. **Dependências:** B concluída. Aplicar **expand/contract**: (1) criar estrutura nova ao lado da antiga; (2) gravar nas duas; (3) backfill; (4) ler da nova; (5) remover a antiga em migration posterior. Assim a versão anterior da aplicação continua funcionando durante o rollout. **Risco:** alto em 13 (toca emissão, cancelamento e reconciliação); exige teste de concorrência.

### Etapa D: Só com crescimento ou nova necessidade

- Pagamentos e conciliação (14): quando o primeiro de {pagamento parcial, outro meio, conciliação automática, cartão} for requisito.
- Réplica de leitura, particionamento, retenção de `login_audit_logs`: apenas com os sinais de 10.4.
- Estrutura de endereço, `public_id`, `@Embeddable` de domínio: sob demanda.
- Multi-estabelecimento: só se o negócio confirmar.

---

## 16. Riscos e impactos das mudanças

| Mudança | Principal risco | Mitigação |
| --- | --- | --- |
| `ddl-auto=validate` | Boot falha por divergência entidade × tabela | Baseline gerado do prod; ensaio em `hml`; teste automatizado |
| Enum nativo → `VARCHAR` | `ALTER` reescreve a tabela (bloqueio em tabelas grandes) | Tabelas pequenas; janela de baixa atividade; `ALGORITHM=INPLACE` quando aplicável |
| FKs `RESTRICT` | Falha se houver órfãos; exclusões que "funcionavam" passam a falhar | Limpeza revisada; mensagens de domínio nos serviços |
| `UNIQUE` em `invoice_ref`/`our_number` | Falha por duplicatas | Contar antes; resolver caso a caso |
| Vínculo atômico (F-02) | Mudança de mensagens de erro | Teste concorrente de duas criações simultâneas |
| Parar de apagar NF cancelada | Crescimento de armazenamento (pequeno) | Monitorar |
| Documentos com FK | Toca fluxo de emissão | Expand/contract; testes de reconciliação |
| Trava fora da transação HTTP | Janela entre commit e resposta externa | Reconciliação por `ref`/`seuNumero` já existente |

Nenhuma mudança proposta exige perda de dados.

---

## 17. Questões que dependem de decisão do negócio

1. Uma compra pode ser desagrupada e entrar em outro agrupamento mantendo histórico do anterior? *(decide coluna × tabela associativa, 6.2)*
2. Quanto tempo documentos fiscais cancelados devem ser guardados e quem é o responsável por essa política? *(decide F-03/F-09; confirmar com a contabilidade)*
3. Haverá pagamento parcial, outros meios de pagamento ou conciliação automática no horizonte? *(decide 9.3)*
4. Haverá mais de um estabelecimento no mesmo sistema? *(decide tenant; hoje nenhum)*
5. O histórico de NF rejeitada precisa ser consultável? *(decide F-07)*
6. ~~A hora de `purchase_date` tem significado de negócio?~~ **Respondida pela produção:** a hora é usada em 100% das compras; manter `DATETIME`.
6b. Os 369 agrupamentos sem compras vinculadas (73%) são anteriores ao vínculo ou tiveram as compras purgadas pelo backup? *(decide se há perda a recuperar ou só um limite histórico)*
6c. Os 12 agrupamentos de clientes que não existem mais devem ser reatribuídos, arquivados ou os clientes restaurados? *(F-06)*
7. O backup é um **arquivamento** (compras antigas saem do operacional) ou uma **cópia**? *(decide F-05)*
8. Categorias de transação podem ser criadas pelo usuário? *(decide enum × tabela de domínio, 12.3)*

---

## 18. Conclusão técnica

A arquitetura de dados do Hortifruti SL é **sólida onde o domínio é mais maduro** (vendas, instantâneos fiscais, idempotência de integrações, tabela de preços) e **frágil onde o domínio é mais jovem ou foi crescendo por acréscimo** (governança do esquema, faturamento, financeiro). Isso é coerente com a história visível no repositório: a modelagem mais recente (V17) é a melhor; a mais antiga ainda carrega a convenção de "BIGINT sem FK" e o `ddl-auto=update`.

**O que ela suporta hoje:** a operação de um estabelecimento, com folga de desempenho.
**O que ela dificulta:** novos tipos de documento, pagamento parcial, conciliação bancária e qualquer auditoria financeira detalhada, porque o conceito de **pagamento** e o de **histórico de estado** não existem como dados.

A prioridade não é "modernizar" o banco: é **(1)** tornar o esquema reproduzível e verificável, **(2)** fechar as três brechas de integridade que perdem ou duplicam dado, e **(3)** só então dar ao faturamento entidades próprias, no ritmo das necessidades reais. As mudanças propostas são, em sua maioria, aditivas, pequenas e reversíveis.

---

## 19. Referências e evidências

### 19.1 Arquivos do projeto (relativos a `Codigo/Back/src/main`)

| Evidência | Local |
| --- | --- |
| `ddl-auto=update` (prod/hml/local) | `resources/application-{prod,hml,local}.properties` |
| Flyway, `baseline-version=11`, Hikari 10 | `resources/application.properties` |
| Migrations | `resources/db/migration/V1…V18` |
| Entidades (sem `@MappedSuperclass`/`@Embeddable`/`@Version`) | `java/…/hortifruti/model/**` |
| Criação de agrupamento | `service/purchase/CombinedScoreService.java` (`createCombinedScore`) |
| Hard delete do agrupamento | `service/purchase/CombinedScoreHardDeleteService.java` (`hardDeleteLocally`) |
| Exclusão de compra e de cliente | `service/purchase/PurchaseService.java` (`deletePurchaseById`), `ClientService.java` (`deleteClient`) |
| Backup e purga | `service/backup/BackupService.java`, `EntityCleanupService.java` |
| Trava + HTTP | `service/invoice/IssueInvoice.java`, `service/billet/BilletService.java` |
| Consultas | `repository/purchase/CombinedScoreRepository.java`, `PurchaseRepository.java` |
| Diagramas | `Artefatos/Modelagem/Modelo de Entidade Relacional.svg`, `DIagrama de Entidade Relacional.svg` |
| Auditoria de código existente | `Codigo/Back/docs/auditoria-backend.md` |

### 19.2 Material didático

`github.com/Projetos-PUCMINAS/2-Periodo/tree/main/BancoDados`: `02-Unidade/2.1-ModeloER`, `2.2-RelacionamentoEstendido`; `03-ModeloRelacional/3.1`–`3.3`; `04-Unidade/Normalizacao.md`; `05-Unidade/5.1-DDL/IndicesVisoes.md`, `5.2-DML`; `06-Unidade/SegurancaAutorizacao.md`.

### 19.3 Documentação técnica a consultar ao implementar

Referências oficiais relevantes para as decisões acima (não foram abertas nesta sessão; consultar a versão correspondente às usadas pelo projeto antes de aplicar):

- MySQL Reference Manual 8.x: *Locking Reads* (`SELECT … FOR UPDATE`), *FOREIGN KEY Constraints* (ações `RESTRICT`/`CASCADE`/`SET NULL` e índice automático), *CHECK Constraints* (aplicados a partir de 8.0.16), *The ENUM Type*, *Online DDL Operations*.
- Hibernate ORM 7 User Guide: *Enumerated mapping*, `@Version` (optimistic locking), `@MappedSuperclass`, `@Embeddable`.
- Flyway Documentation: *Baseline*, *Migrations*, *Repeatable and versioned migrations*; Spring Boot reference: *Database Initialization* e a opção `spring.jpa.hibernate.ddl-auto`.
- Padrão **expand/contract** (migrações compatíveis com versões anteriores): descrito na literatura de *evolutionary database design* (Fowler/Sadalage).
- Legislação de guarda de documentos fiscais eletrônicos: **não pesquisada aqui**; validar com a contabilidade/legislação aplicável.

### 19.4 Itens não verificados nesta análise

Banco de produção/homologação; PDFs didáticos; `TransactionSpecifications`; geradores de relatório; `config/**`; integrações de e-mail/WhatsApp; conta e privilégios do usuário MySQL.
