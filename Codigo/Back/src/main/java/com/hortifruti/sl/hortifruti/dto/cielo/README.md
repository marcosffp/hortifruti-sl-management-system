# com.hortifruti.sl.hortifruti.dto.cielo

DTOs do módulo de recebimentos de cartão.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CieloErro.java` | `record` | Erro bloqueante (E01..E10): impede qualquer alteração nos dados. |
| `CieloImportacaoResponse.java` | `record` | Resumo de um envio bem-sucedido. |
| `CieloRecebimentosResponse.java` | `record` | Resposta de `GET /api/recebimentos-cartao`: dinheiro em centavos, horas `HH:mm`, `atualizadoEm` em ISO com fuso. |
