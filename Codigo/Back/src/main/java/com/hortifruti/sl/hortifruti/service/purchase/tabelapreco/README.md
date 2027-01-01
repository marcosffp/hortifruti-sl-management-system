# com.hortifruti.sl.hortifruti.service.purchase.tabelapreco

Tabela de preços oficial por cliente (ex.: importada de CSV do cliente), com revisão humana e reaplicação de preços.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `TabelaPrecoClienteImportService.java` | `@Service` | Importa o CSV oficial (`VALIDADE_INI`, `VALIDADE_FIN`, `PRODUTO`, `NOME_PR`, `VRUNI`) e sugere o casamento com o catálogo. |
| `ProdutoClienteMatchingService.java` | `@Service` | Matching fuzzy do nome do produto do cliente com o catálogo interno. |
| `TabelaPrecoClienteReviewService.java` | `@Service` | Revisão humana: confirmar/corrigir sugestões, marcar sem correspondência, confirmar a tabela. |
| `TabelaPrecoClienteDuplicacaoService.java` | `@Service` | Copia uma tabela para outra competência do mesmo cliente. |
| `TabelaPrecoClienteExportService.java` | `@Service` | Exporta a tabela confirmada em CSV no layout interno. |
| `TabelaPrecoClientePdfGenerator.java` | `@Component` | PDF equivalente ao CSV exportado. |
| `NotaPrecoOficialChecker.java` | `@Service` | Cross-check do preço de um item da nota contra a tabela vigente. |
| `PurchaseRepricer.java` | `@Component` | Reaplica a tabela confirmada aos itens de compras já gravadas (troca de cliente, por exemplo). |
