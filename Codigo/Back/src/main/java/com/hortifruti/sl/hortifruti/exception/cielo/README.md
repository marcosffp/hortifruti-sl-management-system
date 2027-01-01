# com.hortifruti.sl.hortifruti.exception.cielo

Exceções do módulo Cielo, tratadas no `GlobalExceptionHandler` (mantêm `erros`, `precisaConfirmar` e o alias legado `mensagem`).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CieloErrosException.java` | `RuntimeException` | Erros bloqueantes do arquivo: nada foi alterado (422). |
| `CieloPrecisaConfirmarException.java` | `RuntimeException` | O envio apagaria um período maior que o novo: o usuário precisa confirmar (409). |
| `CieloEnvioEmAndamentoException.java` | `RuntimeException` | Já existe um envio em andamento (409). |
