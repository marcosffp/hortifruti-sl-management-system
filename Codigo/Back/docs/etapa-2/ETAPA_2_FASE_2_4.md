# Etapa 2 — Fase 2.4 + fechamento das pendências da 2.3

Data: 2026-12-16 · branch `backend-architecture-review` · HEAD `0a5a177f` (inicial = final; **sem commit nem PR**) · JDK 25.

## BLOCO A — Pendências da Fase 2.3

### A1. Retry 401 de BB e Sicoob (corrigido)
- **Diagnóstico:** em `doGet` o `catch (HttpClientErrorException | HttpServerErrorException)` embrulhava o 401 em `BBApiException`/`SicoobExtratoException` antes de o `catch Unauthorized` de `getExtratoPage`/`getExtrato` vê-lo; o retry nunca executava (reproduzido por teste no código atual).
- **Alteração:** `doGet` relança `Unauthorized` sem embrulhar; o método público invalida o token e repete **a mesma requisição uma única vez**; novo 401 → exceção de domínio (mesma mensagem de antes), sem terceira tentativa. 403/500/timeout não renovam. Falha ao renovar o token propaga a exceção do token. Só consultas de extrato (leitura) — emissão/baixa de boleto não foram tocadas.
- **Testes (por cliente):** token válido sem renovação; 401→renova→sucesso com mesmo método/URL/headers e novo Bearer; 401 duas vezes; falha na renovação; 403 e 500; timeout. (`BBExtratoClientContractTest` 11, `SicoobExtratoClientContractTest` 9.)
- **Risco restante:** nenhum conhecido; comportamento em produção passa a renovar token expirado em vez de falhar.

### A2. `BBTokenContractTest` (5 testes)
Requisição (URL por ambiente, Basic, form `client_credentials`, `scope` só se não vazio), cache, margem de 30 s, `expires_in` ausente = 600 s, invalidação, respostas inválidas, erro HTTP, timeout, ambiente inválido. Documenta o comportamento real.

### A3. Acoplamento service → cliente concreto (avaliado; **sem nova abstração**)
Critérios aplicados (conhece HTTP? interpreta status? parseia JSON externo? tipo do fornecedor? modelo interno simples? ganho de testabilidade?):
- **Focus** (`service.invoice`): os services já não veem HTTP (2.3: `FocusFile`, `FocusNfeFailures`, `FiscalFileDownload`) e já são testáveis com mock do cliente (22+14+7 testes de caracterização). O parse do JSON da Focus (`status`, `caminho_*`, `requisicao_nota_fiscal`) está espalhado por `IssueInvoice`, `InvoiceQuery`, reconciliadores, `DanfeXmlService` e `FiscalNoteFocusNfeClient`, ao lado de regra de estado/idempotência. Isolá-lo exigiria um modelo interno de status mexendo no fluxo T1→HTTP→T2 e na reconciliação (proibido alterar sem necessidade comprovada). **Decisão: manter** e registrar.
- **Extratos BB/Sicoob:** `BBStatementService`, `BBSaldoService`, `BBExtratoParsingUtil`, geradores Excel/PDF/layout leem campos crus do JSON do BB (`indicadorTipoLancamento`, `valorLancamento`…); Sicoob usa DTO do fornecedor. Converter para modelo interno atinge ~1000 linhas de cálculo/conciliação financeira sem testes de caracterização de saída. **Decisão: manter**; risco > benefício; contratos HTTP dos clientes agora estão protegidos por testes, o que habilita a refatoração futura.
- Não criei interfaces "gateway": nenhuma delas representa uma necessidade do caso de uso que hoje não esteja atendida pelo cliente específico.

### A4. R2 dentro de transação
- `PurchaseService.buscarImagem` tinha `@Transactional(readOnly = true)` e baixava do R2 dentro dela. Só lê uma coluna simples (`imagemR2Key`), sem lazy. **Corrigido:** removido o `@Transactional` (o `findById` já tem transação curta; o download acontece depois). Prova: `PurchaseServiceImageTransactionTest` usa proxy transacional real e falhou (transação ativa) no código antigo; passa agora. Mensagens/erros/content-type inalterados.
- `CapturaNotaPendenteService.buscarImagem` **não** é transacional (o registro da 2.2 estava impreciso para esse método). `receberCaptura` (upload) também não.
- **Não alterado:** `CapturaNotaPendenteService.confirmarComoCompra` (`@Transactional` de escrita) chama `r2StorageService.delete` antes do commit. Movê-lo para pós-commit muda a semântica de falha (hoje uma falha do R2 desfaz a confirmação) → pendência documentada.

### A5. Sicoob S1–S5 — nada confirmado oficialmente
Busca pública (só fontes secundárias; o portal oficial não retornou o contrato): [ACBr — consulta v3](https://www.projetoacbr.com.br/forum/topic/81912-consulta-de-boleto-api-sicoob-v3/), [ACBr — baixa](https://www.projetoacbr.com.br/forum/topic/82605-api-sicoob-baixa-boleto/), [CIGAM — layout Sicoob](https://www.cigam.com.br/wiki/index.php/GF_-_Como_Fazer_-_Layout_SICOOB), [Omie](https://ajuda.omie.com.br/pt-BR/articles/10149878-configurando-a-integracao-com-o-sicoob-boletos-via-api).

| Item | Situação |
|---|---|
| S1 listagem sem `codigoSituacao`/paginação | **Não confirmado.** Fontes só descrevem a consulta de movimentação (janela máx. 2 dias), outro endpoint. |
| S2 baixa (retorno/escopo) | **Não confirmado.** Relato de fórum: `invalid_scope: baixar` ao usar escopo da v2 — indício de que os escopos mudaram na v3; string exata não confirmada. **Não alterei o escopo OAuth.** |
| S3 valores de `situacaoBoleto` | **Não confirmado.** |
| S4 unicidade de `seuNumero` | **Não confirmado.** Só: campo do beneficiário, até 18 caracteres (fonte secundária). |
| S5 emissão/renovação de token | **Não confirmado.** |

Cenários de homologação a executar (sandbox, com autorização): (1) listar pagador sem `codigoSituacao` com >1 página; (2) baixar boleto e conferir status/corpo e escopo exigido; (3) enumerar `situacaoBoleto` reais por ciclo de vida; (4) emitir dois boletos com o mesmo `seuNumero`; (5) emissão com token expirado/invalidado. Nenhuma chamada real foi feita.

## BLOCO B — Fase 2.4

- **ARCH-03 (3 violações):** todas em `TabelaPrecoClienteController` (campo, construtor, método `listarPorCliente`). Os outros controllers não acessavam repository.
- **ARCH-04 (22):** 21 de `model.User` (principal autenticado, só `getId/getUsername/getRole/isMustChangePassword`) em AuthController, CieloRecebimento, Dispositivo, Nota, RealtimeTicket, TabelaPrecoCliente, CombinedScore, Purchase; 1 de `TabelaPrecoCliente` (retorno `List<TabelaPrecoCliente>`).
- **Corrigido:**
  - `GET /api/compras/tabelas-preco-cliente/clientes/{id}` agora devolve `TabelaPrecoClienteResumoResponse` (record com **todos** os campos que a entidade já expunha, inclusive `origemArquivoNome`, `importadoPor`, `confirmadoPor`); lógica em `TabelaPrecoClienteReviewService.listarPorCliente` (`readOnly`). O controller perdeu o repository.
  - Principal: nova interface `model.AuthenticatedUser` (não é `@Entity`), implementada por `User`. Controllers e os 3 services de troca de cliente/recálculo (que só usam id e username) passaram a usá-la. Sem DTO artificial; `SecurityFilter`/config de segurança intactos.
- **Permaneceram:** nenhuma dependência de `@Entity` em controllers. `User` continua sendo o principal em runtime (decisão de segurança não alterada).
- **Frontend (`Codigo/Front`):** único consumidor é `tabelaPrecoClienteService.listarPorCliente`, tipado como `Omit<TabelaPrecoClienteResponse,"itens">`; todos os campos que ele lê existem no DTO com o mesmo nome/tipo. Nenhuma alteração no frontend.
- **Teste de contrato:** `TabelaPrecoClienteListagemContractTest` serializa a entidade como o endpoint antigo fazia e exige JSON idêntico ao do endpoint novo (campos, nulos, formatos de data/enum).
- **Regras:** `ControllerBoundaryRulesTest` (controllers sem repository e sem `@Entity`, sem exceções) com controle negativo (classe fake que viola ambas); `IntegrationBoundaryRulesTest` e demais mantidas.

## BLOCO C — Comparativo

| Regra | Antes | Depois |
|---|---:|---:|
| ARCH-01 / 09 / 10 / 12 / 13 | 0 | 0 |
| ARCH-02 (contagem global; não é prova de ausência de ciclos) | 0 | 0 |
| ARCH-03 | 3 | **0** |
| ARCH-04 | 22 | **0** (21 via interface do principal, 1 via DTO) |
| ARCH-07 | 65 | 65 |
| ARCH-08 | 71 | 71 |
| ARCH-11 | 16 | 16 (fase 2.5) |

Metodologia: ARCH-04 mede dependência de classes `@Entity`; o principal passou a ser referenciado pela interface — a entidade segue existindo, mas não atravessa a fronteira web. ARCH-07/08 não eram alvo e não mudaram.

## BLOCO D — Testes, E — Riscos, F — Repositório
Ver resumo final da execução (números da suíte completa registrados abaixo pelo executor).

**Riscos/pendências:** parse Focus e extratos BB/Sicoob ainda nos services (A3); `confirmarComoCompra` com R2 delete dentro da transação (A4); S1–S5 sem comprovação; `ExternalOperationAdminService` e fluxo de boleto com tipos HTTP (D-F); `JacksonConfig` em `config.billet` e ARCH-11 (2.5); testes de autorização usam o principal real mas filtros de segurança são simulados em MockMvc standalone (limitação).
