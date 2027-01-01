# com.hortifruti.sl.hortifruti.service.cielo

Importação e consulta dos recebimentos de cartão a partir dos CSVs exportados do portal da Cielo. O envio lê, valida, consolida e calcula tudo em memória e só então grava de forma atômica (substitui o período anterior na mesma transação); erro em qualquer passo antes da gravação não toca no banco. Dinheiro sempre em centavos (`long`), sem ponto flutuante; dados de cartão/Pix/pagador são lidos e descartados.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `CieloImportacaoService.java` | `@Service` | Orquestra o envio: trava contra envio concorrente, lê, valida, consolida e calcula em memória, e só no fim chama a gravação. |
| `CieloPersistenciaService.java` | `@Service` | Grava um envio; a substituição (apaga + insere) é atômica e só roda depois de tudo validado. |
| `CieloConsultaService.java` | `@Service` | Leitura: resultados já calculados vêm do banco; só "hoje", "amanhã" e "já caiu/ainda vai cair" são calculados a cada consulta. |
| `CieloArquivoParser.java` | `@Component` | Lê o CSV da Cielo (Windows-1252, ~20 linhas de texto antes da tabela, colunas repetidas); devolve vendas e erros bloqueantes, sem gravar. |
| `CieloProcessador.java` | `@Component` | Regras de negócio (sem acesso a banco): consolida vendas, calcula recebimentos exatos/estimados e a estimativa de taxa. |
| `CieloCalendario.java` | `@Component` | Regras de dia útil e de data estimada de pagamento, concentradas num só lugar (prazos deduzidos de dados reais, a confirmar com a Cielo). |
| `CieloRelogio.java` | `@Component` | "Hoje" em `America/Sao_Paulo`, calculado na hora da consulta; `Clock` injetável para teste. |
| `CieloArquivoLido.java` | `record` | Resultado da leitura de um arquivo (período do cabeçalho, filtro de horário, linhas). |
| `CieloArquivoTipo.java` | `enum` | Tipo do arquivo enviado. |
| `CieloAviso.java` | `record` | Aviso (A01..A04) que não bloqueia o envio. |
| `CieloResultadoCalculo.java` | `record` | Tudo que um envio produz em memória antes de gravar; `erros` não vazio = não gravar. |
| `CieloDinheiro.java` | classe utilitária | Conversões de dinheiro em centavos; a única divisão usa `BigDecimal`. |
| `CieloJson.java` | classe utilitária | JSON simples para as colunas de auditoria e avisos. |
| `CieloTextos.java` | classe utilitária | Textos prontos exibidos na tela. |
