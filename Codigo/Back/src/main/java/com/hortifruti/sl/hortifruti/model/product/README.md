# com.hortifruti.sl.hortifruti.model.product

Produtos fiscais.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `FiscalProduct.java` | `@Entity` | Produto do catálogo fiscal usado nas notas; inclui `pesoCaixaKg` (conversão caixa→kg). |
| `ProductBoxWeightHistory.java` | `@Entity` | Histórico de cada mudança de `pesoCaixaKg`, inclusive o primeiro cadastro (`pesoAnterior` nulo). |
