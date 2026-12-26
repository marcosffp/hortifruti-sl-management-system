# Relatório da Etapa 1 — Correção dos Problemas Críticos de Arquitetura (Hortifruti SL)

| Item | Valor |
|---|---|
| Data de execução | 2026-12-16 |
| Branch | `backend-architecture-review` (partindo de `5272b826`) |
| Escopo | `Codigo/Back` (Java 25, Spring Boot 4.1.0, Maven). Build com **JDK 25** (JDK 27 continua quebrando o Lombok — pendência da Etapa 0, não tratada) |
| Resultado da suíte | **468 testes, 0 falhas, 0 erros, 3 ignorados** (Etapa 0: 314; 1ª rodada: 388; 2ª: 433) |
| Nada foi commitado | As alterações estão na árvore de trabalho, sem commit nem PR |

> **ATUALIZAÇÃO (3ª rodada):** seção 17 (contratos Focus/Sicoob, recuperação de falhas, AUD-001/AUD-010, alerta de NF sem boleto, API administrativa). **(2ª rodada):** Os itens que este relatório listava como "não corrigidos" — HTTP em `FiscalNoteXmlStorageService`, controle do cancelamento de boleto, gestão de operações externas e a política H-03 — foram tratados na **seção 16**. Onde as seções 1–15 divergirem dela (contagens, ARCH-13, "não corrigido"), vale a seção 16.

> **Rótulos.** *Confirmado* = visto no código e/ou provado por teste. *Hipótese* = depende de algo que o repositório não prova (contrato de terceiros, produção). *Corrigido* = alterado e coberto por teste. *Não corrigido* = identificado e deliberadamente deixado. *Precisa de aprovação humana* = muda ou fixa regra de negócio/fiscal/financeira.

---

## 1. Resumo executivo

**O que era o risco.** Emissão de NF-e, cancelamento de NF-e e geração de boleto mantinham uma transação de banco (conexão + `SELECT … FOR UPDATE` do agrupamento) aberta durante chamadas HTTP de até 100 s (com reenvio de rede e consulta de conciliação: pior caso de vários minutos). Além disso, a `ref` da NF e o `seuNumero` do boleto só existiam em memória: se o processo caísse, ou o commit local falhasse, depois de a Focus/Sicoob já terem executado, **não havia registro de que a operação existia** e nada recuperava o estado — o sistema apenas pedia ao usuário "não gere de novo".

**O que foi feito.**

1. **Fronteira T1 / HTTP / T2** em emissão de NF-e e geração de boleto: a operação é registrada (com a chave de correlação) numa transação curta, o HTTP roda **sem transação**, e o resultado é gravado em outra transação curta. Nova tabela `external_operation` (migration V38, não destrutiva).
2. **Cancelamento de NF-e e consultas/downloads** deixaram de rodar dentro de transação. O cancelamento passou a registrar a operação e a classificar o desfecho (confirmado / processando / recusado / **incerto**).
3. **Conciliação**: um job agendado consulta Focus/Sicoob **apenas por GET** para concluir operações interrompidas. Nunca reenvia emissão nem cancelamento.
4. **Duplicidade**: provada contra MySQL real — 8 requisições simultâneas geram **1** POST à Focus e **1** NF.
5. **Falhas parciais explícitas**: `UNKNOWN` (resposta perdida) e `EXTERNAL_CONFIRMED` (externo executou, local falhou) bloqueiam nova emissão até a conciliação decidir.
6. **Fluxo NF + boleto**: a mensagem não afirma mais "cancelada automaticamente" quando o cancelamento falhou ou ainda está em processamento (AUD-003 b).
7. **Executores `@Async`** dedicados e limitados, com política de rejeição e handler de exceções.
8. Falha do R2 não desfaz mais o registro do boleto (AUD-002).

**O que NÃO foi feito** (detalhes nas seções 12–15): a Fase 1.4 (acoplamento/modularização) foi **investigada e documentada, não implementada**; `FiscalNoteXmlStorageService` ainda faz HTTP dentro de `REQUIRES_NEW`; o cancelamento de boleto não tem registro de operação; a política "cancelar a NF quando o boleto foi emitido mas não registrado" (H-03) permanece como estava; o job de conciliação não foi exercitado contra Focus/Sicoob reais; a aplicação completa **não foi iniciada** neste ambiente (ver seção 10).

---

## 2. Problemas encontrados

### 2.1 Confirmados (código e/ou teste)

| ID | Problema | Evidência |
|---|---|---|
| P-01 | `IssueInvoice.issueInvoice` fazia POST e GET de reconciliação à Focus **dentro** de transação, com o lock do agrupamento retido | Código anterior; `TransactionBoundaryCharacterizationTest` (Etapa 0) provava `isActualTransactionActive()==true` |
| P-02 | `BilletService.generateBillet` idem para o Sicoob (chamada **transitiva** via `BilletIssue`, invisível ao ArchUnit ARCH-12) | idem |
| P-03 | `InvoiceCancelService.cancelInvoice` fazia o DELETE dentro de transação (`jakarta`), e o `updateLocalRecordsBestEffort` rodava na **mesma** transação: uma falha local "engolida" marcava a transação como rollback-only e o commit lançava `UnexpectedRollbackException` **depois** de a Focus já ter cancelado (a transação externa do `InvoiceService` participava da mesma) | Leitura do código + semântica Spring de participação |
| P-04 | Consultas/downloads (`consultInvoice`, `downloadDanfe/Xml`, `reconcileInvoiceStatus`, `listAllOpenBillets`) seguravam transação durante HTTP e, em `downloadWithRetry`, durante `Thread.sleep(4000)` | Código |
| P-05 | A `ref`/`seuNumero` não eram persistidas antes do HTTP: crash entre a resposta externa e o commit deixava NF/boleto **órfãos e invisíveis** | Código; teste MySQL `falhaEmT2…` reproduz o rollback real |
| P-06 | Falha de commit em T2 tinha o `try/catch` "NF FOI emitida" no lugar errado: o `save` dentro de transação só dá flush no **commit**, que ocorria fora do `try` — a mensagem protetora não era alcançada nesse caso | Leitura do fluxo de transação |
| P-07 | Vencimento customizado era gravado no agrupamento antes da emissão e revertido só por rollback | Código |
| P-08 | Cancelamento de NF por timeout reportava "Erro ao cancelar" sem considerar que a Focus pode ter cancelado | Código |
| P-09 | Mensagem da saga NF+boleto afirmava "cancelada automaticamente" mesmo se o cancelamento falhou/estava em processamento | Teste da Etapa 0 (AUD-003 b) |
| P-10 | `BilletController` devolvia "Boleto cancelado com sucesso" junto de HTTP 409 (AUD-015) | Teste da Etapa 0 |
| P-11 | `@Async` sem executor configurado (padrão do Boot: fila ilimitada, compartilhado); caller de poller sem tratamento de rejeição | Etapa 0 + código |
| P-12 | Espera da saga (`Thread.sleep` 10 s × 12) não injetável: 30 s de suíte | Etapa 0 |

### 2.2 Hipóteses (não comprovadas por nada neste repositório)

| ID | Hipótese | Por que depende de fora |
|---|---|---|
| H-A | A Focus devolve **404** para uma `ref` que nunca recebeu | Contrato da Focus NFe. A conciliação usa 404 como "comprovadamente não emitida" |
| H-B | `GET pagadores/{doc}/boletos` **sem** `codigoSituacao` lista boletos em todas as situações e sem paginação que esconda o boleto | O comentário do código diz "qualquer situação"; o contrato do Sicoob não está no repositório |
| H-C | A Focus trata `POST` com a mesma `ref` como idempotente (o cliente reenvia a mesma `ref` em erro de rede) | Contrato da Focus (H-12 da Etapa 0) |
| H-D | Duração real das transações e uso do pool Hikari (10 conexões) sob carga | Não medido |
| H-E | Dimensionamento dos executores (4/8/100 etc.) | Ponto de partida conservador, **não medido** |

---

## 3. Problemas corrigidos

P-01, P-02, P-03, P-04 (exceto o ponto abaixo), P-05, P-06, P-07, P-08, P-09, P-10, P-11, P-12. Detalhes na tabela da seção 14 e nas seções 6 a 8.

Ressalva P-04: `findFiscalNoteXmlsByPeriod` (`@Transactional` em `InvoiceService`) e `FiscalNoteXmlStorageService.saveIfAbsent`/`saveDanfeIfAbsent`/`ensureSaved` (`REQUIRES_NEW`) continuam com HTTP em transação — ver seção 12.

---

## 4. Classes e métodos alterados

**Novos (produção)**

| Classe | Papel |
|---|---|
| `model/operation/ExternalOperation`, `ExternalOperationStatus`, `ExternalOperationType` | Entidade e máquina de estados da operação externa (`@Version`) |
| `repository/operation/ExternalOperationRepository` | Operação aberta por agrupamento+tipo; operações abertas e antigas |
| `service/operation/ExternalOperationService` | Escrita em transações curtas |
| `service/operation/ExternalOperationReconciler` / `ExternalOperationRecoveryJob` | Contrato de conciliação e job agendado |
| `service/invoice/InvoiceOperationReconcilers` (`IssueReconciler`, `CancelReconciler`) | Conciliação de NF-e (só GET) |
| `service/billet/BilletIssueReconciler` | Conciliação de boleto (só GET) |
| `service/invoice/FocusNfeFailures`, `PollingPause` | Classificação de 404; pausa injetável |
| `config/AsyncExecutorConfig` | Executores `@Async` |
| `db/migration/V38__create_external_operation.sql` | Tabela (`CREATE TABLE IF NOT EXISTS`, sem FK, sem tocar migrations existentes) |

**Alterados (produção)**

| Classe / método | Mudança |
|---|---|
| `IssueInvoice.issueInvoice` | Sem `@Transactional`; T1 (`prepareIssuance`) / HTTP / T2 (`registerIssuedInvoice`); reconciliação com 3 desfechos; bloqueio por operação aberta |
| `BilletService.generateBillet` | Idem (`prepareBillet` / `registerIssuedBillet`); PDF no R2 após T2 e só se não vazio; vencimento só gravado em T2; `listAllOpenBillets` sem `@Transactional` |
| `InvoiceCancelService.cancelInvoice(…, boolean)` | Sem `@Transactional`; registra `NFE_CANCEL`; classifica desfecho; poller rejeitado não vira erro |
| `InvoiceCancellationRecordUpdater.updateLocalRecordsBestEffort` | Passa a **retornar** se todos os passos foram aplicados |
| `InvoiceService` | Removido `@Transactional` dos 6 métodos que chamam a Focus; os 2 restantes passam a `org.springframework…` |
| `InvoiceQuery`, `DanfeXmlService` | Removido `@Transactional` (jakarta) |
| `IssueInvoiceWithBilletService` | `PollingPause` injetável; `rollbackInvoice` devolve o resultado real; `@Async` nomeado |
| `BilletController` (`cancelBillet`, `cancelBilletByNumber`) | Corpo "sucesso" só em 2xx; em 409 devolve a mensagem real (status inalterado) |
| `InvoiceAnnulmentService` | Rejeição do executor ao agendar o poller não vira erro (a anulação já foi aceita) |
| `FiscalNoteIssuancePoller`, `FiscalNoteCancellationPoller`, `AnnulmentPoller`, `BulkNotificationService`, `CapturaExtracaoAsyncService` | `@Async` com executor nomeado |
| `pom.xml` | `testcontainers-junit-jupiter` e `testcontainers-mysql` (escopo `test`, versão do BOM do Boot) |

---

## 5. Arquitetura anterior e resultante

**Antes** (emissão de NF-e; boleto era análogo):

```
Controller → InvoiceService @Transactional ─┐ (uma única transação)
             └ IssueInvoice @Transactional ─┤
                 lock FOR UPDATE            │  conexão + lock retidos
                 POST Focus (≤100 s, +1 reenvio)   por TODA a chamada externa
                 GET Focus (reconciliação)  │
                 registrarNota + save       │  flush só no COMMIT
             ←──────────────────────────────┘
ref em memória apenas; crash = NF órfã sem rastro.
```

**Depois**:

```
Controller → InvoiceService (sem transação)
             └ IssueInvoice
                 T1 (curta): lock FOR UPDATE → checa hasInvoice → checa operação aberta
                             → monta payload (só leituras) → INSERT external_operation(STARTED, ref) → COMMIT
                 HTTP (sem transação, sem lock, sem conexão): POST; em falha → GET pela mesma ref
                 T2 (curta): lock → registrarNota → operação SUCCEEDED → COMMIT
                 (T2 falhou? operação EXTERNAL_CONFIRMED; o job conclui)
ExternalOperationRecoveryJob (a cada 2 min, operações abertas há > 10 min):
   consulta Focus/Sicoob por GET → conclui (SUCCEEDED/FAILED) ou registra tentativa.
```

**Decisão de desenho — estados.** `Status` do agrupamento (PENDENTE/PAGO/CANCELADO/CANCELADO_BOLETO/CANCELADO_NOTA_FISCAL) **não ganhou estados**: ele descreve a situação de negócio e `hasInvoice`/`hasBillet` são lidos em todo o sistema e pelo front. Os estados intermediários vivem em `external_operation`, ao lado. `hasInvoice` continua só significando "NF registrada"; durante a emissão ele permanece `false` e o bloqueio de duplicidade é feito pela operação aberta.

---

## 6. Mudanças nas fronteiras transacionais

| Fluxo | Antes | Depois |
|---|---|---|
| Emissão NF-e | 1 tx (jakarta, aninhada em `InvoiceService`) envolvendo POST, GET, save | T1 + HTTP sem tx + T2 (`TransactionTemplate` explícito) |
| Geração de boleto | 1 tx (Spring) envolvendo POST (transitivo), GET de reconciliação, 2ª via, save, **upload R2** | T1 + HTTP sem tx + T2; R2 depois e fora de tx |
| Cancelamento NF-e | 1 tx (jakarta × 2 camadas) envolvendo DELETE + atualizações locais | Sem tx no DELETE; cada atualização local em tx própria |
| Consulta/DANFE/XML/reconciliar status | tx (jakarta) durante HTTP e `sleep` | sem tx |
| Listagem de boletos em aberto | tx durante chamadas ao Sicoob | sem tx (as escritas já passam por serviço transacional) |

### 6.1 Levantamento de tipos de transação (item 5.4)

| Mecanismo | Onde | Observação |
|---|---|---|
| `org.springframework…@Transactional` | `CombinedScoreService`, `BilletService` (antes), `ExternalOperationService` e demais | Padrão do projeto |
| `jakarta.transaction.@Transactional` | Antes: `IssueInvoice`, `InvoiceService`, `InvoiceQuery`, `DanfeXmlService`, `InvoiceCancelService`, `FiscalNoteXmlStorageService`. **Agora só `FiscalNoteXmlStorageService`** (ARCH-13: 6 → 1) | — |
| `TransactionTemplate` | `LegacyStorageMigrationService` (já existia); agora `IssueInvoice` e `BilletService` | O bean `TransactionTemplate` vem da auto-configuração do Boot (um único `PlatformTransactionManager`; nenhum outro definido no projeto) |
| `REQUIRES_NEW` | `CieloPersistenciaService` (1), `FiscalNoteXmlStorageService` (4, jakarta) | **Não usado como solução genérica** nesta etapa. Ver risco AUD-011 na seção 13 |
| `readOnly` | `CombinedScoreService` (vários); `InvoiceService.listOpenInvoiceOnlyScores` passou de jakarta (sem `readOnly`) a Spring `readOnly = true`. `findFiscalNoteXmlsByPeriod` ficou **sem** `readOnly` de propósito: a conciliação interna do XML grava | — |
| `PESSIMISTIC_WRITE` | `CombinedScoreRepository.findByIdForUpdate`, `RefreshTokenRepository`, `PurchaseRepository` (×2) | Prova real de `CombinedScoreRepository` em MySQL na Etapa 1 |
| Otimista (`@Version`) | Nenhum antes; agora só `ExternalOperation` | — |

**A mistura jakarta × Spring causava problema real?** *Confirmado: não por si só.* O Spring interpreta `jakarta.transaction.Transactional` com os mesmos padrões de propagação e de rollback (`RuntimeException`/`Error`); as duas camadas `InvoiceService → IssueInvoice` participavam de **uma** transação (provado em teste da Etapa 0). As diferenças reais são: a anotação jakarta **não tem `readOnly`, timeout nem isolamento**, e o problema operacional era a transação em volta do HTTP, não o tipo de anotação. Por isso **não** foi feita substituição em massa: só foram trocadas as anotações dos métodos que já estavam sendo alterados. `FiscalNoteXmlStorageService` ficou de fora de propósito (usa `TxType.REQUIRES_NEW` e a correção correta é de desenho — seção 13 — não de anotação).

---

## 7. Mudanças nos fluxos fiscais e financeiros

### 7.1 Emissão de NF-e (mapeamento completo — 5.1)

`POST /invoices/issue/{id}` → `InvoiceController.issueInvoice` → `InvoiceService.issueInvoice` → `IssueInvoice.issueInvoice`.

| Etapa | Antes | Agora |
|---|---|---|
| Validações | `hasInvoice` | `hasInvoice` **e** operação `NFE_ISSUE` aberta |
| Transação | Começava em `InvoiceService` (jakarta) e ia até o fim | T1 (leituras + INSERT da operação) e T2 (registro) |
| Persistência | `registrarNota` + `save` no fim, flush no commit | T2, atômico com o fechamento da operação |
| Comunicação | POST (+1 reenvio de rede) dentro da tx | POST sem tx |
| Timeout/falha | GET pela `ref`; se a Focus a conhece, trata como emitida | Igual, **mais** classificação: confirmada / **404 ⇒ FAILED** (libera) / consulta falhou ⇒ **UNKNOWN** (bloqueia reemissão até a conciliação) |
| Resposta perdida | Sem rastro persistido | Operação `STARTED/UNKNOWN` com a `ref`; o job a encontra |
| Rejeição síncrona da Sefaz | Exceção (rollback) | Exceção; operação `FAILED` |
| Erro pré-envio (cliente sem endereço etc.) | Também consultava a Focus por uma `ref` nunca enviada (H-08) | **Não** consulta nem cria operação (nada foi enviado) |
| Emissão duplicada | `hasInvoice` + lock | `hasInvoice` + lock **+ operação aberta**; provado com MySQL real |

### 7.2 Cancelamento de NF-e (5.2)

`DELETE /invoices/{ref}/cancel` e `CombinedScoreCancellationService.cancelInvoiceOrThrow` → `InvoiceService.cancelInvoice` → `InvoiceCancelService.cancelInvoice(ref, just, extemporâneo)`.

Regras fiscais **preservadas**: justificativa fixa "Cancelamento extemporâneo" com prefixo `[CANCELAMENTO EXTEMPORANEO]`; 15–255 caracteres; `already_processed` ⇒ tratado como cancelado; resposta sem `status` ⇒ assume cancelado; `processando_cancelamento` ⇒ poller confirma antes de tocar o local.

| Cenário | Antes | Agora |
|---|---|---|
| Cancelado síncrono | DELETE + atualização local numa tx; falha local engolida ⇒ rollback-only ⇒ erro mesmo com a Focus tendo cancelado | Operação registrada; DELETE sem tx; cada passo local em tx própria; se algum falhar ⇒ operação `EXTERNAL_CONFIRMED` (o usuário recebe `CANCELADO` — a nota **está** cancelada) e a conciliação repete (passos idempotentes) |
| `processando_cancelamento` | Poller | Poller; operação segue aberta; se o executor rejeitar, **não** vira erro (a Focus já aceitou) |
| Rejeição 4xx / justificativa inválida | `InvoiceException` | `InvoiceException`; operação `FAILED` (comprovadamente não cancelou) |
| **Timeout / 5xx / perda de resposta** | "Erro ao cancelar" (como se nada tivesse ocorrido) | Operação `UNKNOWN`; mensagem diz que o resultado é **incerto**; a conciliação consulta a nota e aplica o efeito local se estiver `cancelado` |
| "Informar cancelamento com a operação externa falhando" | Ver 7.4 | — |

### 7.3 Geração de boleto (5.3)

`GET /billet/generate/{id}?number=…` → `BilletService.generateBillet` → `BilletIssue.issueBillet` → `BilletHttpClient.post`.

- **Onde está o HTTP:** `BilletIssue.issueBillet` → `BilletHttpClient.post/doPost` (`restTemplate.postForEntity`). Antes, dentro da transação do `generateBillet` (confirmado por teste). O mesmo vale para a reconciliação (`BilletQuery.findBySeuNumero`, `BilletIssue.issueCopyByOurNumber`) e para o upload ao R2.
- **Identificador:** o `seuNumero` é o parâmetro `number` informado pelo chamador (na saga, o número da NF); o `nossoNumero` é do banco. `our_number` e `invoice_ref` têm `UNIQUE` (V34); **`your_number` não é único** (13 repetidos em produção em 15/12/2026 — V34).
- **Controle de duplicidade:** `hasBillet` + lock + (novo) operação `BILLET_ISSUE` aberta. **Não há unicidade de `seuNumero` entre agrupamentos** — ver risco na seção 13.
- **Banco gera, aplicação não salva:** antes, sem rastro; agora a operação guarda o `seuNumero` e a conciliação o encontra por `findBySeuNumero`.
- **Timeout/indisponibilidade:** a falha 4xx do Sicoob com consulta negativa ⇒ `FAILED`; qualquer outra (timeout, 5xx, consulta falhou, consulta negativa após erro de rede) ⇒ `UNKNOWN` — conservador porque a consulta imediata pode não enxergar um boleto ainda em processamento.
- **Retry:** o cliente Sicoob só repete em **401** (renova token; o 1º pedido não foi processado). Não foi adicionado nenhum retry.
- **Cancelamento de boleto (`BilletCancel`):** já era **sem transação** (o HTTP não estava em tx). **Não foi alterado** além da mensagem do controller. Não tem registro de operação (seção 12). A baixa é idempotente no Sicoob? **Hipótese** — o código trata 400 "em processo de baixa/liquidação" como 409.
- **Operações repetíveis com segurança:** consultas (GET), 2ª via e a própria conciliação. Emissão e baixa **não** são repetidas pelo sistema.

### 7.4 Fluxo combinado NF + boleto e "cancelamento informado sem ser efetivo" (AUD-003)

- **Confirmado no código e nos testes** (Etapa 0): (a) boleto emitido mas não registrado ⇒ a NF é cancelada mesmo assim; (b) a mensagem dizia "cancelada automaticamente" mesmo se o cancelamento falhasse.
- **Corrigido (b):** a mensagem agora é derivada do resultado real: `CANCELADO` ⇒ cancelada; `PROCESSANDO` ⇒ "enviado à Sefaz e ainda em processamento — confirme"; exceção ⇒ "**ATENÇÃO** … NÃO foi possível cancelá-la automaticamente … cancele manualmente", com a `ref`.
- **Não alterado (a):** a política de compensar (cancelar a NF) quando o boleto foi emitido no Sicoob mas não foi registrado. É decisão de negócio (**H-03**). Com a Etapa 1 o boleto passa a ser registrado pela conciliação, então esse caminho pode terminar com **NF cancelada + boleto ativo**. Deve ser decidido (seção 14).
- Não foi assumido que NF-e e banco devam ser atômicos: são sistemas independentes e cada um tem seu registro de operação.

---

## 8. Estratégias de idempotência e recuperação

| Mecanismo | Onde | Garantia |
|---|---|---|
| Chave de correlação persistida **antes** do HTTP | `external_operation.external_ref` (`ref` da NF; `seuNumero` do boleto) | Sempre há como perguntar ao externo "isso aconteceu?" |
| Lock `FOR UPDATE` + operação aberta | T1 | Duplo clique/concorrência: 1 POST (provado em MySQL real) |
| Nunca reenviar a emissão/cancelamento | Conciliação só usa GET | Evita duplicidade; **não foram adicionados retries** |
| Reenvio de rede existente (`executeWithNetworkRetry`) | `FocusNfeApiClient` | Mantido; reenvia a **mesma** `ref` — seguro **se** a Focus for idempotente por `ref` (**H-C**, não verificado). Provado em teste HTTP que reenvia 1 vez a mesma `ref` e que 4xx/5xx não são reenviados |
| Estados `UNKNOWN` / `EXTERNAL_CONFIRMED` | Máquina de estados | Falha parcial é explícita, bloqueia nova operação e é recuperável |
| Conciliação periódica | `ExternalOperationRecoveryJob` (`external-operations.recovery.min-age-minutes=10`, `interval-ms=120000`) | Só age em operações abertas há > 10 min (maior que o pior caso de uma requisição viva); tentativas contadas; `ERROR` a partir de 10 tentativas |
| Concorrência otimista | `@Version` em `ExternalOperation` | Requisição original e job não sobrescrevem o desfecho um do outro (provado em MySQL) |
| `markSucceeded` idempotente; `registerIssued*` idempotentes | — | Job e requisição podem concluir a mesma operação |
| Falha ≠ prova de não execução | Regra 13 do enunciado | Só 4xx explícito (com consulta negativa) ou **404** da Focus liberam reemissão |

---

## 9. Testes criados

**+74 testes líquidos** (314 → 388): **63** em arquivos novos e **+11** nos reescritos. Nada de rede real: Focus e Sicoob são mocks ou `MockRestServiceServer`; só o teste MySQL usa um container.

| Arquivo | Testes | Cobre |
|---|---:|---|
| `ExternalOperationMysqlIntegrationTest` (**MySQL 8.4 real**, Testcontainers) | 6 | 8 requisições simultâneas ⇒ 1 POST/1 NF; **lock livre durante o HTTP**; rollback real de T2 ⇒ `EXTERNAL_CONFIRMED` + reemissão bloqueada + conciliação conclui; `UNKNOWN` bloqueia e `FAILED` libera; `@Version`; **V38 compatível com a entidade** (`hibernate validate`) e idempotente |
| `FocusNfeApiClientHttpTest` (`MockRestServiceServer`) | 10 | Sucesso (Basic auth), timeout ⇒ 1 reenvio com a mesma `ref`/corpo, dois timeouts, 4xx e 5xx **sem** reenvio, 404 preservado, cancelamento (`already_processed`, timeout), token ausente sem vazar segredo |
| `InvoiceCancelServiceTest` | 11 | Registro da operação **antes** do DELETE; confirmado; falha parcial local; processando; poller rejeitado; já cancelada; **timeout ⇒ incerto**; 4xx ⇒ `FAILED`; justificativa inválida; banco fora ⇒ nenhum DELETE; sem `@Transactional` |
| `InvoiceOperationReconcilersTest` | 10 | Emissão: confirmada/processando/rejeitada/404/rede/sem status. Cancelamento: confirmado/local incompleto/processando/recusado |
| `BilletIssueReconcilerTest` | 5 | Existe ⇒ registra; vencimento escolhido recuperado; inexistente ⇒ `FAILED`; consulta falha ⇒ **nunca** `FAILED`; agrupamento removido |
| `ExternalOperationRecoveryJobTest` | 5 | Idade mínima, despacho por tipo, falha isolada, tipo sem reconciliador, `run()` nunca propaga |
| `ExternalOperationTest` | 7 | Máquina de estados, encerrada não muda, truncamento, tentativas |
| `AsyncExecutorConfigTest` | 4 | Pools/filas limitados, ajuste por propriedade, **rejeição quando cheio**, handler de exceção |
| `ExternalOperationWiringTest` | 2 | Fiação real: o job recebe os 3 reconciliadores (inclui classes aninhadas); executores resolvidos por nome |
| `BilletControllerCancelTest` | 3 | 409 não diz "sucesso" |
| **Reescritos (invertidos de propósito, marcados "ETAPA 1")** | — | `TransactionBoundaryCharacterizationTest` (HTTP **sem** tx; R2 não desfaz o boleto); `IssueInvoiceCharacterizationTest` (+3: T1 antes do POST, operação aberta bloqueia, 404 ⇒ `FAILED`, falha pré-POST não reconcilia); `BilletServiceCharacterizationTest` (+6: vencimento só em T2, recusa 4xx, operação aberta, idempotência do registro…); `IssueInvoiceWithBilletServiceCharacterizationTest` (+2, instantâneo, AUD-003 b invertido); `InvoiceServiceCharacterizationTest` (conjunto de métodos transacionais) |

**Cenários pedidos que não ficaram cobertos como pedido** (honestidade):

- *"Respostas recebidas após uma demora"* — o servidor simulado não reproduz resposta tardia depois do timeout do cliente. O **efeito** (operação processada, resposta perdida) está coberto por reconciliação, mas não o atraso em si.
- *"Resposta inválida"* — coberta parcialmente (corpo vazio no boleto; JSON sem `status` na reconciliação de NF). Não há teste de JSON malformado ponta a ponta.
- *"Erro de persistência"* — coberto em T2 (mock e MySQL). Erro de persistência **em T1** (INSERT da operação) coberto só no cancelamento (banco fora ⇒ nenhum DELETE).
- *Concorrência real do **boleto*** não foi provada em MySQL (só a da NF-e). Usa o mesmo mecanismo (lock + operação aberta + `TransactionTemplate`), coberto por mocks; a prova real é por analogia.
- A reconciliação, o job e o `@Scheduled` **não** foram exercitados com banco real ponta a ponta (o teste MySQL chama o reconciliador diretamente).

---

## 10. Resultado da suíte completa

```
mvn -B test   (JDK 25)  →  Tests run: 388, Failures: 0, Errors: 0, Skipped: 3   BUILD SUCCESS
```

- Os 3 ignorados são os mesmos da Etapa 0 (dependem de `-Dschema.validate.url`). `ExternalOperationMysqlIntegrationTest` se ignora sozinho sem Docker (`disabledWithoutDocker`); aqui rodou (≈11 s).
- A suíte ficou **mais rápida**: os 3 testes de 10 s da saga viraram instantâneos (`PollingPause`).
- Todos os testes da Etapa 0 que não descreviam o comportamento antigo continuam verdes sem alteração. Os que descreviam o comportamento antigo foram **invertidos de propósito** (listados na seção 9); nenhum foi apagado nem enfraquecido só para passar.

**Teste de fumaça da aplicação completa — NÃO realizado.** Tentei subir o `.jar` contra um MySQL em Docker com variáveis fictícias. Dois obstáculos, **ambos anteriores à Etapa 1**: (1) a migration **V23 falha em banco vazio** (`combined_scores` ainda não existe — as migrations pressupõem um esquema já criado pelo Hibernate/produção); (2) com Flyway desligado, `BBSSLConfig` exige um certificado PFX real. Por isso a fiação foi validada por `ExternalOperationWiringTest` e a V38 isoladamente pelo teste MySQL, mas **ninguém iniciou o app inteiro com a V38 aplicada via Flyway sobre o esquema real**. Isso deve ser feito em homologação antes de produção.

---

## 11. Resultado atualizado do ArchUnit

Instantâneo: `docs/etapa-1/ARCHUNIT_APOS_ETAPA_1.md` (675 classes; antes 656).

| Regra | Etapa 0 | Etapa 1 | Leitura |
|---|---:|---:|---|
| ARCH-01 ciclos entre services | 3 | **3** | Inalterado (sem **novos** ciclos; ver 12) |
| ARCH-02 ciclos entre domínios | 26 | **26** | Inalterado |
| ARCH-03 controller → repository | 3 | 3 | Inalterado |
| ARCH-04 controller → entidade | 22 | 22 | Inalterado |
| ARCH-07 service → `org.springframework.http` | 127 | 127 | Inalterado |
| ARCH-08 service → clientes em `config` | 71 | 71 | Inalterado |
| ARCH-09 purchase → invoice/billet | 14 | 14 | Inalterado |
| ARCH-10 storage → domínios | 61 | 61 | Inalterado |
| ARCH-11 config → service | 16 | 16 | Inalterado |
| **ARCH-12** `@Transactional` → HTTP (direto) | **2** | **0** | **Corrigido** (e a chamada transitiva do boleto também, provada por teste) |
| **ARCH-13** mistura jakarta × Spring | **6** | **1** | Resta `FiscalNoteXmlStorageService` |

**Cuidado ao ler:** ARCH-12 "0" não significa "nenhum HTTP em transação no sistema" — a regra só vê chamadas **diretas**. Há HTTP transitivo remanescente (seção 12). Os números 01–11 ficaram iguais porque a Fase 1.4 não foi implementada; **isso não é indicador de sucesso nem de falha** desta etapa.

---

## 12. Violações e problemas que permanecem

| Item | Situação | Por quê não foi tratado |
|---|---|---|
| ARCH-01/02/09 (ciclos purchase↔invoice/billet etc.) | **Não corrigido** | Fase 1.4; ver análise abaixo |
| ARCH-07 (`ResponseEntity` em services: 127) | **Não corrigido** | Muda tipos de retorno de `BilletService`/`InvoiceService`/PDF e dezenas de chamadores/testes; sem risco operacional direto |
| ARCH-08/10/11 | **Não corrigido** | Idem; exige portas/adaptadores — "evitar abstrações desnecessárias" |
| ARCH-13 resíduo | `FiscalNoteXmlStorageService` | Ver abaixo |
| **HTTP em transação remanescente (transitivo, fora do caminho crítico de emissão/cancelamento)** | **Confirmado, não corrigido** | `FiscalNoteXmlStorageService.saveIfAbsent/saveDanfeIfAbsent/ensureSaved` são `REQUIRES_NEW` e chamam `focusNfeClient.fetchStatus`/download **dentro** da transação (rede de segurança do download de XML/DANFE). `InvoiceService.findFiscalNoteXmlsByPeriod` (`@Transactional`) executa `reconcileMissingXmls`, que chama o mesmo. Corrigir exige reestruturar esse serviço (separar HTTP de persistência; **AUD-011**: `reconcileMissingXmls` chama `ensureSaved` por `this`, então o `REQUIRES_NEW` é ignorado) |
| `createCombinedScore` faz R2 (PDF de fotos) dentro de `@Transactional` | **Confirmado, não corrigido** | AUD-010; fora do escopo fiscal/financeiro desta etapa |
| `BILLET_CANCEL` sem registro de operação | **Não corrigido** | O cancelamento de boleto já era sem tx; a divergência "baixado no Sicoob, local não atualizado" é hoje reparada pelo `SicoobOpenBilletReconciler` ao listar. Falta rastro/recuperação próprios |
| AUD-004 (cancelar boleto por `yourNumber` atinge vários agrupamentos, inclusive `PAGO`) | **Não corrigido** | H-04 pendente de negócio |
| `GET /billet/generate` (efeito colateral em GET) | **Não corrigido** | H-06; exige mudança coordenada no front |
| Pollers de NF-e/cancelamento seguem dormindo 3–6 min por thread | **Não corrigido** | Agora limitados (executor), mas ainda consomem thread; trocá-los por varredura agendada seria o passo seguinte — mudança funcional não pedida |
| AUD-001 (revogação de refresh token desfeita por rollback) | **Não corrigido** | Segurança, fora do escopo |

### Fase 1.4 — investigação (não implementada)

Para cada item: classes, motivo, impacto, fronteira proposta.

1. **Regras comerciais pelo primeiro nome do cliente** — `ClientBusinessRules` (mapa estático por primeiro nome), consumido por `DueDateCalculator.getApplicableRule` e `IssueInvoice.buildInvoiceRequest`. *Por quê:* regra de vencimento/texto da NF por cliente nunca foi modelada como dado. *Impacto:* renomear cliente muda vencimento e texto da nota fiscal; acento quebra a regra (provado na Etapa 0). *Fronteira:* atributos no cliente (ou tabela de política) por `clientId`, com o `DueDateCalculatorCharacterizationTest` como golden master. **Depende de H-01** (negócio) — alterar sem isso muda regra fiscal/financeira.
2. **purchase ↔ invoice ↔ billet** — O único ponto de `service.purchase` que depende de `invoice`/`billet` é `CombinedScoreCancellationService` (os 14 do ARCH-09); `invoice`/`billet` → `purchase` (via `CombinedScoreService` etc.) é a direção natural. *Fronteira mais barata:* mover **apenas** `CombinedScoreCancellationService` para um pacote de orquestração (ex.: `service.billing`) — desfaz os ciclos 01 e o ARCH-09 sem criar interfaces. Não feito para não misturar um movimento de pacote com mudanças transacionais; deve ser um PR próprio.
3. **`ResponseEntity`/`HttpHeaders` em services** — 127; em `BilletService`/`BilletIssue` o retorno HTTP é parte da API do service. *Fronteira:* services devolvem `byte[]`/DTO e o controller monta o `ResponseEntity`. Mexe em contratos internos e em vários testes.
4. **Services → clientes em `config`** — `FocusNfeApiClient`, `BilletHttpClient` etc. vivem em `config` e são importados por services. *Fronteira:* mover os clientes para um pacote de integração (`integration.focusnfe`, `integration.sicoob`) **sem** criar interfaces (única interface hoje é `EmailSender`); portas só onde houver 2ª implementação.
5. **`storage` → modelos/repositórios de domínio (61)** e 6. **`config` → `service` (16)** — mover a regra que decide "o que guardar" para o domínio e deixar `storage` só com bytes/chaves; filtros de segurança dependem de serviços de autenticação (aceitável por ora).

---

## 13. Riscos conhecidos

| Risco | Natureza | Mitigação / observação |
|---|---|---|
| **`UNKNOWN` bloqueia nova emissão até a conciliação decidir (≥ 10 min).** Se a Focus/Sicoob ficarem fora do ar, a operação permanece aberta e o usuário não consegue reemitir | Mudança de comportamento **intencional** e conservadora | **Não há endpoint/tela para liberar manualmente.** Hoje só por SQL em `external_operation`. Recomendo endpoint restrito a `MANAGER` — requer aprovação |
| **Conciliação de NF por 404 (H-A) e de boleto por "ausente na listagem" (H-B)** | Hipóteses de contrato | Validar com a Focus/Sicoob. Se erradas, um 404/ausência indevido libera reemissão ⇒ duplicidade |
| Reenvio de rede da Focus reenvia a mesma `ref` (H-C) | Pré-existente | Idempotência por `ref` não verificada |
| `seuNumero` do boleto não é único entre agrupamentos (e é informado pelo chamador) | Pré-existente | Uma conciliação que ache o `seuNumero` de **outro** agrupamento do mesmo cliente tentaria registrar o `nossoNumero` alheio; a `UNIQUE` de `our_number` impede, e a operação ficaria aberta com tentativas — falha segura, mas ruidosa |
| Duas instâncias do app ⇒ dois jobs | Operacional | `@Version` impede sobrescrita; o GET é idempotente. Não há lock de job |
| Ordem das ações no cancelamento: operação registrada **antes** do DELETE; se a gravação da operação falhar o cancelamento **não** é enviado | Decisão | Falha segura (nada às cegas) |
| Executores: pool/fila **não medidos** (H-E); rejeição ⇒ `RejectedExecutionException` | Operacional | Chamadores de pollers tratam como best-effort; `POST /issue-with-billet` rejeitado vira erro 5xx genérico (não há handler dedicado). `@Async` sem qualificador cai num executor padrão limitado (`defaultAsyncTaskExecutor`) |
| Testes dependem de Docker para a prova de concorrência | Testabilidade | Ignorado automaticamente sem Docker — **não rodam em CI sem Docker**. Não há CI neste repositório |
| `FiscalNoteXmlStorageService` com HTTP em `REQUIRES_NEW` e AUD-011 | Pré-existente | Seção 12 |
| Mensagens/erros mudaram (ver seção 14) | Compatibilidade de front | Status HTTP e formatos de resposta de sucesso **inalterados**; textos de erro mudaram |
| JDK 27 quebra a compilação (Lombok) | Ambiente | Pendente desde a Etapa 0 |
| Migrations não rodam em banco vazio (V23) | Pré-existente | Descoberto agora; afeta onboarding/CI, não produção |

---

## 14. Pontos que dependem de validação do negócio / decisões humanas

| # | Decisão | Estado |
|---|---|---|
| D-1 | **H-03:** boleto emitido mas não registrado ⇒ a NF deve mesmo ser cancelada automaticamente? Hoje continua cancelando — e a conciliação agora registra o boleto depois, podendo gerar **NF cancelada + boleto ativo** | Precisa de aprovação |
| D-2 | Bloqueio de reemissão enquanto a operação estiver aberta (inclui `UNKNOWN`) e **quem** pode liberar manualmente | Precisa de aprovação (endpoint/papel) |
| D-3 | **H-C/H-A/H-B:** confirmar com a Focus NFe (404 para `ref` desconhecida; idempotência por `ref`) e com o Sicoob (listagem sem `codigoSituacao`) | Precisa de confirmação de terceiros |
| D-4 | **H-09:** `IssueInvoice` registra a `ref` **devolvida pela Focus**; a conciliação só conhece a `ref` enviada. Se forem diferentes, qual vale? (Na prática a Focus ecoa a `ref` da URL — não verificado) | Pendente |
| D-5 | **H-11:** cancelamento `PROCESSANDO` — a saga e o cancelamento de agrupamento devem esperar? Hoje não esperam | Pendente |
| D-6 | **H-01, H-02, H-04, H-05, H-06, H-07, H-10:** inalterados e pendentes (ver Etapa 0, seção 7) | Pendente |
| D-7 | Textos de erro alterados: emissão/boleto "resultado incerto…", cancelamento "resultado incerto…", saga "NÃO foi possível cancelá-la…/ainda em processamento", 409 do boleto sem "sucesso". O front exibe ou interpreta essas mensagens? | Validar com o front |

---

## 15. Sugestões para a próxima etapa

1. **Antes de produção:** subir em homologação com a V38 aplicada via Flyway **sobre o esquema real**, exercitar emissão/cancelamento/boleto com Focus e Sicoob de homologação e **forçar um timeout** para ver o job concluir a operação. Medir duração de transações e uso do pool (H-D, H-E).
2. **Endpoint/tela de operações abertas** (listar `UNKNOWN`/`EXTERNAL_CONFIRMED`, forçar conciliação, liberar manualmente) — resolve D-2 e dá visibilidade.
3. Tratar `FiscalNoteXmlStorageService` (HTTP em `REQUIRES_NEW`, AUD-011) e migrar o último `jakarta.transaction.Transactional` (ARCH-13 → 0).
4. Registro de operação para `BILLET_CANCEL`; cancelar boleto por `id` do agrupamento (AUD-004).
5. Substituir os pollers que dormem por varredura agendada reaproveitando `ExternalOperationRecoveryJob`.
6. Fase 1.4 em PRs separados, nesta ordem de custo/benefício: (a) mover `CombinedScoreCancellationService` de pacote; (b) política de cobrança por `clientId` (depende de H-01); (c) tirar `ResponseEntity` dos services; (d) pacote de integração para os clientes HTTP.
7. Habilitar `-Darchunit.enforce=true` só depois de baixar as violações herdadas; manter por enquanto o relatório diagnóstico.
8. Fixar o JDK 25 (enforcer/toolchain) e corrigir a V23 para bancos vazios.

---

## Tabela consolidada

| Problema | Situação anterior | Solução aplicada | Testes | Status |
|---|---|---|---|---|
| P-01 HTTP + lock em tx na emissão de NF-e | POST/GET dentro de tx jakarta; lock retido ≤ minutos | T1/HTTP/T2 com `TransactionTemplate`; operação registrada | `TransactionBoundary…` (HTTP sem tx), `IssueInvoiceCharacterizationTest`, MySQL (lock livre) | **Corrigido** |
| P-02 HTTP em tx na geração de boleto (transitivo) | idem, mais R2 | T1/HTTP/T2; R2 depois | `TransactionBoundary…`, `BilletServiceCharacterizationTest` | **Corrigido** |
| P-03 Cancelamento de NF-e em tx + falha local envenenando a tx | DELETE+local numa tx | Sem tx; passos locais em tx próprias; falha parcial explícita | `InvoiceCancelServiceTest` | **Corrigido** |
| P-04 Consultas/downloads em tx durante HTTP | tx durante HTTP e `sleep` | `@Transactional` removido | `InvoiceServiceCharacterizationTest` | **Corrigido** (resto em P-13) |
| P-05 Operação sem rastro após crash/resposta perdida | `ref`/`seuNumero` só em memória | `external_operation` + conciliação por GET | MySQL (rollback real + conciliação), reconciliadores, job | **Corrigido** |
| P-06 Falha de commit local fora do `try` protetor | mensagem protetora inalcançável | T2 explícito dentro do `try`; `EXTERNAL_CONFIRMED` | `IssueInvoice…`, MySQL | **Corrigido** |
| P-07 Vencimento gravado antes da emissão | revertido só por rollback | só gravado em T2 | `BilletService…falhaNaoAlteraVencimento` | **Corrigido** |
| P-08 Timeout no cancelamento tratado como "nada ocorreu" | "Erro ao cancelar" | `UNKNOWN` + conciliação | `InvoiceCancelServiceTest`, `InvoiceOperationReconcilersTest` | **Corrigido** |
| P-09 Mensagem da saga afirma cancelamento não verificado | sempre "cancelada" | resultado real | `IssueInvoiceWithBillet…` | **Corrigido** (política H-03 **não**) |
| P-10 "Sucesso" com HTTP 409 (AUD-015) | texto fixo | corpo real em não-2xx | `BilletControllerCancelTest` | **Corrigido** |
| P-11 `@Async` sem executor | padrão do Boot, ilimitado | 4+1 executores limitados, rejeição logada, handler de exceção | `AsyncExecutorConfigTest`, `…WiringTest` | **Corrigido** (dimensionamento é **hipótese**) |
| P-12 Espera não injetável (30 s de teste) | `Thread.sleep` | `PollingPause` | saga (instantânea) | **Corrigido** |
| AUD-002 falha do R2 desfaz o boleto | `UnexpectedRollbackException` | R2 após T2 | `TransactionBoundary…falhaDoR2NaoDesfazOBoleto` | **Corrigido** |
| Duplicidade por concorrência | só lock | lock + operação aberta, provado em MySQL | MySQL (8 threads ⇒ 1 POST) | **Corrigido** (NF-e provada; boleto por analogia) |
| P-13 HTTP em `REQUIRES_NEW` no XML storage; AUD-011; `createCombinedScore`+R2 | — | — | — | **Não corrigido** |
| Boleto: cancelamento sem operação registrada; AUD-004 | — | — | — | **Não corrigido** |
| Fase 1.4 (acoplamento, ARCH-01/02/07–11) | — | Só investigada | — | **Não corrigido** |
| H-03, H-A/B/C, D-2…D-7 | — | — | — | **Precisa de aprovação humana / confirmação externa** |

---

## Reprodução

```bash
cd Codigo/Back
export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home   # JDK 25 obrigatório
mvn -B test                                          # 388 testes (precisa de Docker para o teste MySQL; sem Docker ele se ignora)
mvn -B test -Dtest=ExternalOperationMysqlIntegrationTest   # concorrência/lock/rollback/migration em MySQL real
mvn -B test -Dtest=ArchitectureDiagnosticTest        # regenera target/archunit-report/
```


---

## 16. Segunda rodada — itens pendentes resolvidos

Suíte: **433 testes, 0 falhas, 3 ignorados** (+45). ArchUnit: **ARCH-12 = 0, ARCH-13 = 0** (era 6); demais regras inalteradas (683 classes). Instantâneo em `ARCHUNIT_APOS_ETAPA_1.md`.

### 16.1 HTTP dentro de `FiscalNoteXmlStorageService` — corrigido

**Causa confirmada.** `saveIfAbsent`, `saveDanfeIfAbsent`, `ensureSaved` e `saveAuthorizedNote` eram `REQUIRES_NEW` (jakarta) e faziam consulta/download na Focus e upload no R2 **dentro** da transação; `findByPeriod`/`findAllByPeriodForExport` eram `@Transactional` e chamavam `ensureSaved` por `this` (auto-invocação), então o `REQUIRES_NEW` **nunca era aplicado** nesse caminho (AUD-011): a reconciliação rodava na transação do chamador.

**Solução.** Nenhum método da classe é transacional (ARCH-13 → 0). A classe passou a ter duas fases explícitas: **comunicação** (`downloadAuthorizedNote`: consulta + downloads + metadados, sem escrita) e **persistência** (`persist` → `FiscalNoteXmlStorageStore`: R2 + linha, serializada por `ref` e atômica pela transação curta do próprio repositório). O isolamento que o `REQUIRES_NEW` buscava (falha best-effort não envenenar o chamador) deixa de ser necessário porque o chamador também não tem transação — verificado: `DanfeXmlService`, `NfSalesCalculator`, `AnnulmentStatusUpdater` e `ReportTaxService` não são transacionais. `InvoiceService.findFiscalNoteXmlsByPeriod` também deixou de ser `@Transactional`.

**Resíduo conhecido:** `FiscalNoteXmlStorageStore.saveDanfeIfAbsentLocked` ainda consulta a Focus (para montar metadados quando só existe o DANFE) **dentro do lock por `ref` da JVM** — é lock em memória, não transação nem conexão de banco, e só contende com a mesma `ref`.

**Testes:** `FiscalNoteXmlStorageServiceTest` (8): sem `@Transactional`; HTTP antes de persistir (ordem); não autorizada/sem XML não persiste; falha de rede best-effort; XML já salvo não faz HTTP; **uma ref com falha não impede as demais**; NF de anulação usa o nome informado. `InvoiceServiceCharacterizationTest` atualizado.

### 16.2 Controle do cancelamento de boleto — implementado

**Avaliação do que existia (confirmado):** o HTTP da baixa já era fora de transação, mas: (a) sem rastro; (b) se o Sicoob baixava e a atualização local falhava, o usuário recebia **erro** ("Erro inesperado ao baixar o boleto") com o boleto já baixado; (c) a atualização local era por `yourNumber`, que **não é único**, podendo mexer em outros agrupamentos, inclusive `PAGO` (AUD-004); (d) 2xx com corpo não tocava o local.

**Solução.** Novo tipo `BILLET_CANCEL` (chave = nosso número), registrado **antes** do POST:

| Desfecho | Operação | Resposta ao usuário |
|---|---|---|
| 204 e local atualizado | `SUCCEEDED` | 204 |
| 204 e local falhou | `EXTERNAL_CONFIRMED` (a conciliação repete, idempotente) | **204** (o Sicoob baixou; antes era erro) |
| 2xx com corpo (inesperado) | `EXTERNAL_CONFIRMED` (conciliação confirma a situação) | 200 como antes, sem tocar o local |
| 409 / 4xx / timeout / 5xx | `UNKNOWN` | 409 como antes, ou erro "resultado incerto"; **o HTTP não é repetido** |

`BilletCancelReconciler` decide **por fatos** consultando a situação do boleto: baixado ⇒ aplica o local e `SUCCEEDED`; liquidado/pago ⇒ `FAILED` (o `SicoobOpenBilletReconciler` já corrige o PAGO); em aberto ⇒ `FAILED`; consulta falhou ⇒ só tentativa. **Consistência local:** `CombinedScoreService.registerBilletCancellationById` baixa **só o agrupamento indicado**, é idempotente e **nunca rebaixa um `PAGO`**. Isso **corrige o AUD-004** para os dois caminhos de baixa (por id e por nosso número, que é único). A baixa não é bloqueada por operação aberta (no Sicoob a repetição já é tratada como "em processo de baixa").

**Testes:** `BilletCancelTest` (8), `BilletCancelReconcilerTest` (5), `CombinedScoreBilletCancellationByIdTest` (4).

**Decisão que muda comportamento:** o teste da Etapa 0 `cancelamentoDeBoletoAtingeTodosComMesmoYourNumber` descreve o `updateStatusAfterBilletCancellation` (por `yourNumber`), que **continua existindo** mas não é mais usado pelas baixas. Se alguém depende de "baixar todos os agrupamentos com o mesmo seuNumero", isso mudou (H-04 — resolvido pelo lado conservador).

### 16.3 Gestão de operações externas — implementada

API **somente `MANAGER`**, em dupla camada (`SecurityConfig` por rota **e** `@PreAuthorize` na classe), coberta pela matriz de autorização (5 rotas × 4 perfis: anônimo, EMPLOYEE e DEVICE_CAPTURE barrados).

| Endpoint | Função |
|---|---|
| `GET /external-operations/summary` | Contagem por situação (STARTED, UNKNOWN, EXTERNAL_CONFIRMED, SUCCEEDED, FAILED) |
| `GET /external-operations?status=&type=&combinedScoreId=&onlyOpen=true&page=&size=` | Lista paginada (máx. 100), mais recentes primeiro. Sem filtros mostra as **abertas**: pendentes (`STARTED`), **incertas** (`UNKNOWN`) e **confirmadas só no externo** (`EXTERNAL_CONFIRMED`). `onlyOpen=false` inclui as encerradas |
| `GET /external-operations/{id}` | Detalhe (tentativas, último erro, quem encerrou) |
| `POST /external-operations/{id}/reconcile` | Conciliação sob demanda (só GET no externo); falha da consulta vira tentativa, não erro; operação encerrada ⇒ 409 |
| `POST /external-operations/{id}/resolve-not-executed` `{"note": "..."}` | Encerramento **manual** atestando que o externo **não** executou ⇒ `FAILED`, **libera nova emissão**. Exige justificativa (≥ 10 caracteres), grava `resolved_by` + justificativa e loga `WARN`. **Só `STARTED`/`UNKNOWN`**; `EXTERNAL_CONFIRMED` (o externo já executou) e encerradas ⇒ 409, validado também na entidade |

Mudança de esquema: `resolved_by VARCHAR(255)` foi adicionada **à própria V38** — ela nunca foi aplicada em nenhum ambiente (arquivo novo desta branch, sem commit), então não houve migration destrutiva nem V39. **Se a V38 já tiver sido aplicada em algum banco de teste, ele precisa ser recriado ou receber a coluna à mão.** Compatibilidade com `hibernate validate` continua provada pelo teste MySQL.

**Testes:** `ExternalOperationAdminServiceTest` (10), `AuthorizationMatrixCharacterizationTest` (+5 rotas), teste MySQL real de ponta a ponta (listar abertas → encerrar manualmente → auditoria gravada → reemissão liberada). **Não há tela no front** — só a API.

### 16.4 Política de cancelamento automático da NF quando o boleto já foi emitido (H-03)

**Não posso "validar" uma decisão de negócio; implementei a opção que considero mais segura, com chave para reverter, e ela precisa da sua confirmação.**

*Por que a política antiga é perigosa:* cancelar a NF quando o boleto **pode** existir deixa um **boleto ativo cobrando o cliente por uma nota inexistente** — e a baixa do boleto, ao contrário da NF-e, é reversível apenas por ação posterior. Já uma **NF mantida sem boleto** é um estado que o sistema já suporta (aba "NF sem Boleto") e se corrige gerando o boleto. Com a conciliação da Etapa 1, o boleto "emitido mas não registrado" passa a ser registrado depois, o que tornaria a política antiga um gerador de NF cancelada + boleto ativo.

*Nova regra* (`IssueInvoiceWithBilletService`):

| Falha ao gerar o boleto | Antes | Agora |
|---|---|---|
| Boleto **pode existir** (`BilletMayExistException`: emitido sem registro local, ou resultado incerto) | cancelava a NF | **mantém a NF**; erro orienta "NÃO emita outra nota nem outro boleto"; a conciliação decide; se o boleto não existir, gerar pela aba "NF sem Boleto" |
| Sicoob **recusou** / nada foi emitido / validação | cancelava a NF | cancela a NF (inalterado) |
| Falha ao baixar DANFE/XML (boleto nem tentado) | cancelava a NF | cancela a NF (inalterado) |

Chave: `invoice-billet.compensation.keep-invoice-when-billet-uncertain` (padrão **true**; `false` restaura o comportamento antigo). **Testes:** 5 novos na saga (mantém em emitido-sem-registro, mantém em incerto, cancela em recusa, cancela quando o boleto nem foi tentado, `false` restaura o antigo).

**O que ainda é decisão sua (D-1 reformulada):** (1) confirmar a regra acima; (2) se a NF mantida sem boleto deve gerar algum alerta ao operador além da mensagem de erro; (3) o prazo de cancelamento extemporâneo da NF — a política nova evita cancelar, mas não é substituto de um processo fiscal para NF realmente indevida.

### 16.5 Estado dos pontos que o relatório marcava como pendentes

| Item (seção 12/14/15) | Agora |
|---|---|
| HTTP em `FiscalNoteXmlStorageService` / AUD-011 / ARCH-13 resíduo | **Corrigido** |
| `BILLET_CANCEL` sem operação / AUD-004 | **Corrigido** (baixa por id; ver 16.2) |
| Endpoint/tela de operações abertas (D-2 / sugestão 2) | **API implementada**; falta tela no front |
| D-1 / H-03 | **Implementado com chave; aguarda sua confirmação** |
| Ainda **não** corrigido | `createCombinedScore` + R2 em transação (AUD-010); pollers que dormem; Fase 1.4; H-A/H-B/H-C (contratos Focus/Sicoob); AUD-001; `GET /billet/generate` (H-06); teste de fumaça da aplicação inteira com a V38 via Flyway |


---

## 17. Terceira rodada — validação de contratos, recuperação de falhas, AUD-001/AUD-010, alertas e API administrativa

Suíte: **468 testes, 0 falhas, 3 ignorados** (+35). ArchUnit: ARCH-12 = 0, ARCH-13 = 0, **ARCH-02 continua em 26** (686 classes).

### 17.1 Focus NFe e Sicoob — contratos (detalhe em `CONTRATOS_FOCUS_SICOOB.md`)

**Resultado honesto: Focus verificada só contra a documentação pública (sem chamada real); Sicoob NÃO verificável por mim** (portal JavaScript sem swagger público; fontes de fórum não cobrem os endpoints). O que a documentação da Focus confirmou e contradisse:

- ✅ 404 `nao_encontrado` para ref desconhecida (H-A confirmada pela doc).
- ⚠️ **Idempotência por `ref` NÃO é garantida pela doc** (H-C): a ref é única e não reutilizável após autorizada. O desenho não depende dela — o reenvio de uma ref já processada tende a voltar 422 (`already_processed`/`pending_operation`), e isso cai na reconciliação por GET (testado em HTTP e em `IssueInvoice`).
- ⚠️ **Descoberta com correção:** `already_processed` é documentado só para o **POST** ("a nota já foi autorizada"). O código tratava o mesmo 422 no **DELETE** como "já cancelada" e atualizava o local — se a leitura estivesse errada, marcaria como cancelada uma nota **autorizada**. Agora confirma por GET: só `cancelado` aplica o efeito; outro status ⇒ recusa; GET falhou ⇒ incerto.
- ⚠️ A doc do DELETE enumera `cancelado` e **`erro_cancelamento`** (síncrono). `erro_cancelamento` caía em "PROCESSANDO" (e ainda disparava poller); agora é **recusa definitiva** com a mensagem da Sefaz.
- ❓ Sicoob: S1–S4 sem confirmação (inclui se a listagem sem `codigoSituacao` traz todas as situações, o HTTP/idempotência da baixa e o escopo — um fórum aponta `invalid_scope` para "baixar"; **confira `SICOOB_SCOPE`**). Há um roteiro de validação para sandbox/homologação no documento; **depende de credenciais que não tenho**.

### 17.2 Recuperação de falhas — testada contra MySQL real (`FailureRecoveryMysqlIntegrationTest`, 9 cenários)

Cada cenário termina com o **`ExternalOperationRecoveryJob` real** concluindo a operação a partir do que o externo (simulado) informa. "Queda da aplicação" = `Error` lançado no meio do HTTP (não é capturado por nenhum `catch (Exception)`: o fluxo para onde um processo morto pararia).

| Cenário | Resultado provado |
|---|---|
| NF — queda entre T1 e T2 | `STARTED`; reemissão bloqueada; job registra a NF |
| NF — timeout + resposta perdida (consulta imediata também falha) | `UNKNOWN` → job registra |
| NF — timeout e a Focus nunca recebeu (404) | `UNKNOWN` → `FAILED` → reemissão liberada e funciona |
| NF — Focus fora do ar na conciliação | continua `STARTED`, só conta tentativas, nada local muda |
| Boleto — queda durante o POST | `STARTED`; bloqueio; job acha por `seuNumero` e registra |
| Boleto — falha de persistência em T2 | `BilletMayExistException` + `EXTERNAL_CONFIRMED`, rollback real; job registra **sem reemitir** (1 única emissão) |
| Boleto — timeout sem boleto criado | `UNKNOWN` → `FAILED` |
| Baixa de boleto — timeout | `UNKNOWN`; job vê "Baixado" e baixa **só o agrupamento certo** (o outro, com o mesmo `seuNumero` e `PAGO`, fica intacto) |
| AUD-001 | ver 17.3 |

Falha encontrada e corrigida **por estes testes/revisão**: o alerta de "operação presa" do job nunca disparava, porque lia `attempts` de uma instância desatualizada (o reconciliador grava por outra). Agora relê do banco. Limite: o job foi chamado diretamente (`reconcileStaleOperations`), não pelo agendador do Spring; simulações são mocks de Focus/Sicoob, não falhas de rede reais.

### 17.3 AUD-001 e AUD-010 — corrigidos

**AUD-001 (confirmado em MySQL real antes da correção):** `RefreshTokenService.rotate` revogava todos os tokens do usuário e em seguida lançava `TokenException` dentro do `@Transactional` — o rollback **desfazia a revogação em massa**. Reproduzi o defeito (teste falhou sem a correção) e corrigi com `@Transactional(noRollbackFor = TokenException.class)`: nos demais caminhos que lançam `TokenException` nada foi escrito antes. Teste MySQL: tokens ativos do usuário comprometido ficam revogados, de outro usuário intactos; o teste de sequência da Etapa 0 foi invertido (ROLLBACK → COMMIT).

**AUD-010:** `createCombinedScore`/`recalculate` baixavam fotos e subiam o PDF ao R2 **dentro** da transação, e só `IOException` era capturada (uma `StorageException` desfazia a criação do agrupamento). Agora: geração **após o commit** (`…AfterCommit`, com `TransactionSynchronization`), sem transação em volta do R2 (`savePhotoFile`/`replacePhotoFile` deixaram de ser `@Transactional`), `RuntimeException` capturada, e em `replacePhotoFile` o novo PDF sobe **antes** de desativar o antigo (antes, falha do R2 deixava o agrupamento sem PDF). 6 testes novos (nada é tocado antes do commit; falha do R2 não desfaz; rollback não gera PDF; recálculo; sem transação executa na hora). Limite: a criação em si não foi exercitada em MySQL (testada a camada de fotos com gerenciador de transação simulado).

### 17.4 Política NF + boleto (H-03) — o que posso e não posso validar

**Não posso "confirmar" uma regra de negócio** — só vocês podem. O que fiz: deixei a regra **implementada, testada, reversível** (`invoice-billet.compensation.keep-invoice-when-billet-uncertain`) e defini como os operadores são avisados:

| Canal | O que acontece |
|---|---|
| **Imediato** | A mensagem de erro da emissão diz que a NF foi **mantida**, o que **não** fazer (nova NF/boleto) e como seguir |
| **Ativo (novo)** | **E-mail aos gestores** (`overdue.notification.emails`, o mesmo grupo do alerta de armazenamento) com o agrupamento, a `ref` e a instrução; sempre registrado em `ERROR`. Best-effort: falha do e-mail nunca quebra o fluxo |
| **Passivo** | Aba "NF sem Boleto" (já existia) e `GET /external-operations` (a operação `BILLET_ISSUE` aparece como `UNKNOWN`/`EXTERNAL_CONFIRMED`) |
| **Operação presa** | Ao atingir **10** tentativas de conciliação sem desfecho: e-mail único + `ERROR` |

Desenho: `OperatorAlertService` é **interface** em `service.operation`, implementada por e-mail em `service.notification` — a dependência aponta de `notification` para cá, o que evitou criar ciclos de pacote (o primeiro desenho aumentou ARCH-02 de 26 para 87; foi detectado pelo ArchUnit e refeito). Testes: 4 do e-mail (conteúdo, sem destinatário, falha do provedor não propaga, operação presa), 2 da saga (alerta enviado quando mantém; **não** enviado quando cancela), 2 do job.

**Perguntas que continuam sendo suas:** (1) a regra "manter a NF quando o boleto pode existir" está aprovada? (2) quem recebe o e-mail — hoje o grupo `OVERDUE_NOTIFICATION_EMAILS`; (3) prazo máximo aceitável de uma NF sem boleto (há alerta de operação presa, mas **não** há alerta por "NF sem boleto há X dias"); (4) alertar também por WhatsApp? Não implementei.

### 17.5 API administrativa — validada

`ExternalOperationControllerWebTest` (9, camada web real: `SecurityConfig` + `@PreAuthorize` + controller + serviço de gestão reais + `GlobalExceptionHandler`) e a matriz de autorização (5 rotas × perfis):

- **Permissões:** EMPLOYEE, DEVICE_CAPTURE e anônimo recebem 403 em **todas** as rotas e **nada chega ao serviço/repositório**.
- **Auditoria:** o `resolvedBy` é o usuário **autenticado** — um `resolvedBy` forjado no corpo é ignorado; justificativa gravada; log `WARN`.
- **Regras:** justificativa curta ⇒ 400 sem gravar; `EXTERNAL_CONFIRMED` e operações encerradas ⇒ 409 sem alterar; inexistente ⇒ 404; página limitada a 100; padrão = só abertas.
- **Recuperação:** `reconcile` aciona o reconciliador do tipo e devolve o estado; encerrada ⇒ 409. Ponta a ponta em MySQL real: listar abertas → encerrar manualmente → auditoria gravada → reemissão liberada.
- **Limites:** filtros JWT/rate limit substituídos por filtros transparentes (identidade vem de spring-security-test) — a autenticação real não foi exercitada; a serialização de `Page` no teste web não usa o modo DTO do app (foi usado `PageImpl` paginado); **não há tela no front**; encerramento manual não é revertível pela API; não há trilha de auditoria separada além de `resolved_by`/`last_error` e do log.

### 17.6 O que continua pendente

Validação real de Focus (homologação) e Sicoob (sandbox) — roteiro em `CONTRATOS_FOCUS_SICOOB.md`; confirmação da regra H-03 e destinatários; tela no front; teste de fumaça da aplicação inteira com a V38 via Flyway; Fase 1.4; pollers que dormem; alerta por "NF sem boleto há X dias".


---

## 18. Decisão de negócio registrada

| Decisão | Aprovada por | Data | Efeito |
|---|---|---|---|
| **H-03** — no fluxo NF + boleto, se o boleto **pode existir** no Sicoob (emitido sem registro local, ou resultado incerto), a **NF é mantida**; só é cancelada quando o boleto comprovadamente **não** foi criado (recusa do Sicoob, validação, falha antes da tentativa) | Responsável pelo projeto (mensagem na sessão) | 2026-12-16 | Mantém o padrão `true` de `invoice-billet.compensation.keep-invoice-when-billet-uncertain`. Nenhuma mudança de código |

Pendências ligadas à decisão (ainda **não** respondidas): destinatários do e-mail de alerta (hoje `OVERDUE_NOTIFICATION_EMAILS`); prazo máximo aceitável de uma NF sem boleto (não há alerta por "NF sem boleto há X dias"); alerta também por WhatsApp.

---

> **Atualização (2026-12-17):** o agendamento automático `ExternalOperationRecoveryJob` descrito neste relatório foi **removido** por decisão de produto. Registro durável, reconciliadores, API administrativa (conciliação sob demanda e encerramento manual) e auditoria foram mantidos; operações sem desfecho passam a exigir verificação manual. Propriedades `external-operations.recovery.*` removidas.
