# com.hortifruti.sl.hortifruti.controller.product

Produtos fiscais.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FiscalProductController.java` | `@RestController` (`/fiscal-products`) | `GET` lista o catálogo de produtos fiscais. |
| `ConversaoCaixaController.java` | `@RestController` (`/api/produtos/conversao-caixa`) | `POST /importar` (multipart): importa o CSV `COD,UNIDADE,KG` de conversão caixa→kg. |
