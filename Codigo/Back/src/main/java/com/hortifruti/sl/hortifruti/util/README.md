# com.hortifruti.sl.hortifruti.util

Utilitários estáticos sem estado, genuinamente compartilhados entre domínios distintos (arquivos,
PDF, parsing/dedupe de transações, datas no fuso do negócio, matching fuzzy de texto, paginação). Utilitários usados por um único módulo vivem no pacote desse
módulo — `SicoobExtratoFormatUtil` está em `service.finance` e `HttpRequestUtils` em
`config.auth`.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `FileZipUtils.java` | classe utilitária (construtor privado) | Salva bytes em arquivo criando diretórios pai (`saveFile`), compacta uma pasta inteira em `.zip` (`compressFolder`/`zipFolder`) e capitaliza a primeira letra de uma string. Usado pelos serviços de exportação (finance e invoice/tax). |
| `PdfUtil.java` | `@Component` (métodos estáticos) | Extrai texto de um PDF enviado via `MultipartFile` (Apache PDFBox) e busca o valor associado a uma palavra-chave em uma linha no formato `chave: valor`, lançando `PurchaseException` se não encontrar. Usado na leitura de notas/comprovantes de compra (purchase e finance/sicoob). |
| `TransactionUtil.java` | classe utilitária (final, construtor privado) | Parsing/dedupe genérico de transações bancárias: geração de hash SHA-256 (`generateTransactionHash`), filtro de transações já existentes no banco, parsing de valor/data/tipo (débito/crédito) do formato do extrato. A classificação por categoria (que depende de configuração e nomes de funcionários) foi extraída para `service.finance.transaction.TransactionCategoryClassifier` — não é utilitário genérico, é regra de negócio. |
| `LogSanitizer.java` | classe utilitária (`final`) | `safe(Object)`: troca CR/LF e demais caracteres de controle por `_` em valores que vão para o log (CWE-117). Usar em qualquer `String` de origem externa (texto digitado, resposta de API, `getMessage()`). Declarado como sanitizador ao SpotBugs em `spotbugs-taint-custom.txt`. |
| `PdfReportSupport.java` | classe utilitária (`final`) | Layout compartilhado dos relatórios em PDF (margens, largura de tabela, altura de célula) e helpers de desenho (texto, cabeçalho/linha de tabela com colunas de largura igual, formatação de valor com vírgula). |
| `BrazilTime.java` | classe utilitária | Relógio do negócio: sempre `America/Sao_Paulo`, independente do fuso do servidor (UTC em produção). |
| `Fingerprint.java` | classe utilitária | SHA-256 de uma requisição para detectar reuso de chave de idempotência com conteúdo diferente. |
| `FuzzyTextMatchUtils.java` | classe utilitária | Normalização, tokenização e matching fuzzy de texto (clientes e produtos lidos por extração). |
| `PageRequests.java` | classe utilitária | Teto único para o tamanho de página das listagens. |
| `TransientDbRetry.java` | classe utilitária | Repete leitura quando o banco derruba a conexão no meio (restart do MySQL). |
