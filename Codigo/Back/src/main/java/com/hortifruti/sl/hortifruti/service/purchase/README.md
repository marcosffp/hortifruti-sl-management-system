# com.hortifruti.sl.hortifruti.service.purchase

Domínio central de clientes e compras. Este pacote guarda só o núcleo da compra; o resto está em subpacotes por assunto.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `PurchaseService.java` | `@Service` | Orquestra a importação de arquivo de compra (delega parsing a `PurchaseProcessingService` e atualiza `lastPurchaseDate` do cliente), exclusão, listagem paginada por cliente/período e recalculo do total da compra a partir dos produtos da nota. |
| `PurchaseProcessingService.java` | `@Service` | Extrai texto de um PDF de compra (`PdfUtil`), identifica cliente (campo "CTE") e data ("DATA"), faz o parsing manual das linhas de produto (código, nome, quantidade, preço unitário em formato de tabela) e persiste `Purchase` + `InvoiceProduct`s associados, validando que o total é positivo. |
| `InvoiceProductService.java` | `@Service` | Atualização e exclusão de um `InvoiceProduct` individual de uma compra, recalculando o total da compra (`PurchaseService.recalculateTotal`) após cada alteração. |
| `ManualPurchaseRules.java` | classe utilitária | Regras da compra manual sem Spring/repositório: validação de item, total e exigência de total positivo. |

## Subpacotes

| Subpacote | Conteúdo |
|---|---|
| `client/` | Cadastro de clientes, matching do cliente lido pela extração, parser de endereço e regras de negócio por cliente (ver `client/README.md`). |
| `combinedscore/` | Agrupamento de vendas (`CombinedScore`): criação, recálculo, troca de cliente, histórico de status, PDF de fotos, vencimento e feriados (ver `combinedscore/README.md`). |
| `nota/` | Captura de notas por foto: fila de revisão, extração com Gemini, matching de produtos, conversão caixa→kg e checagem de consistência (ver `nota/README.md`). |
| `tabelapreco/` | Tabela de preços oficial por cliente: import, revisão, duplicação, exportação e reprecificação (ver `tabelapreco/README.md`). |
