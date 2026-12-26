# Etapa 3 — Performance: auditoria, otimização e validação

> Data: 2026-12-25 · Referências: `docs/auditoria-ci-cd.md`, `docs/implementacao-etapa-1-confiabilidade-ci-cd.md`,
> `docs/implementacao-etapa-2-seguranca-observabilidade-ci-cd.md`.
> **Estado: IMPLEMENTADA, MERGEADA EM `prod` (PR #536), REVISADA, V40 CONFIRMADA NO AMBIENTE QUE CONSOME O ESPELHO PÚBLICO; AINDA NÃO CONCLUÍDA: não localizei, com o acesso que tenho, um serviço que consuma a `prod` deste repositório (seções 19 e 21).** Nada aqui foi estimado e
> apresentado como medido: cada número tem a sua fonte e o cenário em que foi obtido. **Atenção à publicação:**
> `sync-to-public.yml` copia `docs/` para o repositório público; este texto não contém credenciais, dados de clientes nem
> endereços de infraestrutura.

Convenções: **[MEDIDO]** número obtido executando o cenário descrito · **[TESTADO]** teste automatizado executado ·
**[ESTÁTICO]** só leitura de código/configuração · **[PENDENTE]** depende de merge, painel ou decisão ·
**[SINTÉTICO]** volume de dados fabricado para o experimento (não é dado de produção).

---

## 1. Objetivo e escopo

Auditar o desempenho do sistema (backend, banco, frontend, integrações e CI/CD), identificar gargalos **comprovados**,
corrigir os que têm evidência e relatar com honestidade o que não foi tratado. Não é objetivo otimizar todos os
componentes. As Etapas 1 e 2 foram preservadas (seção 16): nenhum workflow, regra de branch, check obrigatório ou controle
de segurança foi alterado.

**Fora do escopo, por instrução:** a verificação agendada de **2026-12-28** da Etapa 2 (1ª execução da auditoria semanal e
1ª rodada de *version updates* do Dependabot) segue **pendente, separada e não simulada**.

## 2. Estado inicial do repositório

| Item | Situação encontrada (lida por mim) |
|---|---|
| Branch de partida | `prod` em `032985b7` (PR #535 mergeado); trabalho na branch `marcosffp/etapa-3-performance`. `master` não foi tocada. |
| Alterações locais pré-existentes | `docs/auditoria-ci-cd.md` e `docs/implementacao-etapa-1-confiabilidade-ci-cd.md` já vinham modificados no working tree (errata da Etapa 1). **Não foram alterados nem incluídos** no commit desta etapa. |
| PRs abertos | nenhum (consulta `gh pr list`). |
| Back | Spring Boot, Java 25, MySQL (Railway), Flyway (baseline V27, até V39), HikariCP configurado, executores `@Async` já limitados (`AsyncExecutorConfig`), `open-in-view=false`. 1098 testes. |
| Front | Next.js 16 (Turbopack), React 19, 133 componentes `"use client"`, `pdfjs-dist` e `tesseract.js` já importados dinamicamente. |
| CI | `Backend CI` (matriz de 2 fusos em paralelo + SAST) p50 ≈ 5 min; `Frontend CI` p50 ≈ 3,5–4 min (Etapa 2, seção 12). |

## 3. Metodologia

1. Leitura da documentação das Etapas 1–2 e dos workflows (para não regredir nada).
2. Varredura estática do back: `findAll()` fora de repositório, laços com acesso a repositório, relacionamentos
   `@OneToMany`/`@ManyToOne`, `@Async`/`@Scheduled`, `@Index`, migrations e o esquema real de produção
   (`docs/banco-de-dados/schema-producao-2026-12-15.sql`).
3. **Cada suspeita só virou "problema" depois de medida**, antes de qualquer alteração:
   * consultas SQL por requisição: teste de integração com **MySQL 8.4 real (Testcontainers)** e a contagem de
     `PreparedStatement`s do próprio Hibernate (`Statistics`);
   * leituras de tabela por extração de nota: teste com Mockito contando chamadas;
   * índices: MySQL 8.4 descartável com o **esquema real de produção**, volume **[SINTÉTICO]**, `EXPLAIN ANALYZE` e
     contadores `Handler_read_*` (linhas realmente lidas);
   * front: `next build` de produção e análise dos chunks gerados;
   * CI: API do Actions (duração de jobs/passos) e relatórios do Surefire.
4. Correção mínima, teste que reprova o estado antigo e aprova o novo, e medição de novo nas mesmas condições.

Ambiente de medição: macOS (Apple Silicon), JDK 25, Docker Desktop, MySQL 8.4 em contêiner, Node 22/npm 10. **Os
tempos absolutos são da minha máquina e não são comparáveis aos do servidor; o que vale é a comparação antes × depois no
mesmo ambiente e as contagens (consultas, linhas lidas), que independem da máquina.**

## 4. Componentes analisados

| Componente | Como foi analisado | Conclusão |
|---|---|---|
| Dashboard (`DashboardService`) | leitura + teste de contagem de consultas | **Problema comprovado** (N+1), G1 |
| Extração de nota (Gemini + matching de produtos) | leitura + teste de contagem de leituras | **Problema comprovado**, G2 |
| Consultas por período (transações, agrupamentos) | esquema real + `EXPLAIN ANALYZE` | **Problema comprovado**, G3 |
| Pool de conexões / `@Async` / `open-in-view` | leitura de configuração | Adequados; já documentados pelo time. Sem alteração. |
| Frontend (bundles) | `next build` + análise dos chunks | Sem gargalo comprovado (seção 6.4) |
| CI do back (tempo) | duração por passo e por classe de teste | Oportunidade quantificada, **não implementada** (seção 15) |
| CI do front, workflows, Docker | leitura + durações da API | Sem alteração |
| Integrações externas (Focus, Sicoob, BB, Gemini, mapas) | leitura | Latência é do terceiro; **não medida** (seção 16) |

## 5. Gargalos identificados e classificação

### 5.1 Problemas comprovados

| ID | Componente / local | Comportamento | Evidência | Gravidade | Prioridade |
|---|---|---|---|---|---|
| **G1** | `DashboardService.getDashboardData` → `CombinedScoreRepository.findByConfirmedAtBetween` | Cada agrupamento confirmado no período dispara um `SELECT` extra para carregar `groupedProducts` (relação lazy), no mesmo request: **N+1** | 5 agrupamentos ⇒ **8** consultas; 60 ⇒ **63** (3 + N). Cresce linearmente com o período consultado. | Média/alta: é a tela inicial gerencial e o período é livre | P1 |
| **G2** | `GeminiExtractionService.enriquecerItem` → `ProdutoMatchingService.buscarMelhorCandidato` | Cada item da nota relê **a tabela inteira** `fiscal_products` (`findAll()`) e recalcula o vocabulário | Nota de 6 itens ⇒ **6** leituras; 2 notas (3+4 itens) ⇒ **7** | Média: soma-se à latência do próprio Gemini, na captura de notas | P1 |
| **G3** | Filtros por período em `transactions.transaction_date` e `combined_scores.confirmed_at` | Sem índice: toda consulta de intervalo lê a tabela inteira (dashboard, relatórios, exportações, listagem de transações) | Consulta de 1 mês: **300.001** linhas lidas p/ 5.146 retornadas (`transactions`) e **100.001** p/ 1.705 (`combined_scores`); ≈166 ms e ≈57 ms **[SINTÉTICO]** | Baixa hoje, **cresce com a base** | P2 |

### 5.2 Problemas prováveis (não tratados)

| ID | Item | Por que não foi tratado |
|---|---|---|
| P-A | `CieloConsultaService`, `ClimateProductRecommendationService` e `ProdutoClienteMatchingService` leem tabelas inteiras com `findAll()` | São tabelas pequenas/de catálogo e a leitura é **uma por operação** (não por item). Sem medição que mostre custo; não alterado. |
| P-B | `TransactionExportService` / relatórios carregam o período inteiro em memória | Exportações são operações pontuais por design; sem dados reais de volume para medir. |
| P-C | Latência de integrações (Focus NFe, Sicoob/BB, Gemini) | Dependem do terceiro e a medição exigiria chamadas reais (custo/efeitos colaterais). |

### 5.3 Oportunidades sem evidência de gargalo

* `compress: false` no Next (existe por causa do SSE; a compressão é feita pela plataforma na frente).
* `findAllWithInvoiceRef()` (`CombinedScoreService`) carrega todos os agrupamentos, mas **não tem nenhum chamador** (código
  morto). Não alterado: remover código morto não é desempenho e foge do escopo.
* Pool Hikari (10 conexões): dimensionado pelo time com histórico de produção documentado nos comentários; sem sinal de
  saturação nos dados que tenho.

## 6. Linha de base e melhorias

### 6.1 G1 — N+1 no dashboard

* **Alternativas:** (a) `default_batch_fetch_size` global (muda o carregamento de **toda** a aplicação, difícil de revisar);
  (b) `JOIN FETCH` em `@Query` nova; (c) `@EntityGraph` na consulta existente. **Escolhida (c):** a única consumidora da
  consulta é o dashboard, que sempre percorre `groupedProducts`; uma anotação, sem mudança de contrato, só afeta esse método.
* **Mudança:** `@EntityGraph(attributePaths = "groupedProducts")` em `CombinedScoreRepository.findByConfirmedAtBetween`.
* **Cenário:** `DashboardQueryCountMysqlIntegrationTest` (MySQL 8.4 real). Semeia N agrupamentos × 4 produtos e conta
  `PreparedStatement`s de `getDashboardData` (mesmo período e mesmos dados antes e depois).

| Agrupamentos no período | Consultas antes | Consultas depois |
|---|---|---|
| 5 | **8** | **3** |
| 60 | **63** | **3** |

* **Resultado:** o número de consultas deixou de depender do volume (constante em 3). **[MEDIDO] [TESTADO]**
* **Efeito colateral avaliado:** a consulta passa a trazer os produtos por JOIN (mais linhas por resposta, uma só ida ao
  banco). Hibernate 6 deduplica a entidade pai; o resultado do dashboard é o mesmo (testes do dashboard e da suíte completa
  verdes). Não medi o tempo de parede em produção (seção 16).

### 6.2 G2 — catálogo relido por item

* **Mudança:** `ProdutoMatchingService.carregarCatalogo()` (novo) e `GeminiExtractionService.enriquecer(...)` lê o catálogo
  **uma vez por extração** e o repassa ao overload que já existia (`buscarMelhorCandidato(..., List<FiscalProduct>)`, o mesmo
  usado pelos testes). Nenhuma lógica de pontuação foi alterada.
* **Cenário:** `GeminiCatalogoUmaVezPorExtracaoTest` (API do Gemini simulada com `MockRestServiceServer`; nenhuma chamada
  real), serviço real de matching com repositório *mock* que conta `findAll()`.

| Cenário | Leituras de `fiscal_products` antes | Depois |
|---|---|---|
| 1 nota, 6 itens | **6** | **1** |
| 2 notas (3 + 4 itens) | **7** | **1** |

* **Resultado:** 1 leitura por extração, independente do nº de itens/notas. **[MEDIDO] [TESTADO]**
* **Efeito colateral:** o catálogo fica em memória durante a extração (lista pequena, descartada ao fim). Dentro de uma
  extração o catálogo é um instantâneo: um produto cadastrado *durante* a extração (segundos) só apareceria na próxima.
  Aceitável: a janela é de segundos e a sugestão é revisada por uma pessoa na tela de conferência.
* `GeminiTestSupport` passou a simular o overload de 4 argumentos (mudança de teste, não de comportamento).

### 6.3 G3 — índices de período

* **Alternativas:** índice só de `transaction_date`; composto `(transaction_date, category)`; nenhum. Os filtros
  de período são `BETWEEN` simples sobre uma coluna; **um índice simples por coluna** cobre o caso medido, custa pouco na
  escrita e é reversível. O composto foi descartado: não medi ganho adicional de seletividade que o justifique.
* **Mudança:** migration `V40__indexes_periodo_dashboard.sql` (idempotente e guardada, mesmo padrão da V36: tabela
  inexistente ou índice já presente ⇒ no-op) e `@Index` nas entidades `Transaction` e `CombinedScore` (para bancos
  locais/`hml` criados pelo Hibernate ficarem iguais). Só cria índice: nenhum dado ou coluna é alterado; reversão =
  `DROP INDEX`.
* **Cenário:** MySQL 8.4 com o **esquema real de produção**; 300.000 transações e 100.000 agrupamentos **[SINTÉTICO]**
  distribuídos em ~5 anos; consulta de 1 mês (`BETWEEN '2026-03-01' AND '2026-03-31'`); `ANALYZE TABLE` antes de cada
  medição; mediana de 7 `EXPLAIN ANALYZE`.

| Consulta (1 mês) | Linhas lidas antes → depois | Tempo servidor antes → depois |
|---|---|---|
| `transactions` por `transaction_date` | 300.001 → **5.146** (≈58× menos) | ≈166 ms → **≈7,2 ms** |
| `combined_scores` por `confirmed_at` | 100.001 → **1.705** (≈58× menos) | ≈56,9 ms → **≈2,0 ms** |

* **Resultado:** varredura completa (`Table scan`) virou `Index range scan`. **[MEDIDO] [SINTÉTICO]**
* **Limite da evidência:** o volume é sintético e a distribuição, uniforme. Em produção a tabela é provavelmente
  menor, então o ganho **absoluto** de hoje é menor; o ganho **relativo** (linhas lidas ∝ período, não ∝ tabela) vale
  para qualquer tamanho e é o que impede a degradação com o crescimento.
* **Validação da migration:** aplicada duas vezes seguidas ao banco de teste (2ª = no-op); `ApplicationStartupTest` aplica
  o Flyway **sobre o esquema real de produção** (baseline V27) e agora exige a lista `28..40` — passou **[TESTADO]**.
* **Risco operacional:** criar índice em produção é DDL online do InnoDB; as tabelas são pequenas. **A migration roda
  sozinha no próximo deploy do back** (seção 18, decisão do responsável antes do merge).

### 6.4 Frontend — sem alteração (auditoria sem gargalo comprovado)

`next build` de produção [MEDIDO]: 56 arquivos JS, **682 KB gzip somados em todas as rotas**; o JS comum carregado em toda
página (`rootMainFiles`) soma **130 KB gzip** (React, runtime do Next e Turbopack). Bibliotecas pesadas já estão fora do
caminho inicial: `pdfjs-dist` e `tesseract.js` por `import()` dinâmico; o Next divide o resto por rota. Não encontrei
evidência de renderização excessiva ou de requisições duplicadas que justificasse mexer em componentes (e não medi
interação em navegador real). **Não alterei nada no front**: faria apenas mudança artificial.

### 6.5 CI/CD — oportunidade quantificada, não implementada

Durações do último `push` em `prod` (API do Actions): **testes do back ≈ 306 s (cada fuso, em paralelo)**, `Maven verify`
275 s de 306; Playwright 242 s; demais jobs ≤ 106 s. Na minha máquina (suíte completa, mesmo código) a soma por classe é
150 s, dos quais **126 s (84 %) estão em 11 classes que sobem seu próprio MySQL 8.4** (um contêiner leva ≈6,5 s para ficar
pronto, **[MEDIDO]**, sem contar o contexto Spring). As outras 141 classes somam ≈24 s.

* **Oportunidade:** um contêiner MySQL por JVM, com um banco (`CREATE DATABASE`) por classe, evitaria ≈10 inicializações.
* **Por que não implementei:** altera 11 classes de teste com configurações diferentes (esquema do Hibernate × esquema de
  produção + Flyway, comando extra em uma delas), com risco de contaminação entre classes e de enfraquecer a rede de
  proteção das Etapas 1–2. O ganho em CI **não foi medido** (só estimável) e o p50 tem variação de 9–14 %. Sem medição
  prévia em CI, não é honesto declará-lo; fica como item P2 da seção 17, com a forma de validar.
* **Preservado:** a matriz de dois fusos (UTC e America/Sao_Paulo) é proposital e **não** foi tocada.

## 7. Plano e prioridades

| Prioridade | Item | Status |
|---|---|---|
| P1 | G1 N+1 do dashboard | **Feito** |
| P1 | G2 catálogo relido por item | **Feito** |
| P2 | G3 índices de período | **Feito** (migration V40) |
| P2 | Contêiner MySQL compartilhado nos testes do back (CI) | Adiado (6.5) |
| P3 | Demais `findAll()` (P-A, P-B) | Adiado: sem evidência |
| — | Front, pool, executores | Sem alteração: sem evidência |

## 8. Arquivos alterados

| Arquivo | Mudança |
|---|---|
| `Codigo/Back/.../repository/purchase/CombinedScoreRepository.java` | `@EntityGraph` em `findByConfirmedAtBetween` |
| `Codigo/Back/.../service/purchase/nota/ProdutoMatchingService.java` | `carregarCatalogo()` |
| `Codigo/Back/.../service/purchase/nota/GeminiExtractionService.java` | catálogo lido uma vez por extração |
| `Codigo/Back/.../model/finance/Transaction.java`, `.../model/purchase/CombinedScore.java` | `@Index` de período |
| `Codigo/Back/src/main/resources/db/migration/V40__indexes_periodo_dashboard.sql` | novos índices (idempotente) |
| `Codigo/Back/src/test/.../service/dashboard/DashboardQueryCountMysqlIntegrationTest.java` | **novo**: trava o N+1 |
| `Codigo/Back/src/test/.../service/purchase/nota/GeminiCatalogoUmaVezPorExtracaoTest.java` | **novo**: trava a leitura repetida |
| `Codigo/Back/src/test/.../service/purchase/nota/GeminiTestSupport.java`, `.../startup/ApplicationStartupTest.java` | acompanham a API nova e a lista de migrations (`…40`) |
| `docs/implementacao-etapa-3-performance.md` | este relatório |

Nenhum arquivo em `.github/`, nenhuma regra de branch e nenhum contrato de API foi alterado.

## 9. Testes executados

* Os dois testes novos **reprovavam o código antigo** (8/63 consultas; 6/7 leituras) e aprovam o novo — a evidência da
  linha de base é exatamente a falha original, registrada antes da correção. **[TESTADO]**
* Suíte completa do back, dois fusos (`spotless:check` + `verify`): resultado na seção 10. **[TESTADO]**
* `ApplicationStartupTest` e `IdempotentOperationMysqlIntegrationTest` (Flyway sobre o esquema de produção): verdes.

## 10. Resultado da validação final

Execução local completa, com `spotless:check` e `mvn verify`, JDK 25, MySQL 8.4 via Testcontainers **[TESTADO]**:

| Fuso (`-Dtest.tz`) | Testes | Falhas | Erros | Ignorados | Duração |
|---|---|---|---|---|---|
| America/Sao_Paulo | 1098 | 0 | 0 | 3 (preexistentes) | 2 min 40 s |
| UTC | 1098 | 0 | 0 | 3 (preexistentes) | 2 min 33 s |

Uma falha apareceu na primeira execução completa e foi **esperada e legítima**: `ApplicationStartupTest` afirma a lista
exata de migrations aplicadas sobre o esquema de produção e não conhecia a V40; foi atualizada para `28..40` (a asserção
continua exata, não foi afrouxada) e o teste passou.

Front: `next build` de produção concluído (exit 0), sem alterações de código no front nesta etapa.

## 11. Problemas resolvidos

G1, G2 e G3 (seção 5.1), cada um com número antes/depois e teste que o impede de voltar (G1 e G2) ou migration validada
sobre o esquema real (G3).

## 12. Oportunidades não implementadas

Ver seções 5.2, 5.3 e 6.5. Resumo: CI com contêiner MySQL compartilhado (adiado, não medido em CI); `findAll()` de tabelas
pequenas (sem evidência); código morto `findAllWithInvoiceRef` (fora de escopo); `compress: false` (existe por SSE).

## 13. Riscos conhecidos e limitações

1. **O volume de G3 do experimento é sintético**; a medição em dados reais (seção 19.3) mostra ganho absoluto bem menor, por a base ser pequena (o relativo vale).
2. **Medição em ambiente real só em leitura e em pequena escala** (seção 19.3); nenhuma carga foi gerada em serviço real.
3. **Sem teste de carga/concorrência** do dashboard: medi consultas e linhas lidas, não vazão sob concorrência.
4. **Latência das integrações externas não foi medida** (exigiria chamadas reais).
5. Os tempos absolutos são da minha máquina (Apple Silicon, Docker Desktop), não do servidor.
6. A V40 foi aplicada automaticamente no deploy do ambiente que consome o espelho público (seção 19); em outros ambientes ela será aplicada no próximo deploy do back.
9. Os testes de integração usam MySQL **8.4**; o ambiente Railway verificado roda **MySQL 9.7** (Flyway avisa que é mais novo que o verificado). A V40 funcionou nele, mas a suíte não cobre a versão 9.
7. Front: não medi tempo de interação em navegador real (só o que o build produz).
8. O teste intermitente `AdminBootstrapPasswordTest.falhasNaoVazam` (issue #533, Etapa 1) é preexistente e **não foi tocado**.

## 14. Comparação resumida antes × depois

| Métrica | Antes | Depois |
|---|---|---|
| Consultas do dashboard (5 / 60 agrupamentos) | 8 / 63 | 3 / 3 |
| Leituras de `fiscal_products` (nota de 6 itens / 2 notas) | 6 / 7 | 1 / 1 |
| Linhas lidas, 1 mês, `transactions` | 300.001 | 5.146 |
| Linhas lidas, 1 mês, `combined_scores` | 100.001 | 1.705 |
| Tempo servidor, 1 mês (sintético) | 166 ms / 57 ms | 7,2 ms / 2,0 ms |
| JS do front (gzip) | 682 KB (todas as rotas) / 130 KB comum | inalterado |

## 15. Preservação das Etapas 1 e 2

Nenhum arquivo de `.github/`, regras de branch, checks obrigatórios (`Backend (Spotless e testes)`, `Tipos, lint, testes e
build`), gate de publicação, Gitleaks, Semgrep, SpotBugs, `npm audit` ou configuração do Dependabot foi alterado. O
Spotless foi aplicado e verificado. **A pendência de 2026-12-28 da Etapa 2 continua pendente e não foi antecipada.**

## 16. Itens que dependem de ação humana ou de dados reais

* Medir G3 com o volume real de produção (consulta `EXPLAIN` no banco, somente leitura) para registrar o ganho absoluto.
* Medir a latência das integrações com monitoramento em produção (não há métrica de latência por endpoint hoje).
* Decisão sobre a oportunidade de CI (6.5).

## 19. Revisão independente e verificação pós-deploy (2ª rodada, 2026-12-25)

### 19.1 Estado do GitHub encontrado (não presumido)

PR #536 **já estava mergeado** (`1d87340a`, base `prod`) e o #537 (só docs) também (`e912eddf`); nenhum PR aberto; `prod`
com a proteção intacta (checks obrigatórios `Backend (Spotless e testes)` e `Tipos, lint, testes e build`, branch atualizada
exigida). Push do #536 em `prod`: Backend CI, Frontend CI e Publish Portfolio Repo `success`. Alterações locais
preexistentes em `docs/` (errata da Etapa 1) seguem fora dos commits. `master` intocada.

### 19.2 Revisão do código mergeado

| Item | Resultado |
|---|---|
| G1 `@EntityGraph` | Correto: único chamador é o dashboard. **Lacuna encontrada e corrigida:** o teste contava consultas mas não provava que o JOIN não duplica agrupamentos (isso inflaria totais). Passou a afirmar que a soma do fluxo de vendas = N × 10 e que a quantidade do 1º produto = 4 × N, com 5 e 60 agrupamentos: **passa**, ou seja, o Hibernate 6 deduplica a raiz. |
| G2 catálogo único | Lista só é lida (`for`/stream; sem `sort`/`remove`/`add`), compartilhada apenas dentro de uma extração: sem problema de mutabilidade ou concorrência. Lógica de pontuação não alterada. Cobertura: 6 itens e 2 notas (3+4). Observação (não alterada, sem evidência): `vocabularioDoCatalogo` ainda é recalculado por item (CPU, catálogo de ~90 produtos). |
| G3 V40 | SQL idempotente e guardado (padrão da V36); nomes e colunas batem com `@Index` das entidades e com o esquema (`transaction_date`, `confirmed_at`); só `CREATE INDEX` (reversível); custo de escrita: um índice B-tree de coluna `DATE` por tabela. `ApplicationStartupTest` exige a sequência exata `28..40` sobre o esquema real. |
| Alterações acidentais, dependências, estilo | Nenhuma: 11 arquivos, nenhuma dependência nova, Spotless limpo. |

### 19.3 Verificação do deploy e da V40 (somente leitura)

**O que consegui verificar:** o CLI do Railway está autenticado na conta do responsável. O projeto contém um serviço do
**espelho público** (repositório `hortifruti-sl-management-system`, populado pelo `sync-to-public.yml`) que executa o
back e usa um MySQL do próprio projeto. Nele, pelo log do deploy e por consultas somente leitura:

* Flyway: "Successfully validated 41 migrations", versão atual 39 → *Migrating schema to version "40 - indexes periodo
  dashboard"* → *Successfully applied 1 migration … now at v40* (≈5 s). Aplicação iniciou ("Started … in 18 s",
  Tomcat na porta 8080). **[VERIFICADO]**
* `flyway_schema_history`: versões 39 e 40 com `success = 1`. **[VERIFICADO]**
* `information_schema.STATISTICS`: `idx_transactions_transaction_date` (`transaction_date`) e
  `idx_combined_scores_confirmed_at` (`confirmed_at`) existem. **[VERIFICADO]**
* `GET /actuator/health` = 200 `UP`; `/actuator/metrics` = 401 (não exposto); nenhum erro de SQL ou de migration no log.
  Há avisos do Hikari ("Failed to validate connection"), padrão **já documentado** nos comentários de
  `application.properties` (o proxy do MySQL derruba conexões ociosas); sem relação com a V40. **[VERIFICADO]**
* Não executei nenhuma migration manualmente nem provoquei deploy.

**Medição em dados reais (leitura, `EXPLAIN ANALYZE`, consulta de 1 mês, mediana de 5; `IGNORE INDEX` simula "sem índice")**:
base pequena (~10 mil transações, ≤ 1,5 mil por mês; ~500 agrupamentos). Tempo no servidor: `transactions` 17,4 → 5,1 ms;
`combined_scores` 3,2 → 0,2 ms. O sentido do ganho se confirma, mas **em valores absolutos ele é irrelevante hoje**; o
benefício é evitar degradação futura (G3 é preventivo, como dito na seção 6.3). Isso **não** é medição de produção sob carga.

**O que NÃO consegui verificar:** (a) o serviço do back nesse projeto Railway que usa o repositório pessoal
`hortifruti` mostra último deploy `FAILED` em 30/08/2026 e implantações `REMOVED` até 05/10/2026, sem nada posterior;
(b) o registro de *deployments* do GitHub tem a última entrada em 27/11/2025. Portanto **não consegui identificar um
serviço do back que consuma a `prod` deste repositório diretamente**. Se existir em outra conta/projeto, a V40 ali é
**[PENDENTE]** e deve ser conferida pelo responsável (log do Flyway + `SHOW INDEX`).

### 19.4 Preservação

Nenhum arquivo de `.github/`, regra de branch, check, Gitleaks, Semgrep, SpotBugs, Dependabot ou permissão foi tocado
nesta rodada. P10/P11 da Etapa 2 (28/12) e a issue #533 seguem separadas e intocadas.

## 20. Decisões sobre as oportunidades adiadas

### 20.1 Contêiner MySQL compartilhado nos testes do back — **MANTER a abordagem atual**

* **Como é hoje:** 11 classes, cada uma com `@Container static MySQLContainer` próprio (isolamento total); duas famílias de
  esquema (Hibernate `create` × esquema de produção + Flyway) e uma classe com comando extra (`--log-bin-trust-function-creators`).
* **Ganho potencial limitado pelo caminho crítico, medido:** no push `1d87340a`, testes do back 310 s e 221 s (varia muito),
  Playwright do front ≈ 242–258 s. Mesmo eliminando ~10 inicializações (~6,5 s cada, ≈65 s), o run passaria a ser limitado
  pelo front: ganho no tempo de feedback **≤ ≈ 50 s (~15 %)**, dentro do ruído (CV 9–14 %), e exigiria ≥ 3 execuções
  comparáveis em CI antes e depois para afirmar qualquer melhoria.
* **Custo/risco:** reescrever 11 classes que protegem fluxos críticos (autenticação, idempotência, emissão de NF, migrations)
  com risco de contaminação entre classes e de **perder o isolamento** que a Etapa 1 valoriza; flakiness nova mataria o
  ganho. **Decisão:** não implementar; reabrir se o back voltar a ser o gargalo do feedback ou se o runner mudar.
  Receita de experimento: um contêiner por JVM + `CREATE DATABASE` por classe, uma classe por PR, ≥ 3 runs de cada lado.

### 20.2 Observabilidade de latência — **NÃO implementar agora; desenho pronto**

* **Existente:** `spring-boot-starter-actuator` presente; **só** `health` exposto, público e sem detalhes
  (`management.endpoints.web.exposure.include=health`); nenhuma instrumentação própria (`MeterRegistry`/`@Timed`). O Micrometer
  já registra `http.server.requests` em memória, mas **não há percentis configurados nem endpoint para lê-los**, e não há
  *scraper* (Prometheus etc.) na infraestrutura.
* **Por que não agora:** expor `metrics` amplia a superfície de ataque justamente numa aplicação cuja Etapa 2 foi de
  segurança; precisa de regra de autorização própria (papel MANAGER), atualização da matriz de autorização testada e
  decisão sobre onde guardar/ler os dados (sem coletor, o valor é instantâneo e some a cada deploy). A base é pequena e não há
  incidente de latência que justifique. Os rótulos de URI do Micrometer usam o *template* da rota (sem IDs/PII), o que é bom.
* **Desenho mínimo recomendado se/quando houver necessidade:** `management.metrics.distribution.percentiles.http.server.requests=0.5,0.95,0.99`,
  expor `metrics` apenas autenticado e restrito a MANAGER, teste na matriz de autorização, e consulta manual de
  `/actuator/metrics/http.server.requests` (sem serviço novo, sem custo). Alternativa sem exposição: logar duração por
  requisição acima de um limite (sem corpo, sem parâmetros, sem cabeçalhos). Coletor externo (Prometheus/Grafana Cloud) só
  com necessidade demonstrada e custo aprovado.

### 20.3 Demais oportunidades — **sem implementação, com evidência**

| Item | Evidência real (leitura) | Decisão |
|---|---|---|
| `findAll()` de catálogos (`fiscal_products`, `clients`, etc.) | 90 produtos, 29 clientes | Sem custo mensurável; manter |
| Exportações/relatórios do período inteiro em memória | máx. ≈ 1,5 mil transações/mês | Irrelevante nesta escala; manter e reavaliar se passar de ~100 mil |
| `vocabularioDoCatalogo` por item | catálogo de 90 itens | CPU desprezível; manter |
| Latência de integrações externas | não medida | Requer chamadas reais/custo; depende de P3 (observabilidade) |
| Front em navegador real | só build analisado | Sem sintoma reportado; manter. Medição real exigiria Lighthouse/Web Vitals em ambiente publicado |
| `findAllWithInvoiceRef` sem chamadores | — | Código morto, fora do escopo desta etapa |

## 17. Pendências e próximos passos

| # | Item | Observação |
|---|---|---|
| P1 | **Localizar o serviço do back que consome a `prod` deste repositório e confirmar a V40 nele** | Depende do responsável (conta/projeto fora do alcance do CLI usado). Conferir log do Flyway (`now at v40`) e `SHOW INDEX` nas duas tabelas. Verificado apenas no ambiente do espelho público (seção 19.3). |
| P2 | Contêiner MySQL compartilhado nos testes | **Decidido manter** (20.1); reabrir só com novo gargalo |
| P3 | Observabilidade de latência por endpoint | **Decidido não implementar agora** (20.2); desenho mínimo registrado |
| P4 | Testes de integração rodam em MySQL 8.4; o ambiente verificado usa 9.7 | Avaliar subir a imagem de teste para a mesma linha; fora do escopo de performance |
| P10/P11 | **Etapa 2: conferência de 2026-12-28** | Inalterada, separada, não simulada |

## 18. Estado final

* **Implementado e validado:** G1, G2 e G3. Suíte do back verde nos dois fusos (1098 testes); PR #536 com 14 checks verdes
  e mergeado (`1d87340a`, commit de origem `f4597842`); CI do push em `prod` verde (Backend `51854001111`, Frontend
  `51854001107`, Publish `51854001070`). Tempo do CI sem alteração distinguível do ruído (esperado).
* **Revisão independente (2ª rodada):** sem defeitos nas três otimizações; uma lacuna de teste do G1 (duplicação pelo JOIN)
  foi fechada com asserções de totais (seção 19.2).
* **V40 confirmada** (log do Flyway, histórico, índices existentes, health `UP`) **no ambiente que consome o espelho público**
  (MySQL 9.7). **Não confirmada** em nenhum serviço que consuma a `prod` deste repositório diretamente, que não consegui
  localizar (P1). Portanto não afirmo "V40 em produção".
* **Etapa 3 NÃO é declarada concluída:** só falta P1 (ação do responsável). Todo o resto dos critérios está atendido e
  documentado; o ganho em produção sob carga continua sem medição.
* **Pendência separada, intocada:** conferência de 2026-12-28 da Etapa 2 (P10/P11); issue #533.
