# Etapa 4 — 03. Observabilidade e rastreabilidade (Fase 4.5)

## 1. Request ID e MDC

Estado herdado (3.8): UUID por requisição gerado em `RequestIdFilter` (`@Order(HIGHEST_PRECEDENCE)`, antes do Spring Security), header `X-Request-Id`, MDC `requestId` limpo em `finally`, atributo da requisição para o redispatch assíncrono, `logging.pattern.level=%5p [%X{requestId:-}]`, corpo de erro com `timestamp` e `requestId`.

**Lacuna encontrada.** `OncePerRequestFilter` pula por padrão o redispatch assíncrono e o de erro. No `POST /invoices/issue-with-billet/{id}` (CompletableFuture, espera até ~2 min) a continuação roda em **outra thread do contêiner com MDC vazio**: os logs dessa fase saíam com `[]` em vez do id. O corpo de erro já usava o atributo, então só os **logs** perdiam a correlação.

**Alterado.** `RequestIdFilter` passa a filtrar também o dispatch assíncrono e o de erro (`shouldNotFilterAsyncDispatch/ErrorDispatch = false`) e **reaproveita o id já gravado no atributo** da requisição, em vez de gerar outro. O atributo só é escrito por este filtro (cliente não consegue definir atributo de servlet), então a regra "nunca confiar em `X-Request-Id` do cliente" continua valendo — há teste: header `forjado\ninjecao-de-log` é ignorado e a resposta traz um UUID.

Testes (`RequestIdFilterTest`, 6): redispatch assíncrono repõe o MDC com o **mesmo** id e limpa depois; header do cliente ignorado; ids distintos por requisição; MDC limpo mesmo com exceção. `SecurityFilterChainRealTest.requestIdNaCadeiaReal` e o E2E MySQL conferem que 401/403 da cadeia carregam header e `requestId` iguais.

Não há propagação para `@Async`/`@Scheduled`: `AsyncExecutorConfig` não define `TaskDecorator`, então as threads dele e dos jobs não herdam o MDC. Os jobs agendados não têm requisição; os `@Async` de captura de nota logam sem id. Uma `TaskDecorator` copiando o MDC resolveria; não foi feita porque nenhum diagnóstico real depende disso hoje (registrado em `06`, item R-3).

## 2. Logs

Varredura (`grep` de `log.*` com `token|senha|password|secret|authorization|cookie|cpf|cnpj|chave|credential`, `printStackTrace`, `System.out`) sobre todo `src/main/java`:

| Ponto | Avaliação |
|---|---|
| `SecurityFilter` loga `e.getMessage()` de `TokenException` | mensagem **fixa** ("token inválido ou expirou…"); sem o token. OK. |
| `RefreshTokenCleanupService`, `TokenValidator` | só contagem / mensagem da exceção. OK. |
| `BBToken:69` loga `ex.getResponseBodyAsString()` | corpo de **erro** do endpoint OAuth do BB (tipicamente `error`/`error_description`). Não carrega credencial enviada, mas é texto de terceiro em log; **mantido**, risco baixo, anotado em `06`. |
| `DatabaseStorageAlertService` loga o e-mail do destinatário | endereço corporativo da gestão (config). Mantido; poderia ser mascarado. |
| `InitialDataService` imprime a **senha temporária do admin** em `System.out` | único segredo em saída; ver S-8 / D-3. Não alterado (decisão operacional). |
| `printStackTrace` | nenhum. |
| `catch` vazios (9) | 7 são *fallback* deliberado de parsing (JSON de erro de Focus/Sicoob, EXIF, data) com comentário. O 8º e 9º: `TokenConfiguration.revokeToken` (token já inválido: nada a revogar) e `ExternalOperationRecoveryJob` — este engolia, sem log, a falha de **registrar** a tentativa de conciliação; agora loga `warn` com o id da operação. |

Nenhum log registra senha, JWT, refresh token, corpo de requisição de login, nem documento fiscal. O login não loga a senha; o lockout registra IP/User-Agent e o resultado (tabela `login_audit_log`).

Não foi alterado nível/volume de logs em massa: sem evidência de duplicação ou ruído que justifique mexer em dezenas de classes.

## 3. Health checks e diagnóstico

- Único endpoint do Actuator: `GET /actuator/health` (público, usado pelo healthcheck do Railway, `railway.json`), `show-details=never` → só `UP`/`DOWN`, sem estado de banco/disco. Não existem endpoints de diagnóstico que exponham configuração, caminhos ou credenciais.
- `/swagger-ui` e `/v3/api-docs` estão **desligados** em hml/prod.
- Nenhum `application*.properties` desliga os indicadores padrão do Spring Boot (banco e disco), então o `/actuator/health` deve virar `DOWN` com o MySQL fora; **não foi exercitado nesta etapa** (nenhum teste derruba o banco). Integrações externas **não** entram no health de propósito — uma queda do Focus/Sicoob não deve derrubar o healthcheck e fazer o orquestrador reiniciar uma aplicação saudável.
- Não foi adicionado health detalhado interno: exigiria autenticação própria/porta de gerenciamento separada (decisão de infraestrutura). Registrado em `06` (R-4).

## 4. Monitoramento de armazenamento do banco

Estado: `DatabaseStorageAlertService.checkDatabaseStorage()` compara o tamanho do schema (`DatabaseStorageMonitorService`) com o limiar (`database.storage.max-mb`=1024 × `threshold-percent`=80) e envia e-mail aos destinatários de `overdue.notification.emails`. Só é chamado pelo endpoint de teste (`POST /api/notifications/test/database-storage-alert`, `MANAGER`). **Nenhum agendamento existe.** Jobs agendados atuais: limpeza de refresh tokens (diário 03:00), reconciliação de operações externas, evicção do rate limit.

**Decisão: não agendar nesta etapa.** O que decide é operacional, e há risco de produzir ruído:

| Ponto | Análise |
|---|---|
| Frequência recomendada | 1×/dia (ex.: `0 0 8 * * *`) — o banco cresce devagar; consulta é uma leitura de `information_schema` (custo desprezível). |
| Duplicidade | `checkDatabaseStorage()` **não tem estado**: enquanto estiver acima do limiar, **cada execução reenvia o e-mail**. Diário = um e-mail por dia até alguém agir. Precisa de decisão: alertar só na travessia, ou reenviar a cada N dias. |
| Multi-instância | Sem coordenação, N instâncias enviam N e-mails. Hoje o deploy é single-instance (mesma premissa de blocklist e rate limit). Se escalar: lock distribuído (ShedLock sobre a própria tabela MySQL, sem Redis) ou um agendador externo chamando um endpoint interno. |
| Critério de alerta | Percentual do limite configurado. O padrão (1024 MB) é só um valor de configuração: confirmar o limite real do plano de banco contratado antes de ligar o alerta. |

Para implementar quando decidido: `@Scheduled` + `@ConditionalOnProperty(database.storage.alert.enabled)` desligado por padrão + registro do último alerta para só reenviar após N dias. Fica em `06` (D-8).
