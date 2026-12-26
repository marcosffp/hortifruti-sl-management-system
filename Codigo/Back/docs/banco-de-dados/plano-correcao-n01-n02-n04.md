# Plano de correção (pendências)

Atualizado em 15/12/2026. Este documento guarda **só o que falta**. O que já foi feito está em "Já feito" e foi removido do restante.

## 1. Já feito

**Código (em produção, PRs #493 e #494)**
- **N-04:** backup como cópia (B-10 encerrado). **B-03:** XML/DANFE nunca apagado no cancelamento.
- **B-02:** `deletePurchaseById` recusa compra agrupada. **B-06:** vínculo atômico compra→agrupamento.
- **B-01:** `clients.ativo` (V26), listagens filtram `ativo`, `deleteClient` só inativa.
- **N-01:** `cancelGrouping` faz cancelamento lógico quando houve boleto/NF; sem documento, apaga e libera.
- **R8 (causa):** `hardDeleteLocally` agora apaga o PDF de fotos (linha + objeto R2).
- **B-04 (código):** V27 `fiscal_note_xml_storage.combined_score_id`, gravado ao salvar o XML.
- **A-04 (código):** `cancelXmlFile` marca `CANCELLED` também quando o XML não tem objeto no R2.

**Fase F, governança do esquema (no PR, ainda não em produção)**
- **F3 / C-09:** V28 preenche `statements.origin` nulo com `PDF_UPLOAD` (19 linhas em produção) e passa para `NOT NULL`.
- **F2 / B-11:** V29 converte os 12 `ENUM` nativos em `VARCHAR(30)` (preserva valores e nulidade); as entidades declaram `columnDefinition`. Ficam só 2 enums, em `chat_session` (tabela sem entidade nem uso).
- **F1 / C-01:** `application-prod.properties` com `ddl-auto=validate`. Esquema real de produção versionado em `schema-producao-2026-12-15.sql`. Verificado contra uma cópia do esquema em MySQL 9.7.4 (Docker): Flyway real aplicou V28/V29 e o `SchemaValidationTest` passou; um controle negativo (coluna removida) falha, como deve.
- **Não feito de F1:** baseline em V30 e remoção das guardas `INFORMATION_SCHEMA`. Um banco vazio já não sobe só com as migrations (a V23 altera `combined_scores` sem guarda), então as guardas continuam úteis e `hml`/`local` continuam em `update`.

**Fase G, constraints (V30 a V36, no PR, ainda não em produção)**
- **G1:** FK `combined_scores.client_id → clients` (`RESTRICT`).
- **G2:** FKs `purchases`, `billet_files` e `combined_score_photo_files → combined_scores` (`RESTRICT`).
- **G3:** FK `fiscal_note_xml_storage.combined_score_id → combined_scores` (`SET NULL`: o XML sobrevive à exclusão do agrupamento).
- **G4:** 10 FKs de preços, mapeamento, histórico de peso, tokens, dispositivos e capturas (ações da seção 5.4 da auditoria).
- **G5:** `UNIQUE` em `invoice_ref` e `our_number`. `your_number` fica de fora (13 repetidos, N-07).
- **G6:** 5 `CHECK`: `total_value > 0`, `purchases.total > 0`, `due_date >= confirmed_at`, `grouped_product.price >= 0` (não `> 0`: preço zero é bonificação), vigência.
- **G7:** índices `(status, due_date)` e `your_number` em `combined_scores`; removidos `users` (UK duplicada) e `fiscal_note_xml_storage.idx_ref`.
- Pré-condições verificadas em produção (0 órfãos, 0 duplicatas, 0 violações). Testado com Flyway real sobre uma cópia do esquema com dados: constraints barram o que devem, o XML sobrevive com vínculo nulo, reexecutar não faz nada e o `validate` passa. Excluir usuário com capturas devolve mensagem de domínio.

**Fase H, estrutura (no PR, ainda não em produção)**
- **H1 / A-03:** `CombinedScore` ganhou métodos de domínio (`abrir`, `registrarBoleto`, `registrarNota`, `descartarNotaRejeitada`, `confirmarPagamento`, `cancelar`, `registrarCancelamentoDoBoleto`, `registrarCancelamentoDaNota`, `aplicarStatus`). Os setters de `status`, `hasBillet`, `hasInvoice`, `invoiceRef` e dos números do boleto foram fechados; os 5 serviços que os alteravam usam os métodos.
- **H2 / C-05:** V37 cria `combined_score_status_history` (de, para, quando, quem, por quê; sem FK, como os outros logs) com uma linha inicial por agrupamento. Cada mudança de status gera um evento que o Spring Data publica no `save`/`saveAndFlush`, e um listener grava o histórico na mesma transação. Usuário autenticado, ou "sistema" em jobs.
- Verificado: 8 testes de domínio e um teste de integração com Spring Data + MySQL reais (opt-in com `-Dschema.validate.url`) que confirma criação via `saveAndFlush` e pagamento via `save`.
- **H4 / C-08, migrador do legado para o R2 (código pronto; execução pendente):** `LegacyStorageMigrationService` migra os 71 XMLs de NF (`xml_content`) e os 19 PDFs de extrato (`statements.file_path`) que só existem no banco. Cada registro: envia ao R2, baixa de volta, compara byte a byte e só então grava o `object_key` e esvazia a coluna legada; qualquer falha desfaz o upload e preserva o registro. Idempotente. Sem endpoint HTTP: roda no boot só se `LEGACY_MIGRATION_ENABLED=true` (dry-run por padrão; `LEGACY_MIGRATION_DRY_RUN=false` para migrar). Testes: 6 unitários + 1 de integração com MySQL real.
- **Não feitos:** H3 (Boleto e NotaFiscal como entidades, risco alto, exige expand/contract em etapas) e H5 (Pagamento, sem gatilho: depende da decisão N-08).

**Dados (executados em produção em 15/12/2026)**
- **N-02:** 12 agrupamentos dos clientes 10, 11 e 21 reatribuídos ao cliente arquivado (0 órfãos; 12 linhas em `combined_score_client_change_log`). Script: `n02-reatribuir-orfaos.sql`.
- **R8:** 6 linhas órfãs de `combined_score_photo_files` apagadas. Script: `r8-fotos-orfas.sql`.
- **E3:** 199 XMLs ligados por `invoice_ref` + 16 por evidência (emissões anteriores do mesmo agrupamento). Sobram 3 sem vínculo: NF-1044 (sem explicação) e as 2 anulações (NF-1216/1217).
- **E4:** 9 XMLs de NF cancelada marcados `CANCELLED`. Script: `e3-e4-xml-fiscal.sql`.

---

## 2. Pendências

| # | O quê | Quem / como |
| --- | --- | --- |
| 0 | **Concluir o migrador H4.** Estado em 16/12/2026: backup feito e restauração testada; **64 de 71 XMLs migrados** (ids 1 a 64) e **0 de 19 extratos**. A execução foi interrompida porque o runner bloqueava o boot e estourou o healthcheck do Railway (100 s). Correção no PR (runner em segundo plano). Depois do deploy: `LEGACY_MIGRATION_DRY_RUN=false` (já está `ENABLED=true`), conferir no log `[LegacyStorageMigration]`, e remover as duas variáveis. É idempotente: retoma de onde parou | Você autoriza; eu executo |
| 1 | **Apagar no R2 os 6 PDFs órfãos** (`fotos-agrupamento/prod/2026/08/381_20260806_030246.pdf`, `.../09/409_20260906_114306.pdf`, `.../12/528_20261208_212557.pdf`, `.../12/532_20261208_223050.pdf`, `.../12/533_20261208_223555.pdf`, `.../12/534_20261208_223752.pdf`). Sem linha no banco, não quebram nada | Console da Cloudflare R2 / `rclone` |
| 2 | **Consultar a Focus NFe** para: (a) as **8 NF de agrupamentos `CANCELADO` com `has_invoice = 1`** (agrupamentos 385, 398, 399, 400, 417, 439, 508, 527) e as 8 de `CANCELADO_BOLETO` (devem estar válidas); (b) as **16 NF reemitidas** do E3b: se alguma foi autorizada e não cancelada, há NF em **duplicidade** para a mesma venda. Só então marcar `CANCELLED` | Autorização do token de produção, ou a contabilidade |
| 3 | **Cliente 21**: identificar o destinatário da NF do agrupamento 232 e preencher `cliente-21-nao-identificado.md`. Conferir também o agrupamento **214** (cliente 10, R$ 591,51, PENDENTE desde 01/05/2026) | Contabilidade |
| 4 | **NF-1044** (ROCA, R$ 270,00, 10/07/2026): sem agrupamento correspondente. Avulsa ou agrupamento perdido? Continua sem vínculo | Contabilidade |
| 5 | **Testes de integração com MySQL real** para B-02, B-06 e o cancelamento lógico (hoje só há testes unitários com mocks) | Código |
| 6 | **Antes do deploy da Fase G:** backup do MySQL e acompanhar o boot (Flyway para na primeira migration que falhar). Depois do deploy, tentar excluir um cliente com agrupamento deve falhar. **Antes ainda, o da Fase F:** backup do MySQL (V29 altera 11 tabelas) e acompanhar o boot: com `validate`, qualquer divergência impede a aplicação de subir (o Railway mantém a versão anterior no ar) | Você |
| 7 | **Backup real do MySQL** e revisão de acessos (C-15): trocar a credencial administrativa usada no diagnóstico, criar conta somente leitura e conta mínima para a aplicação | Você |

### Decisões de negócio ainda abertas

| # | Pergunta | Bloqueia |
| --- | --- | --- |
| N-05 | Prazo de guarda do XML de NF cancelada/anulada | Política de retenção (o código já não apaga) |
| N-07 | `your_number` repetido é regra do Sicoob ou defeito de reemissão? | `UNIQUE` em `your_number` |
| N-09 | Os 16 grupos de transações iguais com `hash` diferente são legítimos? | Verificação manual |

### Melhorias de menor prioridade
- Baseline de banco vazio (V23 sem guarda) e `ddl-auto=validate` em `hml`, depois de rodar o `SchemaValidationTest` contra uma cópia do esquema de `hml`.
- Remover as tabelas sem uso `chat_session` e `oauth_credential_entries`.
- Cadastro com documento de cliente inativo: avisar e oferecer reativar (não há tela de reativação).
- O filtro de agrupamentos cancelados é feito só no front, sobre a página carregada; ideal é filtrar na query paginada.
