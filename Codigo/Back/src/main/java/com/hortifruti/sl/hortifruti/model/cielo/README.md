# com.hortifruti.sl.hortifruti.model.cielo

Entidades do módulo de recebimentos de cartão (Cielo). Valores em centavos inteiros; nada de número de cartão, TID ou dados do pagador.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CieloVenda.java` | `@Entity` | Uma venda importada. |
| `CieloRecebimento.java` | `@Entity` | O que cai numa data de pagamento, por forma e por exato/estimado; derivado e salvo a cada envio. |
| `CieloRecebimentoDiaVenda.java` | `@Entity` | Quantas vendas de cada dia entraram em um recebimento. |
| `CieloRecusada.java` | `@Entity` | Venda recusada. |
| `CieloAlerta.java` | `@Entity` | Alerta gerado pelo envio. |
| `CieloCarga.java` | `@Entity` | Estado atual dos dados: uma linha por estabelecimento. |
| `CieloImportacaoLog.java` | `@Entity` | Auditoria mínima: quem enviou, quando e quais arquivos (nunca o conteúdo). |
| `CieloAlertaTipo.java` | `enum` | Tipos de alerta. |
| `CieloFormaCategoria.java` | `enum` | Classificação da forma de pagamento, com o rótulo exibido na tela. |
| `CieloOrigem.java` | `enum` | Origem da venda. |
| `CieloStatusCategoria.java` | `enum` | Categoria do status da venda. |
