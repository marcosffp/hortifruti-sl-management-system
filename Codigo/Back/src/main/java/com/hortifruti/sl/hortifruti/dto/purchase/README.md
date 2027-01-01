# com.hortifruti.sl.hortifruti.dto.purchase

DTOs do módulo de compras/vendas: compras (inclusive manuais), produtos de nota e agrupados, boletos avulsos e edição de itens. Os DTOs de agrupamento, captura de nota, tabela de preços e cliente ficam em subpacotes. Nenhum nome de propriedade JSON mudou nas reorganizações.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `GroupedProductResponse.java` | record | Produto agrupado (somado entre notas) de uma compra: código, nome, preço, quantidade e valor total. |
| `InvoiceProductResponse.java` | record | Produto de uma nota fiscal específica: id, código, nome, preço, quantidade e tipo de unidade. |
| `PurchaseResponse.java` | record | Resposta de uma compra: id, data da compra, total e data de atualização. |
| `UpdateInvoiceProduct.java` | record | Payload para atualizar um produto de nota fiscal: código, nome, preço, quantidade e tipo de unidade. |
| `WildcardBilletRequest.java` | record | Request para gerar um boleto avulso (sem nota fiscal vinculada): id do cliente (`@NotNull`) e valor (`@NotNull`, `@Positive`). |
| `ManualPurchaseRequest.java` | record | Criação de compra manual (sem nota): cliente, data e itens. |
| `ManualPurchaseItemRequest.java` | record | Item da compra manual. |
| `UpdatePurchaseDateRequest.java` | record | Nova data de uma compra (`PATCH /purchases/{id}/date`). |
| `DuplicatePurchaseResponse.java` | record | Resultado da duplicação de uma compra (`POST /purchases/{id}/duplicate`). |
| `PurchaseImageResponse.java` | record | Imagem da nota associada à compra. |
| `OpenInvoiceResponse.java` | record | NF-e em aberto de um agrupamento (ids, valor, confirmação, vencimento e `invoiceRef`), exposta pelo endpoint de NFs em aberto. |

## Subpacotes

- `client/` — cadastro, consulta e resumo de clientes.
- `combinedscore/` — agrupamento de vendas, recálculo e troca de cliente (ver `combinedscore/README.md`).
- `nota/` — captura e extração de notas por foto (ver `nota/README.md`).
- `tabelapreco/` — tabela de preços por cliente (ver `tabelapreco/README.md`).
