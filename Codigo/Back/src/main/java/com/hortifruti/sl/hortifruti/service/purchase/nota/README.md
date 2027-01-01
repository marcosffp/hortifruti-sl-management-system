# com.hortifruti.sl.hortifruti.service.purchase.nota

Captura de notas de compra por foto: recebe a imagem, extrai os itens com o Gemini e alimenta a fila de revisão.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CapturaNotaPendenteService.java` | `@Service` | Recebe a foto (dispositivo pareado ou usuário), guarda no R2, dispara a extração e gerencia a fila (listar, reprocessar, confirmar, descartar). |
| `CapturaExtracaoAsyncService.java` | `@Service` | Extração em segundo plano; avisa o PC por WebSocket ao terminar. |
| `GeminiExtractionService.java` | `@Service` | Envia a foto ao Gemini e extrai os itens em JSON via `response_schema`; retry com backoff em erro 503. |
| `NotaUploadService.java` | `@Service` | Valida a foto (tipo real pelos magic bytes, não pelo `Content-Type`). |
| `ProdutoMatchingService.java` | `@Service` | Cruza o produto lido com o catálogo fiscal (limiares `NOTA_MATCHING_*`). |
| `ConversaoCaixaService.java` | `@Service` | Converte itens em caixa (CX) para kg pelo peso cadastrado por produto. |
| `NotaConsistenciaChecker.java` | classe utilitária | Checagem aritmética (quantidade × preço × total); sinaliza itens a conferir (`NOTA_CONSISTENCIA_MARGEM`). |
