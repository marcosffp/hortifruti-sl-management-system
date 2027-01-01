# com.hortifruti.sl.hortifruti.dto.purchase.nota

DTOs da captura e extração de notas.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `NotaUploadResponse.java` | `record` | Resultado do upload simples. |
| `NotaExtracaoResponse.java` | `record` | Itens extraídos, consistência e itens a conferir. |
| `ItemNotaExtraido.java` | `record` | Linha de item (campos crus do Gemini + sugestões). |
| `ProdutoSugerido.java` | `record` | Produto do catálogo sugerido. |
| `ClienteSugerido.java` | `record` | Cliente sugerido. |
| `CapturaIniciadaResponse.java` | `record` | Resposta `202` da captura. |
| `CapturaPendenteResponse.java` | `record` | Item da fila de revisão. |
