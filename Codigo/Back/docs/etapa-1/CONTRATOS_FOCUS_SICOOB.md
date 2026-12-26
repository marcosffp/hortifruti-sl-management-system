# Contratos Focus NFe e Sicoob — o que foi confirmado, o que não foi

Data: 2026-12-16. **Nenhuma chamada real foi feita** (regra do projeto). A Focus foi verificada contra a
documentação pública (`doc.focusnfe.com.br`, páginas `referencia`, `emitir_nfe`, `consultar_nfe`,
`cancelar_nfe`); o Sicoob **não pôde ser verificado**: o portal `developers.sicoob.com.br` é uma aplicação
JavaScript sem swagger acessível sem login, e as fontes públicas encontradas (fóruns ACBr) não cobrem os
endpoints usados. Legenda: ✅ confirmado pela documentação · ⚠️ a documentação contradiz ou não cobre · ❓ não verificável sem acesso.

## Focus NFe

| # | Premissa do código | Documentação | Situação | O que foi feito |
|---|---|---|---|---|
| F1 | `GET /v2/nfe/{ref}` de ref nunca enviada ⇒ 404 | 404 `nao_encontrado` ("Nota fiscal não encontrada") | ✅ (H-A) | `FocusNfeFailures.isNotFound` ⇒ operação `FAILED` e reemissão liberada. Teste HTTP `consulta404` |
| F2 | Reenviar o mesmo `ref` é seguro (retry de rede) | `ref` é única por token; reenviar só é citado "após corrigir o payload" quando a autorização **falhou**; depois de autorizada **não pode ser reutilizada**. **Não diz que é idempotente** nem o que devolve | ⚠️ (H-C) | **Não se depende de idempotência**: o reenvio de uma emissão já processada tende a voltar 422 (`already_processed` "já foi autorizada" / `pending_operation` "ainda em processamento"); isso cai no ramo de falha e a **reconciliação por GET** a trata como emitida. Testes: `reenvioAposRespostaPerdidaRecebe422`, `reenvioComRefJaProcessadaEhReconciliadoComoEmitido` |
| F3 | POST pode já devolver o resultado final | 201 (autorizada, síncrono) ou 202 (`processando_autorizacao`) | ✅ | Já tratado (rejeição síncrona verificada) |
| F4 | DELETE: 422 `already_processed` = "já estava cancelada" | O código `already_processed` aparece só no **POST** ("A nota fiscal já foi autorizada"). Para o DELETE a doc **não lista** esse código nem "já cancelada" | ⚠️ **contradição** | Corrigido: o sistema **não aceita mais às cegas**; confirma por GET e só trata como cancelada se `status=cancelado`. Senão recusa (`FAILED`); se o GET falhar, `UNKNOWN`. Testes `InvoiceCancelServiceTest` (3 novos) |
| F5 | DELETE pode responder `processando_cancelamento` | O DELETE é **síncrono**; `status` documentado: `cancelado` ou `erro_cancelamento`. `processando_cancelamento` **não consta** | ⚠️ | Mantido o ramo "processando" (inofensivo e já existia) e **adicionado** `erro_*` como **recusa definitiva** (antes caía em "PROCESSANDO"). Teste `erroCancelamentoEhRecusaDefinitiva` |
| F6 | Prazo de cancelamento | "até 24 horas; alguns estados permitem mais" | ✅ | Consistente com a justificativa "extemporâneo" já usada |
| F7 | Status `denegado` | Não consta no schema de consulta (constam `processando_autorizacao`, `autorizado`, `erro_autorizacao`, `cancelado`) | ⚠️ | Código já trata `denegado` por substring; mantido (H-07) |
| F8 | Justificativa 15–255 caracteres | ✅ | ✅ | Já validada |

**Ainda exige homologação real da Focus** (ambiente `homologacao.focusnfe.com.br`): o que o DELETE devolve para nota já cancelada e para nota em processamento; o código exato do reenvio de `ref` em processamento.

## Sicoob (Cobrança Bancária v3) — ❓ nenhuma premissa confirmada

| # | Premissa do código | Situação | Risco se estiver errada | Mitigação existente |
|---|---|---|---|---|
| S1 | `GET /pagadores/{doc}/boletos` **sem** `codigoSituacao` lista todas as situações, sem paginação que esconda o boleto (H-B) | ❓ | Conciliação conclui "boleto inexistente" ⇒ `FAILED` ⇒ libera reemissão ⇒ **boleto duplicado** | Só a *consulta bem-sucedida* e ausente fecha `FAILED`; qualquer falha de consulta só conta tentativa |
| S2 | `POST /boletos/{nossoNumero}/baixar` ⇒ 204; falhas 4xx com mensagem "em processo de baixa/liquidação" | ❓ (um fórum cita `invalid_scope: baixar` ao pedir o token; escopo de baixa provável `boletos_alteracao` — **conferir `SICOOB_SCOPE`**) | Baixa falha por escopo | Baixa com erro vira `UNKNOWN` e a conciliação decide pela situação real; **nunca** assume sucesso |
| S3 | `GET /boletos?...&nossoNumero` devolve `situacaoBoleto` com "baixado/liquidado/em aberto" | ❓ | Conciliação de baixa decide errado | Strings comparadas por `contains` (mesmo critério do `SicoobOpenBilletReconciler`, já em produção); estados desconhecidos ⇒ `FAILED` (baixa não efetivada), **sem tocar o local** |
| S4 | O Sicoob recusa `seuNumero` duplicado | ❓ | Duplicidade no banco | Bloqueio local por operação aberta; unicidade de `seuNumero` entre agrupamentos continua **não garantida** (`your_number` tem 13 repetidos) |
| S5 | POST de emissão não é reenviado pelo cliente | ✅ (código) | — | Só há retry em 401 (token), antes do processamento |

### Roteiro de validação no sandbox/homologação (precisa de credenciais — não executado)

1. **Focus (homologação):** (a) `GET` de ref inexistente ⇒ 404 `nao_encontrado`; (b) emitir com `ref=X`, reenviar o mesmo `ref` durante o processamento e depois de autorizada ⇒ anotar HTTP/`codigo`; (c) `DELETE` duas vezes ⇒ anotar a 2ª resposta; (d) `DELETE` de nota ainda `processando_autorizacao`.
2. **Sicoob (sandbox):** (a) emitir boleto com `seuNumero` fixo e emitir de novo com o mesmo ⇒ anotar erro; (b) `GET /pagadores/{doc}/boletos` **sem** `codigoSituacao` após baixar/liquidar um boleto ⇒ ele aparece?; (c) `POST .../baixar` ⇒ HTTP e corpo; repetir ⇒ resposta; (d) conferir o escopo exigido pela baixa e o valor de `situacaoBoleto` para cada estado.
3. Registrar os resultados aqui e, se divergirem, ajustar `FocusNfeFailures`, `BilletIssueReconciler` e `BilletCancelReconciler` (os pontos de acoplamento a cada premissa estão listados na coluna "Mitigação").
