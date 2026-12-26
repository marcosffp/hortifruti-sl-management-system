# Etapa 2 — Fase 2.1-c (+ teste de inicialização Spring): relatório

Data: 2026-12-16 · Branch `backend-architecture-review` · **sem commit** · JDK 25 · Docker disponível.

---

## 1. Teste de inicialização completa (Q-2) — `startup/ApplicationStartupTest`

**Resultado: o contexto Spring completo sobe, com comprovação.** Log do teste: `Started ApplicationStartupTest in 4.65 seconds`; 4 testes, 0 falhas.

| Elemento | Como é feito |
|---|---|
| Banco | MySQL 8.4 **real** (Testcontainers). Exige Docker; sem Docker o teste se ignora (`disabledWithoutDocker`) |
| **Origem do esquema** | `docs/banco-de-dados/schema-producao-2026-12-15.sql`: cópia **real** do esquema de produção (`SHOW CREATE TABLE`) após as migrations V1..V27. Não é gerado pelo Hibernate |
| Flyway | **Ligado e real.** O teste marca a baseline na versão 27 (estado do histórico de produção) e o Flyway **da aplicação** aplica as pendentes: log `Successfully applied 11 migrations … now at version v38`. O teste confere as 11 (V28..V38) como `success` |
| V23 | **Não contornada nem alterada.** Ela consta como já aplicada pela baseline, como em produção; o cenário "banco vazio" não é o de produção e continua sendo uma limitação conhecida |
| Hibernate | Perfil `prod` real ⇒ `ddl-auto=validate`: valida as entidades contra o esquema migrado. Passou |
| Perfil / config | `prod` com **valores fictícios** só no teste (segredos, URLs `*.invalid`, PFX gerado na hora com `keytool`); nenhum arquivo de configuração de produção foi alterado |
| Component scan | Aplicação real (`HortifrutiSlApplication`). Excluí do scan apenas classes de `test-classes` (`@TypeExcludeFilters`), porque o scan pegava `@Configuration` aninhadas de outros testes (`MysqlIntegrationSupport$Config`) |
| Substituído | Somente `EgressIpLogger` (`@MockitoBean`; consulta um serviço externo de IP no `ApplicationReadyEvent`). Nenhum bean de negócio é mockado |
| O que o teste afirma | perfil `prod`, Flyway ligado, `validate`, >300 beans; histórico do Flyway (baseline 27 + V28..V38 com sucesso; tabela `external_operation` existe); 14 beans críticos criados e fiados (IssueInvoice, InvoiceService, BilletService, serviços de billing/storage/migração, job de recuperação, clientes Focus/Sicoob…); e **as 145 rotas MVC** (método + caminho) iguais a `src/test/resources/startup/endpoints.txt` |

**Descobertas do próprio teste (nenhuma exigiu mudança em produção):** o dump tem FKs para tabelas ainda inexistentes (ordem alfabética do `mysqldump`) → o carregamento suspende `FOREIGN_KEY_CHECKS` só nessa conexão; o dump traz `flyway_schema_history` vazia e o Flyway recusa baselinar uma tabela existente → o teste a descarta antes do baseline.

**Limites (não declarados como provados):** não há chamadas reais a Focus, Sicoob, R2, Google ou WhatsApp (URLs fictícias, sem rede); não exercita requisições HTTP nem autenticação reais (a autorização está na matriz); o esquema é o de 15/12/2026 e o teste só o evolui com as migrations do repositório; o contexto tem `UserInitializer` populando produtos/usuário no banco do teste, como faria em produção. O arquivo de rotas é um **contrato congelado**: para regerá-lo de propósito, `-Dendpoints.update=true`.

---

## 2. Fase 2.1-c — o que foi feito

### Ordem seguida
1. **Caracterização antes de mover** (15 testes novos, verdes contra o código antigo, no pacote antigo): fluxo de cancelamento (8), `HardDelete` (5), contrato HTTP do `DELETE` (2).
2. Movimentação e ajuste de imports. 3. Testes específicos. 4. `mvn -B test` completo. 5. ArchUnit.

### Alterações de dependência

| Mudança | Antes | Depois |
|---|---|---|
| `CombinedScoreCancellationService` | `service.purchase` (dependia de `invoice` e `billet`) | `service.billing` |
| `CombinedScoreHardDeleteService` | `service.purchase` (dependia de `model.billet.BilletFile` e `BilletFileRepository`) | `service.billing`; **não conhece mais `BilletFile`/`BilletFileRepository`** |
| Limpeza de arquivos de boleto | dentro do HardDelete (repo de `billet`) | `BilletFileStorageService` (domínio `billet`): novos `hasAnyFile(id)` e `deleteAllFiles(id)` — mesma lógica (R2 silencioso + `deleteAll`), mesma mensagem de log, **sem `@Transactional` novo** (participa da transação do `hardDeleteLocally`, como antes) |
| `DELETE /combined-scores/{id}` | `CombinedScoreController` (`controller.purchase`) | `CombinedScoreCancellationController` (`controller.billing`), mesma raiz `/combined-scores`, mesmo `@Tag` do Swagger |

Decisão: movi **os dois** services para `billing` (e não só o de cancelamento) porque o HardDelete só é usado pelo orquestrador; manter o HardDelete em `purchase` exigiria que `purchase` chamasse `billet` para limpar os arquivos, recriando a dependência. Assim a exclusão local continua **numa só transação** (`hardDeleteLocally`), sem separar a limpeza do boleto da remoção do agrupamento.

### Arquivos
- **Novos (main, 4):** `controller/billing/CombinedScoreCancellationController`, `controller/billing/README.md`, `service/billing/README.md`; movidos: `CombinedScoreCancellationService`, `CombinedScoreHardDeleteService`.
- **Alterados (main):** `CombinedScoreController` (removido só o endpoint e o campo do service), `BilletFileStorageService` (+2 métodos), `controller/purchase/README.md`.
- **Testes novos:** `startup/ApplicationStartupTest` (+ `resources/startup/endpoints.txt`), `CombinedScoreCancellationFlowCharacterizationTest` (8), `CombinedScoreHardDeleteServiceTest` (5), `CombinedScoreCancelEndpointCharacterizationTest` (2), `BilletFileStorageServiceCleanupTest` (4).
- **Testes movidos/ajustados:** `CombinedScoreCancellationServiceTest` (só pacote/imports); `AuthorizationMatrixCharacterizationTest` (só a montagem dos beans: o `DELETE /combined-scores/1` ganhou seu controller; **a linha de permissões não mudou**).
- **Teste cuja asserção foi movida (transparência):** em `CombinedScoreHardDeleteServiceTest`, as verificações "apaga o objeto/linha do boleto no R2" deixaram de estar no HardDelete e passaram a `BilletFileStorageServiceCleanupTest` (mesmas ações verificadas, agora no dono da lógica); o HardDelete passa a verificar a chamada `billetFiles.deleteAllFiles(id)` na mesma ordem. Nenhum teste foi removido.

---

## 3. Métricas

**Suíte:** `mvn -B test` → **491 testes** (468 + 23), **0 falhas, 0 erros, 3 ignorados** (os mesmos: exigem `-Dschema.validate.url`). Os testes MySQL por Testcontainers (invoice/boleto/recuperação) rodaram e passaram.

**ArchUnit:**

| Regra | Antes da 2.1-c | Depois | Meta |
|---|---:|---:|---|
| ARCH-01 ciclos entre services | 3 | **0** | 0 ✔ |
| ARCH-09 purchase → invoice/billet | 6 | **0** | 0 ✔ |
| ARCH-02 (valor **reportado**) | 8 | 2 | ≤ 5 ✔ — **ver ressalva** |
| ARCH-10 | 0 | 0 | — |
| ARCH-03/04/07/08/11 | 3/22/127/71/16 | iguais | — |
| ARCH-12/13 | 0/0 | 0/0 | — |

### ⚠ Ressalva sobre ARCH-02 (importante)
O valor reportado (2) **subestima** o real. Investiguei porque os ciclos de `backup/googleauth/notification/scheduler` sumiram do relatório **sem que eu tivesse tocado nessas classes**, e as dependências continuam no código (`googleauth→backup` por `BackupException`, confirmado por sonda no bytecode). Restringindo a mesma regra às fatias `{backup, googleauth, notification, scheduler}`, o ArchUnit **encontra os 4 ciclos**; no grafo completo ele lista só 2. Ou seja, a enumeração de ciclos do ArchUnit no grafo completo **não é exaustiva** (causa exata não investigada).
- **Ciclos reais restantes: 5** — `notification↔scheduler`, `purchase↔realtime`, `backup↔googleauth`, `backup→scheduler→notification→backup`, `backup→scheduler→notification→googleauth→backup`.
- Isso fecha com a contagem anterior: 8 reportados antes − 3 eliminados (billet/purchase/invoice) = 5.
- **Não alterei a definição da regra** (sua restrição). Recomendação para a 2.6: não usar "contagem de ciclos" como gate; usar regras de dependência explícitas entre pares/pacotes (`noClasses().that().resideIn(A).should().dependOn(B)`), que não sofrem dessa limitação. Também afeta a confiança nos números históricos intermediários (26→8 batem com a enumeração por grupos, mas qualquer contagem de ciclos do ArchUnit deve ser lida como mínima).

---

## 4. Compatibilidade do endpoint e autorização

| Verificação | Resultado |
|---|---|
| Rota e método | `DELETE /combined-scores/{id}` — presente nas 145 rotas congeladas; o teste de contrato de rotas passou **sem regerar o arquivo** depois da mudança (o arquivo foi gerado antes de mexer) |
| Formato/status/mensagens | Teste de caracterização escrito **antes** (no controller antigo) e mantido depois sem mudar asserções: sucesso `200 {"message":"Agrupamento cancelado com sucesso."}`; falha de domínio `400` com a mensagem; mensagens do service (PAGO, NF/Sefaz, boleto 409, Sicoob) cobertas pelo teste de fluxo |
| Matriz de autorização | `AuthorizationMatrixCharacterizationTest` **32 testes verdes**; linha `DELETE /combined-scores/1` inalterada (anônimo ✗, MANAGER ✓, EMPLOYEE ✓, DEVICE_CAPTURE ✗). Limite: a matriz usa filtros JWT/rate-limit substituídos (Etapa 0) |
| Front-end | Não alterado; a URL, o método e o corpo são idênticos |
| Swagger | `@Tag` mantido |

Fluxos críticos preservados: nenhuma linha da orquestração (ordem NF→boleto→local, releitura entre etapas, mensagens, ausência de `@Transactional` abrangente) foi alterada; só o pacote.

---

## 5. Riscos e pendências

| Item | Observação |
|---|---|
| Medida de ciclos do ArchUnit é incompleta | Ver ressalva; ajustar na 2.6 |
| O cancelamento pelo fluxo completo não foi exercitado contra MySQL | Os testes do fluxo usam mocks; o `ApplicationStartupTest` prova fiação e rotas, não o `DELETE` ponta a ponta. Não existe teste MySQL do cancelamento de agrupamento; posso criá-lo se quiser |
| Dois controllers na mesma raiz `/combined-scores` | Funciona (provado pelo teste de rotas), mas quem procurar o `DELETE` em `CombinedScoreController` não o acha; comentário e README apontam o novo local |
| `BilletFileStorageService` ainda tem `@Transactional` com R2 dentro (pré-existente) | Não alterado |
| Restam as fases 2.1-d (`purchase↔realtime`) e 2.1-e (`backup/googleauth/notification/scheduler`, sem testes hoje) | Aguardam sua aprovação |
| Formatação (`spotless`) não executada | Imports ajustados à mão |

*Não avancei para a 2.1-d. Aguardando aprovação.*
