# com.hortifruti.sl.hortifruti.service.product

Produtos fiscais.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FiscalProductService.java` | `@Service` | Consulta de produtos fiscais cadastrados. |
| `ConversaoCaixaImportService.java` | `@Service` | Cadastra/atualiza o peso de referência (kg) de uma caixa por produto a partir do CSV `COD,UNIDADE,KG`; só linhas de caixa entram, e conflitos no arquivo são reportados sem sobrescrita silenciosa. |
