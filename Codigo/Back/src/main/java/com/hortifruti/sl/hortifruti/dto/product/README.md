# com.hortifruti.sl.hortifruti.dto.product

DTOs de produtos fiscais e do import de conversão caixa→kg.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FiscalProductResponse.java` | `record` | Produto fiscal. |
| `ConversaoCaixaImportResponse.java` | `record` | Resumo estruturado do import. |
| `ProdutoConversaoCadastrado.java` | `record` | Produto que ganhou `pesoCaixaKg`. |
| `ProdutoConversaoAtualizado.java` | `record` | Produto cujo peso foi alterado pelo arquivo. |
| `ConflitoConversaoCaixa.java` | `record` | Mesmo código com pesos diferentes no arquivo: aplica o primeiro e reporta o conflito. |
