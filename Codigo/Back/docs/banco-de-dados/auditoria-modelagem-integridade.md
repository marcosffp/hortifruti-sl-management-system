# Auditoria técnica: modelagem de dados e integridade dos relacionamentos — Hortifruti SL

Data: 15/12/2026 · A auditoria em si foi somente leitura.

> **Atualização (15/12/2026):** os achados **B-01, B-02, B-03, B-05, B-06, B-07, B-10 e B-11** foram corrigidos e **removidos** deste documento (B-01: cliente só é inativado e os 12 órfãos foram reatribuídos ao cliente arquivado em 15/12/2026). Também foram feitos: **H1/H2** (métodos de domínio e histórico de status, V37), **Fase G** (V30 a V36: 13 FKs novas, UNIQUE em `invoice_ref`/`our_number`, 5 CHECKs, índices), **C-09** (V28) e **C-01** (`validate` em produção, esquema real versionado); **R8** (6 PDFs de fotos órfãos apagados; causa corrigida), **B-04/E3** (coluna `combined_score_id`, 215 de 218 XMLs ligados) e **A-04/E4** (9 XMLs de NF cancelada marcados `CANCELLED`; restam casos que dependem da Focus NFe). Referências a esses IDs no texto abaixo descrevem o estado auditado. O que falta está em `plano-correcao-n01-n02-n04.md`.

## 0. Base de evidências e como ler este documento

| Fonte | O que foi usado | Observação |
| --- | --- | --- |
| **Banco de produção** (MySQL 9.7.4) | `information_schema`, `SHOW CREATE TABLE`, contagens e consultas de consistência agregadas (sessão `READ ONLY`) | Estado real em 15/12/2026. Nenhum dado pessoal foi lido. Homologação **não** foi consultada. |
| **Código equivalente à produção** | Branch `origin/fix/annulment-migration-v25` (migrations V1–V25, módulo Cielo, anulação de NF, troca de cliente, recálculo) extraído para leitura | Produção está em V25 (`flyway_schema_history`: 12–25 aplicadas, `success=1`). |
| **Branch de trabalho** (`marcosffp/find-database-audit-document`) | Só V1–V18 | **Defasado em relação à produção.** Usado apenas para comparação; achados de código abaixo foram **reconferidos** no branch de produção. |
| Auditorias anteriores (`Análise arquitetural…`, `Análise de relacionamentos e tipos…`, `Avaliação independente…`) | Contexto | **Não usadas como fonte de verdade.** Cada afirmação aqui foi reverificada; as correções a elas estão na seção 12. |

**Convenções:** *Participação* — ● obrigatória, ○ opcional. *Cardinalidade* lida da entidade de origem para a de destino. Contagens são exatas (`COUNT(*)`), não estimativas do `information_schema`. Prioridades: **P0** corrigir agora (perda/duplicidade de dado fiscal ou financeiro), **P1** próximo ciclo, **P2** planejado, **P3** oportunista.

**Volumes reais (exatos):** `clients` 27 · `purchases` 871 · `invoice_products` ≈ 5,2 mil · `combined_scores` 505 · `grouped_product` 6.659 · `fiscal_note_xml_storage` 218 · `billet_files` 139 · `transactions` 10.620 · `cielo_venda` 2.188 · `users` 7.

---

## 1. Respostas diretas às nove perguntas

| # | Pergunta | Resposta curta |
| --- | --- | --- |
| 1 | As entidades representam o negócio? | **Em parte.** Vendas (cliente→compra→item), preços e Cielo estão bem representados. **Boleto e Nota Fiscal não são entidades**: vivem como colunas e flags dentro de `CombinedScore`, e **Pagamento** não existe. |
| 2 | Os relacionamentos estão corretos? | A maioria está **conceitualmente correta**; os erros são de *representação* (texto no lugar de FK; ID solto) e de **uma regra de ciclo de vida** (compra fica presa a agrupamento cancelado). |
| 3 | Cardinalidades e participações? | Adequadas no núcleo. Duas exceções: **NF↔agrupamento** (hoje ligada por *string*, sem cardinalidade imposta) e **compra↔agrupamento** (N:1 opcional correto *para a regra atual*, mas sem histórico). |
| 4 | Mapeamentos JPA? | Corretos onde existem (`Purchase→Client`, itens, `GroupedProduct`, `Transaction`). **Mais da metade das relações de negócio não está mapeada** (por decisão documentada em `model/package-info.java`). Há 2 cascatas que merecem revisão (seção 4). |
| 5 | O banco garante a integridade? | **Não.** 0 `CHECK`; 8 FKs em 38 tabelas; **nenhuma FK nas relações de faturamento**. |
| 6 | Órfãos, duplicados, inconsistentes? | **Sim, e com impacto fiscal:** 12 agrupamentos de clientes **apagados**; 6 fotos órfãs; 19 XMLs sem agrupamento; 13 `your_number` repetidos; 49% das NF ativas sem XML local; 30 compras presas em agrupamentos cancelados. |
| 7 | Separar entidades / novos conceitos? | **Sim:** `Boleto`, `NotaFiscal` (e o histórico de tentativas) e, mais adiante, `Pagamento`. |
| 8 | O que realmente precisa mudar? | Seção 9: **9 correções P0/P1**, todas pequenas e aditivas. |
| 9 | Como deveria ficar? | Diagrama recomendado na seção 8. |

**Avaliação honesta.** O modelo de dados é **bom no que foi desenhado com intenção** (`tabelas_preco_cliente`, `cielo_*`, `fiscal_note_annulment`: chaves únicas nomeadas, FKs, `VARCHAR` no lugar de `ENUM`, *slot* de unicidade) e **frágil no núcleo de faturamento**, que é o mais antigo e o que carrega obrigação fiscal. A convenção "ID cru sem FK" foi uma decisão explícita e consciente (`model/package-info.java`), mas **nos dados reais ela já produziu perda de histórico** (clientes apagados com agrupamentos pagos). O problema não é de normalização; é de **garantias que o banco não oferece** e de **três conceitos de negócio sem entidade**.

---

## 2. Modelagem conceitual: o negócio e suas entidades

### 2.1 Conceitos do negócio e como estão representados

| Conceito de negócio | Representação atual | Avaliação |
| --- | --- | --- |
| **Cliente** | `clients` | Correto. Atributo composto `address` em texto livre (ver C-03). |
| **Produto fiscal** (catálogo) | `fiscal_products` | Correto. |
| **Compra** (registro do que foi entregue) | `purchases` + `invoice_products` | Correto; composição forte. |
| **Preço negociado por cliente** | `tabelas_preco_cliente` + `…_itens` + `cliente_produto_mapeamento` | **Bem modelado** (versão, vigência, `UNIQUE`). Falta só a FK. |
| **Agrupamento / fatura** | `combined_scores` + `grouped_product` | Cabeçalho + itens: correto. Mas acumula papéis (2.2). |
| **Boleto** | colunas `our_number`, `your_number`, `has_billet` em `combined_scores` + `billet_files` (só o PDF) | **Conceito sem entidade.** |
| **Nota fiscal (NF-e)** | colunas `invoice_ref`, `has_invoice` + `fiscal_note_xml_storage` (XML, ligado por texto) | **Conceito sem entidade.** |
| **Anulação de NF** | `fiscal_note_annulment` | Bem modelada (entidade própria, `UNIQUE` de anulação ativa). |
| **Recebimento / pagamento** | `status = 'PAGO'` + `confirmed_at` (*data do agrupamento*, não do pagamento) | **Conceito sem entidade.** Não existe data de pagamento, valor pago nem meio. |
| **Extrato e movimentação bancária** | `statements` + `transactions` | Correto; `hash` único evita duplicata de importação. |
| **Recebíveis de cartão** | `cielo_*` (7 tabelas) | Bem modelado e **isolado**: sem ligação com agrupamento nem com extrato. |
| **Captura de nota por celular** | `capturas_nota_pendentes` + `dispositivos_vinculados` | Adequado. |
| **Usuário e sessão** | `users`, `refresh_tokens`, `login_*` | Adequado. |
| **Histórico de alterações de vínculo** | `combined_score_client_change_log`, `purchase_client_change_log`, `combined_score_recalculation_log` | Boa intenção; ver A-05 (lista de IDs em texto). |

### 2.2 Entidade que acumula responsabilidades: `CombinedScore`

`combined_scores` (15 colunas) é, ao mesmo tempo:

1. **Cabeçalho de fatura** (`client_id`, `total_value`, `period_*`);
2. **Título a receber** (`status`, `due_date`, `confirmed_at`);
3. **Cadastro do boleto** (`our_number`, `your_number`, `has_billet`);
4. **Cadastro da NF** (`invoice_ref`, `has_invoice`).

Evidência de que os papéis 3 e 4 não cabem em colunas, extraída da produção:

| Observação | Contagem |
| --- | --- |
| `CANCELADO` com `has_billet=1` **e** `has_invoice=1` ao mesmo tempo | 10 |
| `has_invoice=0` mas `invoice_ref` preenchido (a ref é mantida "para rastreio") | 22 |
| `has_billet=0` mas `our_number` preenchido | 23 |
| `billet_files` ACTIVE em agrupamento com `has_billet=0` | 4 |
| `your_number` repetido entre agrupamentos | 13 valores (até 16 agrupamentos cada) |
| `has_billet=1` mas sem nenhum arquivo ACTIVE em `billet_files` | 197 de 324 |
| `has_invoice=1` mas sem linha em `fiscal_note_xml_storage` | 182 de 372 |

O banco **já está usando as colunas como memória de documentos antigos** (a `invoice_ref` e o `our_number` ficam gravados depois do cancelamento "por rastreabilidade", segundo o próprio código). Isso é a definição de um conceito pedindo uma entidade: um agrupamento pode ter **várias** NFs ao longo do tempo (emissão, rejeição, cancelamento, anulação, nova emissão) e vários boletos (emissão, baixa, reemissão); o modelo só comporta **um de cada**.

### 2.3 Desnormalizações: justificadas ou não

| Item | Veredito |
| --- | --- |
| `grouped_product.code/name/price` e `invoice_products.code/name` copiados do catálogo | **Justificada** (histórico fiscal: o que foi faturado não pode mudar). Não normalizar. |
| `fiscal_note_xml_storage.client_name`, `total_value` | **Justificada como snapshot da emissão.** Evidência: 10 NF têm `client_name` diferente do cliente atual (troca de cliente permitida antes da emissão, renomeação). Manter, **mas ligar por FK**. |
| `combined_scores.total_value` (soma de `grouped_product`) | **Consistente em produção:** 0 divergências em 505. Aceitável. |
| `purchases.total` (soma dos itens) | **Consistente:** 0 divergências em 871. Aceitável. |
| `clients.last_purchase_date` | **Inconsistente.** 18 clientes ficam **1 dia** antes da última `purchase_date`; o código (`CombinedScoreClientChangeService#updateLastPurchaseDate`) usa `purchase.createdAt`, não `purchaseDate`. É ambiguidade de semântica ("data de cadastro" × "data da compra"), não corrupção. Ver C-04. |
| `fiscal_note_xml_storage.total_value` × `combined_scores.total_value` | **2 divergências de R$ 0,01** (1083,16 × 1083,15 e 1950,79 × 1950,78): arredondamento entre o total da NF e o do sistema. Ver B-08. |

### 2.4 Entidades desnecessárias ou resíduo

| Item | Evidência | Veredito |
| --- | --- | --- |
| `chat_session` | existe no banco (0 linhas, 2 `ENUM`), **sem entidade e sem uso no código** (`service/chatbot` só tem README) | Resíduo de `ddl-auto=update`. **C-06.** |
| `oauth_credential_entries` | 0 linhas, sem entidade | Resíduo provável (o armazenamento atual é `google_oauth_tokens`). **C-06.** |
| `freight_config` | 1 linha, parâmetros de uma única configuração | Adequado; garantir que seja singleton (hoje nada impede uma segunda linha). P3. |

---

## 3. Cardinalidade e participação: inventário completo

**Legenda das colunas:** *Atual* = cardinalidade implementada · *Rec.* = recomendada · *Part.* = participação do lado "N" (filho) · *Impl.* = como está implementado · *Dados* = o que a produção mostrou.

| # | Origem → Destino | Atual | Rec. | Part. | Impl. | Problema / Dados | Alteração e justificativa |
| --- | --- | --- | --- | --- | --- | --- | --- |
| **R1** | `purchases → clients` | N:1 | N:1 | ● | `@ManyToOne LAZY` + FK | Correto. | Manter. Compra sempre pertence a um cliente. |
| **R2** | `invoice_products → purchases` | N:1 | N:1 | ● | `@ManyToOne` + FK, `cascade ALL`, `orphanRemoval` | Correto. Itens são parte da compra (entidade fraca). **0 compras sem itens**. | Manter. |
| **R3** | `grouped_product → combined_scores` | N:1 | N:1 | ● | `@ManyToOne` + FK, `cascade ALL`, `orphanRemoval` | Correto: snapshot imutável da fatura. | Manter. `orphanRemoval` é aceitável porque o recálculo reconstrói os itens por desenho. |
| **R4** | `transactions → statements` | N:1 | N:1 | ● | `@ManyToOne` + FK, `cascade ALL`, `orphanRemoval` | Correto. **4 extratos sem transações**. | Manter. Ver B-10 sobre exclusão do extrato. |
| **R5** | `combined_scores → clients` | N:1 | N:1 | ● | `Long clientId`, **sem FK** | **(resolvido em 15/12/2026: os 12 agrupamentos foram reatribuídos ao cliente arquivado; 0 órfãos)** eram 12 agrupamentos apontando para clientes inexistentes (ids 10, 11, 21: 8 PAGO, 1 PAGO com NF, 1 PENDENTE, 1 CANCELADO, 1 CANCELADO_BOLETO). Clientes foram excluídos com histórico fiscal. | FK `RESTRICT` **depois** de resolver os 12 (ver B-01). Um cliente que já teve fatura nunca pode desaparecer. |
| **R6** | `purchases → combined_scores` | N:1 | N:1 (regra atual) · ou N:N com vigência | ○ | `Long combinedScoreId`, **sem FK** | **0** referências inválidas e **0** divergência de cliente (`purchase.client_id = cs.client_id` em todas). Mas **30 compras (11 agrupamentos) continuam ligadas a agrupamentos `CANCELADO*`**; **369 de 505 agrupamentos (73%) não têm compra nenhuma ligada**. | FK `RESTRICT` no lado do agrupamento. **A FK sozinha não impede apagar uma compra agrupada** (apagar o filho é permitido): isso exige regra no serviço (B-02). Decisão de negócio: ver pergunta N-01. |
| **R7** | `billet_files → combined_scores` | N:1 | N:1 (via `Boleto`) | ● | `Long`, sem FK; índice existe | **0 órfãos.** 139 arquivos; 131 ACTIVE / 8 CANCELLED. | FK `RESTRICT` (o código já apaga os filhos antes do pai). |
| **R8** | `combined_score_photo_files → combined_scores` | N:1 | N:1 | ● | `Long`, sem FK; índice existe | **(resolvido em 15/12/2026: 6 linhas apagadas, causa corrigida; falta apagar os 6 objetos no R2)** eram 6 ACTIVE sem agrupamento. | Limpar e FK `RESTRICT`. |
| **R9** | `fiscal_note_xml_storage ↔ combined_scores` | por texto (`ref` = `invoice_ref`) | **N:1** (várias NFs por agrupamento ao longo do tempo) | ○ (NF avulsa/anulação pode não ter agrupamento) | `String`, `UNIQUE(ref)`, sem FK | **19 XML ativos sem agrupamento** (17 sem explicação aparente, 2 são de anulação). 10 `client_name` divergentes (snapshot legítimo). | Coluna `combined_score_id` + FK **`ON DELETE SET NULL`** (o XML **sobrevive** à exclusão do agrupamento). Ver B-04. |
| **R10** | `fiscal_note_annulment → fiscal_note_xml_storage` | por texto (`original_ref`) | N:1 | ● | `String`, sem FK | 3 anulações; as 3 têm original e XML. `UNIQUE(original_ref, active_slot)` impede duas anulações ativas. | Ótimo uso de *slot* de unicidade. FK por `original_ref` → `fiscal_note_xml_storage(ref)` (já `UNIQUE`). P2. |
| **R11** | `tabelas_preco_cliente → clients` | N:1 | N:1 | ● | `Long`, sem FK | **0 órfãos** (4 tabelas, todas CONFIRMADA, v1). | FK `RESTRICT`: tabela de preço é evidência do que foi cobrado. |
| **R12** | `tabela_preco_cliente_itens → tabelas_preco_cliente` | N:1 | N:1 | ● | `Long`, sem FK | **0 órfãos.** Item é parte da tabela (entidade fraca). | FK `CASCADE`; mapear como `@OneToMany(cascade, orphanRemoval)` no pai. |
| **R13** | `…itens → fiscal_products` | N:1 | N:1 | ○ | `Long`, sem FK | 444 de 688 itens **sem** produto fiscal (`SEM_CORRESPONDENCIA`), 0 apontando para produto inexistente. | FK `SET NULL`. A opcionalidade é real e já usada. |
| **R14** | `cliente_produto_mapeamento → clients`, `→ fiscal_products` | N:1 ×2 (**associativa N:N Cliente×Produto**) | N:N com entidade associativa | ● ● | `Long` ×2, sem FK; `UNIQUE(cliente_id, codigo_produto_cliente)` | **0 órfãos.** Correta como entidade associativa com atributos próprios (`confirmado_em/por`). | FKs: cliente `CASCADE` (memória sem cliente perde sentido), produto `RESTRICT`. |
| **R15** | `product_box_weight_history → fiscal_products` | N:1 | N:1 | ● | `Long`, sem FK | 0 órfãos. | FK `CASCADE`. |
| **R16** | `refresh_tokens → users` | N:1 | N:1 | ● | `Long`, sem FK, índice | 0 órfãos; 535 tokens, **518 revogados**, 15 expirados — nunca purgados. | FK `CASCADE` (credencial sem dono não tem uso) + rotina de retenção. |
| **R17** | `dispositivos_vinculados → users` | N:1 | N:1 | ● | `Long`, sem FK | 0 órfãos. | FK `CASCADE`. |
| **R18** | `capturas_nota_pendentes → users`, `→ dispositivos_vinculados` | N:1 ×2 | N:1 ×2 | ● / ○ | `Long` ×2, sem FK | 0 órfãos (475 capturas). | `usuario_id` `RESTRICT`; `dispositivo_id` `SET NULL`. |
| **R19** | `*_change_log → combined_scores / purchases / clients` | N:1 | N:1 (sem FK deliberada) | ● | `Long`, sem FK | Tabelas vazias hoje (funcionalidade nova). | **Sem FK é correto aqui**: log de auditoria deve sobreviver ao objeto (mesma lógica de `login_audit_logs`). |
| **R20** | `login_audit_logs → users` | por `username` texto | sem FK | — | texto | Log append-only. | **Correto.** |
| **R21** | `cielo_alerta/recusada/recebimento_dia_venda → cielo_*` | N:1 | N:1 | ● | **FKs reais** | Correto, melhor padrão do banco. | Manter. |
| **R22** | **Transação bancária ↔ agrupamento/boleto/recebimento Cielo** | **inexistente** | N:N opcional via `Pagamento` | — | — | Conciliação não é representada: extrato, Cielo e `status=PAGO` são três "verdades" sem ligação. | Ver D-01. |
| **R23** | **Agrupamento → Pagamento** | inexistente (`status`) | 1:N | ○ | — | Não há como registrar pagamento parcial, data real de pagamento ou meio. | Ver D-01. |
| **R24** | **Agrupamento → Boleto / NotaFiscal** | colunas (1 de cada) | 1:N cada | ○ | flags | Ver seção 2.2. | A-01 / A-02. |

---

## 4. Qualidade dos mapeamentos JPA/Hibernate

### 4.1 Tabela por anotação

| Anotação | Ocorrências no código de produção | Avaliação |
| --- | --- | --- |
| `@ManyToOne` | 4: `Purchase.client`, `InvoiceProduct.purchase`, `GroupedProduct.combinedScore`, `Transaction.statement` | Todos `LAZY`, `nullable=false`, lado proprietário correto. **Nenhum `EAGER`.** |
| `@OneToMany` | 4: `Client.purchases`, `Purchase.invoiceProducts`, `CombinedScore.groupedProducts`, `Statement.transactions` | Todos `mappedBy`. Ver 4.2. |
| `@OneToOne`, `@ManyToMany` | 0 | Nenhum necessário hoje. |
| `@Embedded/@Embeddable`, `@MappedSuperclass`, `@Version` | 0 | Sem controle otimista em nenhuma entidade. |

### 4.2 Achados

| # | Achado | Veredito |
| --- | --- | --- |
| J-1 | **`Client.purchases` com `cascade = {PERSIST, MERGE}`** e `@JsonIgnore` | **Desnecessário e arriscado.** Compra não nasce nem é mesclada *através* do cliente (usa `PurchaseRepository`); a cascata só atua se alguém popular a coleção. Remover a cascata; deixar a coleção apenas se houver consulta que a use (não há). P3. |
| J-2 | **`CombinedScore.groupedProducts` com `cascade ALL + orphanRemoval`** | **Adequado** (composição). Cuidado conhecido do Hibernate: substituir a referência da lista (em vez de `clear()+addAll()`) lança `HibernateException`. O recálculo usa `rebuildGroupedProducts`; confirmar que não troca a coleção. |
| J-3 | **`Statement.transactions` com `cascade ALL + orphanRemoval`** | **Perigoso para dado financeiro**: apagar um `Statement` apaga **todas** as movimentações importadas. Hoje o backup faz exatamente isso por período (`EntityCleanupService`). Ver B-10. |
| J-4 | **`Purchase.invoiceProducts` com `orphanRemoval`** | Correto, mas junto com o item anterior: `deleteAll(compras)` apaga os itens. |
| J-5 | **Entidade com `@ManyToOne` e mesma relação como `Long` em outra** | Convenção em `package-info.java`: ID cru para "referência fraca, cross-domain". O próprio texto cita `CombinedScore.clientId` e `BilletFile.combinedScoreId` como exemplos. **Discordo para esses dois casos:** `clientId` não é fraca nem cross-domain (cliente e agrupamento são o mesmo domínio de faturamento); `BilletFile→CombinedScore` é composição. A convenção é razoável para `*_change_log` e `login_audit_logs`, e **errada para o núcleo**. |
| J-6 | **Bidirecionalidade** | Sem desincronia detectada: nenhum dos lados inversos tem método de sincronização, mas também nenhum é usado para escrita. |
| J-7 | **N+1** | `CombinedScoreMapper` não consulta repositório; `getAllClients` usa agregação. **Sem N+1 nos pontos verificados.** |
| J-8 | **Sem `@Version`** | A criação concorrente de agrupamento agora é protegida por vínculo atômico (corrigido); continua sem controle otimista nas demais entidades. |
| J-9 | **Enum `@Enumerated(STRING)` sem `columnDefinition`** | Hibernate cria `ENUM(...)` nativo em MySQL. Confirmado na produção (`combined_scores.status`, `billet_files.status`, `users.role` …). As tabelas novas (V17–V25) usam `VARCHAR`. **Padronizar em VARCHAR** (B-11). |

---

## 5. Integridade referencial no banco

### 5.1 Inventário do que o MySQL realmente garante

| Mecanismo | Quantidade em produção |
| --- | --- |
| Chaves primárias | 38 (uma por tabela, exceto 1 composta natural em `cielo_carga` que usa `estabelecimento` como PK) |
| **Chaves estrangeiras** | **8**: `purchases→clients`, `invoice_products→purchases`, `grouped_product→combined_scores`, `transactions→statements`, mais 4 em `cielo_*` |
| **`CHECK`** | **0** |
| `UNIQUE` de negócio | `clients.email`, `fiscal_products.code`, `transactions.hash`, `fiscal_note_xml_storage.ref`, `billet_files.object_key`, `refresh_tokens.token_hash`, `users.username`, `login_lockouts(identifier_type,identifier)`, `tabelas_preco_cliente(cliente,ano,mes,versao)`, `cliente_produto_mapeamento(cliente,codigo)`, `cielo_venda(...)`, `fiscal_note_annulment(...)` |
| Índices em colunas de relacionamento sem FK | existem em `billet_files`, `photo_files`, `capturas`, `refresh_tokens`, `dispositivos`, tabelas de preço; **ausentes em `combined_scores`** (só a PK) |
| Índices redundantes | `users.username` (2 únicos), `fiscal_note_xml_storage.ref` (`UNIQUE` + `idx_ref`) |

### 5.2 Verificação de dados antes de propor FKs

| Verificação | Resultado | Pode criar FK/UNIQUE agora? |
| --- | --- | --- |
| `combined_scores.client_id` sem cliente | **12** | **Não** (resolver primeiro) |
| `purchases.combined_score_id` inválido | 0 | Sim |
| `billet_files` sem agrupamento | 0 | Sim |
| `combined_score_photo_files` sem agrupamento | **0** (eram 6; limpas em 15/12/2026) | **Sim** |
| `fiscal_note_xml_storage` sem agrupamento | **19** | Só com `SET NULL`/coluna nula |
| Preços, mapeamento, histórico de peso, tokens, dispositivos, capturas sem pai | **0** | **Sim**, todas |
| `invoice_ref` duplicado | 0 | **Sim** → `UNIQUE` |
| `our_number` duplicado | 0 | **Sim** → `UNIQUE` |
| `your_number` duplicado | **13** valores | **Não** |
| `clients.document` (só dígitos) duplicado | **1 par** | Não (normalizar e resolver) |
| `CHECK (cs.total_value > 0)` | 0 violações | Sim |
| `CHECK (purchases.total > 0)` | 0 violações | Sim |
| `CHECK (due_date >= confirmed_at)` | 0 violações | Sim |
| `CHECK (grouped_product.price > 0)` | **9 violações** | **Não** (preço zero é real: bonificação). Usar `>= 0`. |

### 5.3 Ausência de FK: justificável ou deficiência?

| Relação sem FK | Justificável? | Decisão |
| --- | --- | --- |
| R5 `combined_scores→clients` | **Não.** Já houve perda (12 agrupamentos de clientes apagados). | Deficiência P0 |
| R6 `purchases→combined_scores` | Parcialmente (dado hoje íntegro) | Deficiência P1 |
| R7, R8 arquivos do agrupamento | Não | Deficiência P1 |
| R9 XML↔agrupamento | **Não** (relação por *string*; documento fiscal) | Deficiência P1 |
| R11–R18 (preços, mapeamento, usuário) | **Dados íntegros hoje**; ausência é risco, não dano | Melhoria P2 |
| R19 logs de alteração, R20 logs de login | **Sim, é correto** | Manter sem FK |

### 5.4 `ON DELETE` recomendado (ciclo de vida, não estética)

| FK | Ação | Por quê |
| --- | --- | --- |
| `combined_scores.client_id → clients` | `RESTRICT` | Cliente com fatura emitida não pode ser excluído. |
| `purchases.combined_score_id → combined_scores` | `RESTRICT` | O código já desvincula antes de excluir o agrupamento (`clearCombinedScoreId`). |
| `billet_files`, `photo_files → combined_scores` | `RESTRICT` | Código já apaga filhos antes do pai e remove os objetos do R2; `CASCADE` apagaria linhas sem apagar o objeto. |
| `fiscal_note_xml_storage.combined_score_id → combined_scores` | **`SET NULL`** | O XML tem **guarda fiscal** e precisa **sobreviver** à exclusão do agrupamento. |
| `tabela_preco_cliente_itens → tabelas_preco_cliente` | `CASCADE` | Item é parte da tabela. |
| `tabelas_preco_cliente → clients` | `RESTRICT` | Evidência do que foi cobrado. |
| `…itens.fiscal_product_id → fiscal_products` | `SET NULL` | Match é opcional. |
| `cliente_produto_mapeamento → clients` / `→ fiscal_products` | `CASCADE` / `RESTRICT` | Memória do cliente some com ele; produto referenciado não some. |
| `refresh_tokens`, `dispositivos_vinculados → users` | `CASCADE` | Credencial sem usuário não serve. |
| `capturas_nota_pendentes.usuario_id → users` | `RESTRICT`; `dispositivo_id` `SET NULL` | Autoria de captura confirmada deve ser preservada. |

`ON UPDATE`: todas as chaves são `AUTO_INCREMENT` imutáveis; `RESTRICT` (padrão) basta.

---

## 6. Ciclo de vida e consistência

### 6.1 Cenários pedidos, com evidência

| Cenário | Situação | Evidência |
| --- | --- | --- |
| **Compra excluída que já foi usada em agrupamento** | **Permitido.** `PurchaseService.deletePurchaseById` não verifica `combinedScoreId` (`updatePurchaseDate` verifica). | Código. O valor faturado sobrevive em `grouped_product` (snapshot), mas a rastreabilidade e a foto da nota por agrupamento se perdem. |
| **Agrupamento excluído que possui documentos fiscais históricos** | **Parcialmente protegido:** `hardDeleteLocally` recusa `PAGO` e `has_invoice/has_billet` ativos. **Mas** `CombinedScoreCancellationService.cancelGrouping` (fluxo atual de cancelamento) cancela a NF na Sefaz e **em seguida chama `hardDeleteLocally`**, que (com `has_invoice=false`) executa `deleteFiscalNoteXml(invoiceRef)`: **apaga a linha de `fiscal_note_xml_storage` e os objetos XML/DANFE no R2 da NF que acabou de ser cancelada.** | Código (branch de produção, arquivos idênticos ao branch de trabalho). |
| **Cliente excluído com compras/agrupamentos** | **Compras:** protegido pela FK (`purchases→clients`), com erro cru do driver. **Agrupamentos:** **desprotegido.** `deleteClient` só checa `existsById` e chama `deleteById`. | **12 agrupamentos órfãos já existem** (clientes 10, 11, 21). |
| **Documento cancelado que perde o histórico** | **Sim, em duas formas:** (a) cancelamento atual apaga o XML (acima); (b) o XML de NF cancelada **não é marcado como cancelado**: `fiscal_note_xml_storage.status` está **`ACTIVE` em 218 de 218 linhas**, inclusive em 25 NF de agrupamentos `CANCELADO*`. | Consulta de produção. O campo `FileStatus.CANCELLED` existe, mas nunca é gravado para XML fiscal. |
| **Entidade filha sem pai** | 12 agrupamentos sem cliente; 6 fotos sem agrupamento; 19 XML sem agrupamento. | Consultas de integridade. |
| **Compra presa a agrupamento cancelado** | **30 compras** (11 agrupamentos `CANCELADO`/`CANCELADO_BOLETO`) mantêm `combined_score_id`. O comentário do código diz que "um agrupamento cancelado/excluído limpa esse campo", mas só a **exclusão** (`hardDeleteLocally`) limpa; os cancelamentos **legados** (status sem exclusão) não limparam. Essas compras **não podem entrar em novo agrupamento**. | Consulta + `CombinedScoreService.createCombinedScore` (recusa compra com `combinedScoreId != null`). |
| **Alteração que deixa os dois lados inconsistentes** | `has_invoice`/`has_billet`/`status` (10 `CANCELADO` com os dois flags; 4 boletos ACTIVE com `has_billet=0`). | Consulta. |
| **Operação concorrente: duplicidade/associação inválida** | **Criação de agrupamento sem trava** (`createCombinedScore` lê compras, filtra `combinedScoreId==null` e grava; não há `FOR UPDATE` nem `@Version`). O recálculo **sim** trava as compras candidatas (`findRecalculationCandidatesForUpdate`) e o agrupamento: **a criação ficou como a única entrada sem proteção.** **Não há evidência de ocorrência**: 0 compras em dois agrupamentos (impossível pelo modelo atual: um só campo) e 0 divergência de cliente. | Código + consulta. |

### 6.2 O que pode e o que não pode ser excluído

| Dado | Pode ser excluído? | Mecanismo recomendado |
| --- | --- | --- |
| Compra **sem** agrupamento | Sim | Exclusão física (já é) |
| Compra **com** agrupamento ativo | **Não** | Bloquear no serviço; desvincular antes (recálculo já faz) |
| Agrupamento **sem** documento emitido jamais | Sim | Exclusão física (já é) |
| Agrupamento **com** NF/boleto no histórico | **Não fisicamente** | Cancelamento lógico (`status=CANCELADO`, mantém linha, XML e vínculos) |
| **XML/DANFE de NF** (ativa, cancelada ou anulada) | **Não** | `status` próprio no registro; nunca em rotina de exclusão (obrigação fiscal; **o prazo exato deve ser confirmado com a contabilidade**, não pesquisei a legislação) |
| Cliente com fatura/compra | **Não** | Inativação (`ativo=false`), nunca `DELETE` |
| Cliente sem nenhum vínculo | Sim | — |
| Tabela de preço CONFIRMADA | **Não** | Versionamento (já existe) |
| Extrato e transações | Depende da política de backup | **Pergunta N-04** |
| Tokens revogados/expirados | Sim, deveriam ser purgados | Retenção (518 de 535 revogados) |
| Logs de login | Sim, por retenção | — |

### 6.3 Histórico de alterações dos relacionamentos

A equipe **já percebeu a necessidade** e criou 3 tabelas de log (V19–V23): troca de cliente do agrupamento, troca de cliente da compra e recálculo. A decisão é correta (trilha em tabela própria). Dois pontos:

1. `combined_score_recalculation_log.added_purchase_ids` / `removed_purchase_ids` são **listas em `TEXT`** — atributo multivalorado (viola 1FN). É um relacionamento N:N compra×agrupamento escrito como texto. Para auditoria humana serve; **para consulta** ("em quais agrupamentos a compra X já esteve?") **não serve**. Ver A-05.
2. **Não há histórico de transições de `status`** do agrupamento (quem, quando, de/para). Para fatura/título com obrigação fiscal é a lacuna mais relevante de auditoria. Ver C-05.

---

## 7. Avaliação por domínio

### 7.1 Clientes e compras

| Tema | Avaliação |
| --- | --- |
| `Client`→`Purchase` (R1) | **Correto** e a única relação com FK real e `ON DELETE RESTRICT` implícito. Protege contra exclusão de cliente com compras. |
| Compra → itens (R2) | **Correto.** 0 compras sem itens; `purchases.total` bate com os itens em 100% dos casos. |
| Histórico de troca de cliente | **Bem resolvido** em V19–V22: só permitido em agrupamento sem documentos, com `FOR UPDATE`, transação única, **repreço pela tabela do novo cliente** e log. |
| Exclusão de cliente | **Corrigido**: `deleteClient` apenas inativa o cliente (os 12 órfãos antigos foram reatribuídos, B-01). |
| `clients.document` | String **com máscara** (21 CNPJ de 18 caracteres, 6 CPF de 14). 1 par duplicado após remover máscara. Normalizar e validar. |
| `clients.email` | `UNIQUE`, nulo permitido (17 nulos). Correto. |

### 7.2 Agrupamentos e faturamento

| Tema | Avaliação |
| --- | --- |
| `Purchase`↔`CombinedScore` | N:1 opcional correto para a regra "uma compra, no máximo um agrupamento *ativo*". Falta (a) FK, (b) liberar compras de agrupamento cancelado, (c) histórico de pertencimento. |
| `CombinedScore`→`GroupedProduct` | **Correto e consistente** (0 divergências de total; 1 item com `total_value ≠ price×qty`, por escala de 4 casas). |
| Responsabilidades | Seção 2.2: quatro papéis em uma linha. |
| Consistência dos totais | **Excelente** (0 divergências). |
| Consistência dos estados | **Fraca**: `status` + dois flags + três textos, sem restrição. 10 cancelados com os dois flags, 4 boletos ativos com `has_billet=0`. |
| Boletos, NF e arquivos | **Mal representados** (A-01/A-02): 49% das NF ativas sem XML local, 61% dos boletos ativos sem PDF local. O histórico de documentos **começou a ser guardado só em maio/2026 (XML) e julho/2026 (boleto)**: `xml_storage.issued_at` mínimo 16/05/2026; `billet_files.created_at` mínimo 19/07/2026. **Os documentos anteriores não têm registro local** (dependem do provedor: Focus NFe, Sicoob). |

### 7.3 Documentos fiscais

| Tema | Avaliação |
| --- | --- |
| Agrupamento ↔ XML | Por *string* (`ref`); 19 XML sem agrupamento; sem FK; **cardinalidade real N:1 não representada** (NF rejeitada → `clearInvoiceAfterRejection` apaga a ref; a tentativa some). |
| Identificação | `ref` (UUID de nossa autoria) `UNIQUE`: **bom**. 0 duplicatas. |
| Emissão, cancelamento, **substituição** | Emissão e anulação (V25) são entidades/linhas; **cancelamento não é registrado como evento** (só desliga `has_invoice`). |
| Preservação | **Fluxo atual de cancelamento apaga o XML** (6.1). `status` do XML nunca vira CANCELLED. |
| Banco × R2 | 218 XMLs: **72 sem `object_key`** (ainda só no banco, `LONGTEXT`) e 71 com `xml_content` no banco: dois locais de verdade. 19 de 21 extratos também ainda em `LONGBLOB`. |
| Total fiscal × sistema | 2 divergências de R$ 0,01 (B-08). |

### 7.4 Tabelas de preço

**É a parte mais bem modelada do banco.** Versão + competência + vigência com `UNIQUE (cliente, ano, mês, versão)`, itens com `preco NULL` com semântica ("não cotado ≠ 0"), `status_match` explícito, memória de de/para como entidade associativa com `UNIQUE (cliente, codigo)`. Todos os relacionamentos hoje **íntegros** (0 órfãos); falta apenas formalizar as 6 FKs (R11–R15) e `CHECK (vigencia_inicio <= vigencia_fim)`. Observação: 444 de 688 itens sem correspondência fiscal é dado, não defeito.

### 7.5 Extratos e movimentações financeiras

| Tema | Avaliação |
| --- | --- |
| `Statement`→`Transaction` | Correto; `cascade ALL` é perigoso (J-3). |
| Duplicidade | `hash` único; **16 grupos (33 linhas)** com mesma data, valor, histórico, documento e tipo e `hash` distinto. **Pode ser legítimo** (dois PIX iguais no mesmo dia) ou duplicata de importação PDF×API; **não é determinável só pelos dados.** Verificar manualmente. |
| `statements.origin` | **19 de 21 `NULL`** (jan–jul/2026). A V7 (backfill) estava **abaixo da `baseline-version=11`** e foi *pulada*. A entidade declara default `PDF_UPLOAD`; o banco não. |
| Transação ↔ recebimento ↔ agrupamento | **Inexistente.** Três registros do mesmo fato econômico sem ligação: `transactions` (banco), `cielo_recebimento`/`cielo_venda` (cartão), `combined_scores.status='PAGO'` (faturamento). |
| Conceitos que deveriam ser entidades | **`Pagamento`** (D-01). `Category` de transação como enum Java (aceitável hoje; sem evidência de que o negócio queira criar categorias). |
| Convenção de dinheiro | `transactions`/faturamento em `DECIMAL(15,2)`; `cielo_*` em **centavos `BIGINT`**: duas convenções. |

### 7.6 Usuários e dispositivos

| Tema | Avaliação |
| --- | --- |
| `users`→`refresh_tokens`/`dispositivos`/`capturas` | Dados íntegros (0 órfãos), **sem FK**. |
| Exclusão e segurança | Tokens e dispositivos devem morrer com o usuário (`CASCADE`); capturas confirmadas **não** (`RESTRICT`), pois documentam a autoria. |
| Retenção | 518/535 tokens revogados nunca purgados; sem impacto agora, crescimento ilimitado. |
| Duplicidade de índice | `users.username` com dois `UNIQUE` equivalentes (`uk_users_username` + gerado pelo Hibernate). |

---

## 8. Diagramas entidade-relacionamento

### 8.1 Estado atual (produção, V25)

`||--o{` = FK real. `}o..||` = relação existe no negócio, **sem FK** (ID cru ou texto). Participação: `||` obrigatória, `|o`/`o{` opcional.

```mermaid
erDiagram
  CLIENTS ||--o{ PURCHASES : "FK client_id"
  PURCHASES ||--|{ INVOICE_PRODUCTS : "FK purchase_id"
  CLIENTS ||..o{ COMBINED_SCORES : "client_id SEM FK (12 orfaos)"
  COMBINED_SCORES |o..o{ PURCHASES : "combined_score_id SEM FK"
  COMBINED_SCORES ||--|{ GROUPED_PRODUCT : "FK combined_score_id"
  COMBINED_SCORES ||..o{ BILLET_FILES : "SEM FK"
  COMBINED_SCORES ||..o{ COMBINED_SCORE_PHOTO_FILES : "SEM FK (6 orfaos)"
  COMBINED_SCORES |o..o| FISCAL_NOTE_XML_STORAGE : "invoice_ref = ref (texto)"
  FISCAL_NOTE_XML_STORAGE |o..o{ FISCAL_NOTE_ANNULMENT : "original_ref (texto)"
  STATEMENTS ||--o{ TRANSACTIONS : "FK statement_id"
  CLIENTS ||..o{ TABELAS_PRECO_CLIENTE : "SEM FK"
  TABELAS_PRECO_CLIENTE ||..|{ TABELA_PRECO_CLIENTE_ITENS : "SEM FK"
  FISCAL_PRODUCTS |o..o{ TABELA_PRECO_CLIENTE_ITENS : "SEM FK"
  CLIENTS ||..o{ CLIENTE_PRODUTO_MAPEAMENTO : "SEM FK"
  FISCAL_PRODUCTS ||..o{ CLIENTE_PRODUTO_MAPEAMENTO : "SEM FK"
  FISCAL_PRODUCTS ||..o{ PRODUCT_BOX_WEIGHT_HISTORY : "SEM FK"
  USERS ||..o{ REFRESH_TOKENS : "SEM FK"
  USERS ||..o{ DISPOSITIVOS_VINCULADOS : "SEM FK"
  USERS ||..o{ CAPTURAS_NOTA_PENDENTES : "SEM FK"
  CIELO_VENDA ||--o{ CIELO_ALERTA : "FK"
  CIELO_VENDA ||--o| CIELO_RECUSADA : "FK"
  CIELO_RECEBIMENTO ||--o{ CIELO_RECEBIMENTO_DIA_VENDA : "FK"
```

### 8.2 Estado recomendado

Justificativa de cada mudança entre parênteses (regra de negócio ou evidência). `*` = mudança em relação ao atual.

```mermaid
erDiagram
  CLIENTS ||--o{ PURCHASES : "RESTRICT"
  PURCHASES ||--|{ INVOICE_PRODUCTS : "CASCADE"
  CLIENTS ||--o{ COMBINED_SCORES : "* FK RESTRICT (cliente com fatura nao some)"
  COMBINED_SCORES |o--o{ PURCHASES : "* FK RESTRICT; compra de agrupamento cancelado e liberada"
  COMBINED_SCORES ||--|{ GROUPED_PRODUCT : "CASCADE (snapshot)"
  COMBINED_SCORES ||--o{ BOLETO : "* NOVA entidade (1:N: reemissao/baixa)"
  COMBINED_SCORES ||--o{ NOTA_FISCAL : "* NOVA entidade (1:N: rejeitada/cancelada/reemitida)"
  COMBINED_SCORES ||--o{ COMBINED_SCORE_PHOTO_FILES : "* FK RESTRICT"
  BOLETO ||--o{ BILLET_FILES : "* PDF do boleto"
  NOTA_FISCAL |o--o{ FISCAL_NOTE_ANNULMENT : "* FK por ref"
  NOTA_FISCAL ||--o{ FISCAL_NOTE_XML_STORAGE : "* FK SET NULL (XML sobrevive)"
  COMBINED_SCORES ||--o{ STATUS_HISTORY : "* trilha de transicoes"
  COMBINED_SCORES ||--o{ PAGAMENTO : "* D-01 (quando houver parcial/conciliacao)"
  PAGAMENTO }o--o| TRANSACTIONS : "* conciliacao opcional"
  PAGAMENTO }o--o| CIELO_RECEBIMENTO : "* conciliacao opcional"
  STATEMENTS ||--o{ TRANSACTIONS : "FK (sem cascade ALL)"
  CLIENTS ||--o{ TABELAS_PRECO_CLIENTE : "* FK RESTRICT"
  TABELAS_PRECO_CLIENTE ||--|{ TABELA_PRECO_CLIENTE_ITENS : "* FK CASCADE"
  FISCAL_PRODUCTS |o--o{ TABELA_PRECO_CLIENTE_ITENS : "* FK SET NULL"
  CLIENTS ||--o{ CLIENTE_PRODUTO_MAPEAMENTO : "* FK CASCADE"
  FISCAL_PRODUCTS ||--o{ CLIENTE_PRODUTO_MAPEAMENTO : "* FK RESTRICT"
  USERS ||--o{ REFRESH_TOKENS : "* FK CASCADE"
  USERS ||--o{ DISPOSITIVOS_VINCULADOS : "* FK CASCADE"
  USERS ||--o{ CAPTURAS_NOTA_PENDENTES : "* FK RESTRICT"
```

**Justificativas (regra de negócio, não estética):**

| Mudança | Regra de negócio que a sustenta |
| --- | --- |
| `Cliente 1—N CombinedScore` com FK `RESTRICT` | A fatura é documento financeiro/fiscal de **um cliente**; excluir o cliente apagaria o destinatário de documentos emitidos. **Já ocorreu 12 vezes.** |
| `CombinedScore 1—N Boleto` e `1—N NotaFiscal` | O código **já trata** reemissão de boleto e nova tentativa de NF (reconciliação por `ref`/`seuNumero`, `clearInvoiceAfterRejection`); o modelo só guarda a última. |
| `NotaFiscal 1—N XmlStorage` com `SET NULL` | XML tem guarda fiscal e o fluxo de cancelamento **exclui** o agrupamento. |
| `StatusHistory` | O sistema já audita troca de cliente e recálculo; a transição de status é o evento mais sensível e não é auditada. |
| `Pagamento` (D-01) | **Só** quando o negócio pedir pagamento parcial, conciliação ou meio de pagamento. Hoje `PAGO` basta. Mostrado porque define o destino do modelo. |
| Compra de agrupamento cancelado liberada | 30 compras estão impedidas de ser refaturadas. |
| Sem FK nos `*_change_log` e `login_audit_logs` (omitidos) | Logs de auditoria devem sobreviver ao objeto. |

---

## 9. Achados detalhados

Formato exigido. Grupos: **A** modelagem incorreta · **B** integridade deficiente · **C** melhorias estruturais · **D** evoluções futuras.

---

### Grupo A — Modelagem incorreta

#### A-01 · Boleto não é uma entidade · **P2**
| Campo | Conteúdo |
| --- | --- |
| Problema | O boleto é representado por colunas (`our_number`, `your_number`, `has_billet`) no agrupamento e por um arquivo (`billet_files`). Só cabe um boleto "atual". |
| Entidades | `CombinedScore`, `BilletFile` |
| Evidência | `combined_scores` (DDL de produção); `CombinedScoreRepository.findAllByYourNumber` retorna `List` "porque não é único" (comentário no código); consultas: 13 `your_number` repetidos (máx. 16), 23 agrupamentos `has_billet=0` com `our_number` preenchido, 4 boletos ACTIVE com `has_billet=0`, 197 `has_billet=1` sem arquivo ACTIVE |
| Situação atual | 1 boleto por agrupamento; boleto cancelado deixa o número gravado como memória |
| Recomendação | Tabela `boletos(id, combined_score_id FK, nosso_numero, seu_numero, status, vencimento, valor, criado_em, cancelado_em)`; `billet_files` passa a apontar para `boletos`. `has_billet` vira consulta. Aplicar **expand/contract** |
| Justificativa | Reemissão, baixa e cancelamento são eventos reais do negócio (`SicoobOpenBilletReconciler`) |
| Impacto se não corrigir | Perda de histórico de boletos; conciliação ambígua (`your_number` repetido); flags divergentes |
| Risco da alteração | **Alto** (toca emissão, cancelamento e reconciliação) |

#### A-02 · Nota fiscal não é uma entidade; ligação por texto · **P1**
| Campo | Conteúdo |
| --- | --- |
| Problema | NF representada por `invoice_ref`/`has_invoice` em `combined_scores` e por `fiscal_note_xml_storage` ligado por *string*. Tentativas rejeitadas desaparecem. |
| Entidades | `CombinedScore`, `FiscalNoteXmlStorage`, `FiscalNoteAnnulment` |
| Evidência | `fiscal_note_xml_storage.ref UNIQUE` sem `combined_score_id`; `CombinedScoreService.clearInvoiceAfterRejection` apaga `invoice_ref`; 19 XML sem agrupamento; 22 agrupamentos com `has_invoice=0` e `invoice_ref` preenchido; 182 de 372 NF ativas sem linha de XML |
| Situação atual | 1 NF "viva" por agrupamento; ligação frágil |
| Recomendação | Passo 1 (barato, aditivo): coluna `combined_score_id` em `fiscal_note_xml_storage` (FK `SET NULL`) preenchida por *backfill* a partir de `invoice_ref`. Passo 2 (quando A-01 for feito): `notas_fiscais` com status |
| Justificativa | NF é o documento de maior obrigação do sistema; a relação precisa ser consultável e preservada |
| Impacto | Dificuldade de provar a NF de uma fatura; tentativa rejeitada sem rastro |
| Risco | Passo 1 **baixo**; passo 2 **alto** |

#### A-03 · Estado do agrupamento: métodos de domínio criados; falta separar o estado por documento · **P2 → parcial**
| Campo | Conteúdo |
| --- | --- |
| Problema | `status ∈ {PENDENTE, PAGO, CANCELADO, CANCELADO_BOLETO, CANCELADO_NOTA_FISCAL}` mistura (a) estado de pagamento e (b) qual documento foi cancelado; some-se `has_billet`, `has_invoice`. Nada impede combinações impossíveis. |
| Entidades | `CombinedScore` |
| Evidência | Distribuição em produção: `CANCELADO` com `has_billet=1` e `has_invoice=1` (10); `CANCELADO_BOLETO` com `has_invoice=1` sem boleto (8); `updateStatus(id, status)` altera só o status |
| Situação atual | 3 campos independentes e 6 serviços que os alteram |
| Recomendação | **Passo barato primeiro:** métodos de domínio (`registrarBoleto`, `cancelarBoleto`, `registrarNota`, `confirmarPagamento`) em `CombinedScore` e esconder os setters. Depois, com A-01/A-02, o estado de cada documento sai do agrupamento |
| Justificativa | A regra "status e flags andam juntos" existe em comentários, não em código ou banco |
| Impacto | Divergências como as 10+8+4 acima continuam surgindo |
| Risco | Passo 1 **baixo** |

#### A-04 · Status do XML fiscal: gravação corrigida, histórico parcial · **P1 → parcial**
| Campo | Conteúdo |
| --- | --- |
| Problema | `fiscal_note_xml_storage.status` era `ACTIVE` em 218 de 218 linhas. **15/12/2026:** o cancelamento já grava `CANCELLED` (inclusive sem objeto no R2) e 9 NF certamente canceladas foram marcadas. **Atenção:** das 25 NF de agrupamentos `CANCELADO*`, só 9 são certamente canceladas; as 8 de `CANCELADO_BOLETO` seguem **válidas** e as 8 de `CANCELADO` com `has_invoice = 1` dependem da Focus NFe |
| Entidades | `FiscalNoteXmlStorage`, enum `FileStatus` (`ACTIVE`, `CANCELLED`) |
| Evidência | Consulta de produção; nenhum código grava `CANCELLED` em XML fiscal |
| Situação atual | O campo existe e não informa nada |
| Recomendação | Estado próprio da NF (`AUTORIZADA`, `CANCELADA`, `ANULADA`, `REJEITADA`) gravado no cancelamento/anulação; `FileStatus` fica para arquivos descartáveis |
| Justificativa | Distinguir NF válida de cancelada é a pergunta fiscal mais básica |
| Impacto | Relatório fiscal baseado nessa coluna incluiria NFs canceladas como válidas |
| Risco | **Baixo** (preencher a coluna e `UPDATE` das já canceladas a partir do status do agrupamento/anulação) |

#### A-05 · Pertencimento compra × agrupamento sem histórico (N:N escrito como texto) · **P3, depende de decisão do negócio**
| Campo | Conteúdo |
| --- | --- |
| Problema | O histórico "esta compra já esteve neste agrupamento" só existe como lista de IDs em `TEXT` (`combined_score_recalculation_log`), fora de qualquer consulta |
| Entidades | `Purchase`, `CombinedScore`, `CombinedScoreRecalculationLog` |
| Evidência | `added_purchase_ids TEXT`, `removed_purchase_ids TEXT` (DDL de produção); 369/505 agrupamentos sem compra ligada |
| Situação atual | N:1 opcional + log textual |
| Recomendação | **Não mudar sem a resposta N-01.** Se compras forem refaturáveis com histórico: `combined_score_purchases(combined_score_id, purchase_id, vinculado_em, desvinculado_em)` e `purchase_id` `RESTRICT` (impede também apagar compra agrupada) |
| Justificativa | 1FN: multivalorado deve virar tabela |
| Impacto | Sem rastreio consultável do pertencimento |
| Risco | **Médio** |

---

### Grupo B — Integridade deficiente

#### B-04 · XML↔agrupamento: vínculo por id criado; restam 3 sem vínculo · **P1 → quase resolvido**
| Campo | Conteúdo |
| --- | --- |
| Problema | Relação por *string*; sem garantia de existência do agrupamento |
| Entidades | `FiscalNoteXmlStorage`, `CombinedScore` |
| Evidência | Eram 19 XMLs sem `invoice_ref` correspondente. **Resolvido em 15/12/2026:** 15 eram emissões anteriores (reemitidas) do mesmo agrupamento + a NF-1210 (agrupamento 527), todas ligadas por `combined_score_id`. **Restam 3:** NF-1044 (ROCA, R$ 270, sem explicação) e as 2 anulações (NF-1216/1217). **Risco fiscal em aberto:** as NF reemitidas podem estar em duplicidade na Sefaz; conferir na Focus NFe |
| Situação atual | XML solto |
| Recomendação | Confirmar a situação das 16 reemitidas na Focus NFe; decidir o destino da NF-1044 |
| Justificativa | Todo documento fiscal deve ser rastreável a uma fatura (ou marcado explicitamente como avulso) |
| Impacto | Documentos fiscais fora de qualquer relatório por agrupamento |
| Risco | **Baixo** (coluna nula, backfill) |

#### B-08 · Total fiscal diverge do total do sistema em R$ 0,01 · **P2**
| Campo | Conteúdo |
| --- | --- |
| Evidência | 2 NF: 1083,16 × 1083,15 (PENDENTE) e 1950,79 × 1950,78 (CANCELADO). `grouped_product.total_value` com 4 casas; `combined_scores.total_value` com 2. |
| Problema | Regra de arredondamento não definida de forma única |
| Recomendação | Definir **onde** arredonda (por item ou no total), aplicar a mesma regra ao boleto e à NF, cobrir com teste |
| Impacto | Conciliação por valor exato falha em centavos; risco em boleto×NF×extrato |
| Risco | **Médio** (não alterar dados já emitidos) |

#### B-09 · Duplicidade de identificadores externos · **P1 → só `your_number` pendente**
| Campo | Conteúdo |
| --- | --- |
| Evidência | `invoice_ref`: 0 dup.; `our_number`: 0 dup. → **`UNIQUE` pode ser criado agora**. `your_number`: **13 valores repetidos** (32 PAGO, 7 CANCELADO, 4 CANCELADO_BOLETO, 3 PENDENTE, 1 CANCELADO_NOTA_FISCAL), até 16 agrupamentos com o mesmo número. `clients.document` normalizado: 1 par duplicado |
| Recomendação | `UNIQUE` em `invoice_ref` e `our_number`. Para `your_number`, entender a origem (reemissão sem limpar número; contador reiniciado?) **antes** de qualquer restrição. Normalizar `document` |
| Impacto | `findAllByYourNumber` pode devolver agrupamentos errados em reconciliação; cancelar por `seuNumero` pode afetar vários agrupamentos |
| Risco | `UNIQUE` **baixo**; `your_number` **médio** |

--- | --- |
| Evidência | `ENUM(...)` em `combined_scores.status`, `billet_files.status`, `fiscal_note_xml_storage.status`, `statements.bank/origin`, `users.role`, `capturas_nota_pendentes.status`, `login_*`, `products.temperature_category`, `transactions.transaction_type`. A V15 documenta que o `ddl-auto=update` **nunca altera** a lista de um `ENUM` existente (causa de V9, V12–V14 não terem efeito) |
| Recomendação | Converter para `VARCHAR(n)` (padrão já adotado em `transactions.category`, `tabelas_preco_cliente.status`, `cielo_*`, `fiscal_note_annulment`) |
| Impacto | Cada valor novo de enum exige `ALTER` manual; hoje funciona porque alguém ajustou a lista de `combined_scores.status` |
| Risco | **Baixo** (`ALTER` em tabelas pequenas) |

---

### Grupo C — Melhorias estruturais

| ID | Achado | Evidência | Recomendação | Risco | Prio. |
| --- | --- | --- | --- | --- | --- |
| **C-01** | **Hibernate e Flyway escrevem o esquema juntos** | **Parcial (Fase F, 15/12/2026):** produção em `ddl-auto=validate` (verificado contra cópia do esquema real); esquema versionado em `schema-producao-2026-12-15.sql`. Falta: `validate` em `hml`/`local`, baseline para banco vazio (V23 sem guarda) e remover as guardas `INFORMATION_SCHEMA` | Rodar `SchemaValidationTest` contra o esquema de cada ambiente | Médio | P1 |
| **C-02** | **`combined_scores` sem índices** | **Resolvido (V30/V34/V36):** `client_id` (FK), `invoice_ref` e `our_number` (UNIQUE), `(status, due_date)` e `your_number` | — | — | — |
| **C-03** | **`clients.address` composto em texto** | `ClientAddressParser` reinterpreta o texto | Estruturar só se frete/NF exigirem; exige parse e conferência | Médio | P3 |
| **C-04** | **`last_purchase_date` ambíguo** | 18 clientes 1 dia antes da última `purchase_date`; código usa `createdAt` | Definir a semântica ("data da compra") e recalcular; ou calcular sob demanda | Baixo | P3 |
| **C-05** | **Histórico de transições de status** | **Resolvido (V37 + eventos de domínio)**: de, para, quando, quem e por quê. Só registra do deploy em diante; o passado ficou como linha inicial | — | — | — |
| **C-06** | **Tabelas residuais** | `chat_session` (0 linhas), `oauth_credential_entries` (0 linhas) sem entidade | Confirmar que não são usadas e removê-las numa migration | Baixo | P3 |
| **C-07** | **Índices redundantes** | **Resolvido (V36)** | — | — | — |
| **C-08** | **Legado binário coexistindo com R2** | **Migrador pronto (H4), execução pendente:** 71 XMLs de NF e 19 PDFs de extrato só existem no banco. O código de leitura já prefere o R2. `google_oauth_tokens.encrypted_value` (LONGBLOB) é legítimo e fica | Rodar o migrador em produção e depois remover as colunas legadas | Médio | P2 |
| **C-09** | **Extratos com `origin` nulo** | **Resolvido na V28** (19 linhas preenchidas com `PDF_UPLOAD`; coluna `NOT NULL`) | — | — | — |
| **C-10** | **Retenção de tokens** | 518/535 revogados, nunca purgados | Rotina de purga + FK `CASCADE` | Baixo | P3 |
| **C-11** | **Duas convenções monetárias** | `cielo_*` em centavos `BIGINT`; resto em `DECIMAL(15,2)` | Documentar a convenção para o que for criado; **não converter** o existente | Baixo | P3 |
| **C-12** | **Auditoria de timestamps repetida em ~20 entidades** | Nenhum `@MappedSuperclass` | `@MappedSuperclass` de auditoria (sem mudança de esquema) | Baixo | P3 |
| **C-13** | **Diagramas ER desatualizados** | `Artefatos/Modelagem/*.svg` (12/11/2025) ainda mostra `chat_session` e `decimal(38,2)`; faltam V19–V25 | Regenerar depois de C-01 | Baixo | P3 |
| **C-14** | **Cascatas questionáveis** | J-1 (`Client.purchases`), J-3 (`Statement.transactions`) | Remover/restringir | Baixo | P3 |
| **C-15** | **Privilégios de acesso ao banco** | O acesso usado para esta auditoria tinha privilégios administrativos amplos (além do necessário para leitura) | Conta de aplicação mínima + conta somente leitura para diagnóstico; **trocar a credencial administrativa** depois do uso | Baixo | P1 |

---

### Grupo D — Evoluções futuras (não são defeitos)

| ID | Conceito | Gatilho para criar | Esboço | Prio. |
| --- | --- | --- | --- | --- |
| **D-01** | **`Pagamento`** (liquidação) com FK opcional para `transactions` e `cielo_recebimento` | Primeiro requisito de: pagamento parcial, meio de pagamento, **conciliação automática** ou relatório de recebíveis | `pagamentos(combined_score_id FK, valor, pago_em, meio, origem, transaction_id NULL, cielo_recebimento_id NULL)`; `PAGO` passa a ser derivável | P3 |
| **D-02** | **Ponte Cielo × faturamento × extrato** | Conciliação de cartão | Via D-01 | P3 |
| **D-03** | **Estabelecimento** (multi-loja) | Só se o negócio confirmar. Hoje só `cielo_*` carrega `estabelecimento`; o resto não tem | Não antecipar | P3 |
| **D-04** | **Tabela de domínio para `Transaction.category`** | Se o negócio quiser criar categorias | Hoje é enum Java; sem evidência | P3 |
| **D-05** | **`public_id` (UUID) em entidades expostas** | Se IDs sequenciais forem expostos sem sessão autenticada (não verificado) | — | P3 |

---

## 10. Ordem de correção (dependências e riscos)

```mermaid
flowchart TD
  A0[0. Revisar acessos ao banco: trocar credencial administrativa + conta somente leitura C-15] --> A1
  A1[1. Parar o dano em codigo: FEITO<br/>B-01 B-03 B-02 B-06] --> A2
  A2[2. Investigar e limpar: FEITO: 12 clientes, 6 fotos e 16 XML ligados. Falta Focus NFe e NF-1044<br/>B-04 B-01 6.1] --> A3
  A3[3. Limpeza revisada dos dados] --> A4
  A4[4. Teste de integracao MySQL+Flyway+validate C-01] --> A5
  A5[5. Baseline Flyway, ddl-auto=validate, ENUM para VARCHAR, backfill origin C-01 B-11 C-09] --> A6
  A6[6. FKs por contexto + UNIQUE invoice_ref/our_number + CHECK + indices B-05 B-07 B-09 C-02] --> A7
  A7[7. Status do XML, historico de status, metodos de dominio A-04 C-05 A-03] --> A8
  A8[8. Boleto e NotaFiscal como entidades, expand/contract A-01 A-02] --> A9
  A9[9. Pagamento e conciliacao quando houver necessidade D-01]
```

| Etapa | Pode começar | Por que nessa ordem |
| --- | --- | --- |
| **0–1 (P0)** | **1 já feito**; falta 0 | Os serviços já param a perda de dado e o apagamento de XML. |
| **2–3** | Em paralelo a 1 | **Nenhuma FK pode ser criada antes**: 12, 6 e 19 linhas violariam. Exige decisão do negócio (N-01..N-03). |
| **4** | Em paralelo | É o que permite alterar o esquema com segurança (a história V9–V15 mostra o custo de não ter). |
| **5–6** | Depois de 3 e 4 | Governança primeiro (o `ddl-auto=update` pode desfazer ou competir com as FKs); constraints só sobre dados já limpos. |
| **7** | Depois de 6 | Centralizar transições é pré-requisito do histórico de status. |
| **8** | Depois de 7 | Maior risco; só quando 6 e 7 estiverem estáveis; usar expand/contract. |
| **9** | Sob demanda | Não tem gatilho hoje. |

---

## 11. Decisões que dependem do negócio

| # | Pergunta | Decide |
| --- | --- | --- |
| **N-02** | *(decidido e executado em 15/12/2026)* | — |
| **N-03** | As 17 NF sem agrupamento são notas avulsas legítimas? E as 182 NF ativas sem XML local (anteriores a maio/2026): o provedor (Focus NFe) é a guarda oficial? | B-04, A-02 |
| **N-05** | Prazo de guarda do XML de NF cancelada e da anulada, e quem responde por ele | B-03 |
| **N-07** | `your_number` repetido: é regra do Sicoob (reutilização) ou defeito de reemissão? | B-09 |
| **N-08** | Haverá pagamento parcial, outros meios ou conciliação automática? | D-01 |
| **N-09** | Os 16 grupos de transações iguais com `hash` diferente são lançamentos legítimos ou duplicatas de importação? | 7.5 |
| **N-10** | A "data da última compra" do cliente é a data **da compra** ou do **cadastro**? | C-04 |

---

## 12. Correções às análises anteriores (transparência)

| Afirmação anterior | Situação após esta auditoria |
| --- | --- |
| "Esquema sem `@Version`/controle de concorrência no agrupamento" | **Parcialmente incorreta.** Recálculo, troca de cliente e emissão **travam** (`FOR UPDATE`); só a **criação** não. |
| "Hard delete apaga NF ativa" | **Não:** o hard delete recusa documento ativo. O problema é o XML da NF **cancelada** (B-03), agravado porque o fluxo de cancelamento atual **termina** em hard delete. |
| "Basta uma FK `purchases.combined_score_id` para proteger compra agrupada" | **Incorreta:** a FK protege o agrupamento, não a compra. Exige regra no serviço ou tabela associativa (B-02). |
| "Clientes: 22 existem; ids 1–32" (Avaliação independente, tabela 1.5) | **Imprecisa:** os 22 vinham de estimativa do `information_schema`. **Existem 27 clientes**; ausentes: 10, 11, 21 (12 agrupamentos). |
| "`purchase_date` poderia ser `DATE`" | **Retirada:** 871/871 compras têm hora. Manter `DATETIME`. |
| "Cartão/adquirente não suportado" | **Incorreta para produção:** o módulo Cielo existe (V24), com FKs e `UNIQUE`; falta a ponte com faturamento/extrato. |
| "Compra em dois agrupamentos já ocorre" | **Sem evidência**: o modelo atual (uma coluna) torna isso inobservável; só o risco foi demonstrado (B-06). |

---

## 13. Limitações desta auditoria

- **Homologação** não foi consultada; só produção.
- **Dados de desempenho** (tempo de consulta, `EXPLAIN`, pool) não foram medidos; as afirmações sobre índices vêm de DDL e de volumes pequenos (≤ 10 mil linhas por tabela), logo são dívida, não incidente.
- O código dos módulos **Cielo** e **anulação de NF** foi lido pelo esquema real e por trechos; não foi auditado linha a linha.
- A obrigação e o prazo de **guarda fiscal** não foram pesquisados; precisam de confirmação com a contabilidade.
- A **causa** dos 369 agrupamentos sem compras ligadas não é determinável com os dados (agrupamentos anteriores ao vínculo, purga por backup, ou criação concorrente).
- A relação de causa dos 17 XML sem agrupamento e dos 16 cancelados sem XML é **indício**, não prova.
- Aplicação, rede, HTTP e infraestrutura estão fora do escopo.

## 14. Referências e evidências rastreáveis

| Evidência | Local |
| --- | --- |
| Convenção "ID cru sem FK" | `model/package-info.java` |
| Fluxo de cancelamento → hard delete | `service/purchase/CombinedScoreCancellationService.java`, `CombinedScoreHardDeleteService.java` |
| Exclusão de cliente e de compra | `service/purchase/ClientService.java` (`deleteClient`), `PurchaseService.java` (`deletePurchaseById`) |
| Criação e recálculo (travas) | `service/purchase/CombinedScoreService.java` (`createCombinedScore`), `CombinedScoreRecalculationService.java`, `CombinedScoreClientChangeService.java` |
| Backup que purga | `service/backup/EntityCleanupService.java`, `BackupService.java` |
| Migrations | `src/main/resources/db/migration/V1…V25` (V19–V25 só no branch `origin/fix/annulment-migration-v25`) |
| Configuração de esquema | `application-prod.properties` (`ddl-auto=update`), `application.properties` (`baseline-version=11`) |
| Esquema, índices, FKs, `CHECK`, ENUMs, contagens | Produção, `information_schema` e consultas agregadas de 15/12/2026 |
| Material didático | `Projetos-PUCMINAS/2-Periodo/BancoDados` (resumos `.md` das unidades 2, 3, 4, 5, 6) |
