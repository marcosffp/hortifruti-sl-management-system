# com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco

DTOs da tabela de preços por cliente.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `TabelaPrecoClienteResponse.java` | `record` | Tabela com itens. |
| `TabelaPrecoClienteItemResponse.java` | `record` | Item da tabela. |
| `TabelaPrecoClienteResumoResponse.java` | `record` | Histórico do cliente, sem itens. |
| `TabelaPrecoImportResponse.java` | `record` | Resumo do import. |
| `ItemAutoAplicado.java` | `record` | Item com mapeamento confirmado antes, aplicado direto. |
| `ItemSugerido.java` | `record` | Item casado por fuzzy, sempre em revisão. |
| `ItemSemCorrespondencia.java` | `record` | Item sem candidato aceitável. |
| `ConfirmarItemTabelaPrecoRequest.java` | `record` | Confirma o item (por `fiscalProductCode`). |
| `DuplicarTabelaPrecoRequest.java` | `record` | Competência (mês/ano) de destino. |
