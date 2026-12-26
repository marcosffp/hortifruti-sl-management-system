# Etapa 4 — 06. Pendências, riscos residuais e decisões

Nada aqui foi marcado como resolvido por ter sido apenas analisado. "Resolvido" = código + teste.

## A. Resolvido nesta etapa (código + teste)

| ID | Item |
|---|---|
| S-1 | Troca de senha encerra access e refresh tokens (E2E MySQL + mutação) |
| S-2 | Anônimo em rota protegida → 401 (permite o refresh automático do front) |
| S-3 / 4.4 | Contrato de erro único nos filtros de segurança, com `Content-Type`, `requestId`, `timestamp`, aliases legados preservados; `cieloService.ts` passou a ler `message` |
| S-4 | Tempo de resposta do login não distingue usuário inexistente de senha errada |
| S-5 | Teto de memória no rate limit |
| Obs. | `RequestIdFilter` cobre redispatch assíncrono/erro mantendo o mesmo id; falha de registro da conciliação agora logada |
| Org. | `service/dto.purchase` divididos; mappers, entidades e repositórios de login/dispositivo/frete alinhados ao domínio; dependências "para cima" `dto→service` e `exception→service` removidas; ARCH-02 = 0 |

## B. Dependem de decisão de negócio ou operação (não implementado, de propósito)

| ID | Decisão | Contexto / risco | Recomendação |
|---|---|---|---|
| D-1 | **UX após trocar a própria senha.** Hoje a pessoa é deslogada (todas as sessões caem, inclusive a atual). | Comportamento correto de segurança; o front não tem tela dedicada visível no repositório. | Manter. Alternativa: reemitir cookies novos na própria troca (precisa mexer em `UserController` e `AuthController`). |
| D-2 | **Escalar além de 1 instância.** Blocklist de JWT, rate limit, cota de dispositivo, e o cache de rotação de refresh são locais ao processo (o lockout de login, ao contrário, está no MySQL e vale entre instâncias). | Em N instâncias o logout vale só onde foi processado (até o JWT expirar, 60 min), as cotas multiplicam por N. | Só decidir se for escalar: blocklist por `jti` em tabela MySQL (sem Redis) e/ou bucket4j JDBC. |
| D-3 | ~~Senha temporária do admin no stdout~~ **RESOLVIDO na Etapa 4.1**: senha só por `BOOTSTRAP_ADMIN_PASSWORD`, nada impresso/logado, testes provam. Falta apenas configurar a variável no painel antes do primeiro boot de um banco vazio (ver `README.md`). | — | — |
| D-4 | **`PUT /users` não vincula `username` ao usuário autenticado.** | Só `MANAGER` acessa, e `MANAGER` já redefine qualquer senha via `PUT /users/{id}`; sem escalada. Mas o nome da operação ("própria senha") promete mais do que o código faz. | Se o fluxo "trocar minha senha" for só para a conta logada, passar a ignorar o `username` do corpo e usar o principal (alteração de contrato → front). |
| D-5 | **Limites de senha inconsistentes:** `ChangeOwnPasswordRequest`/`UserUpdateRequest` aceitam 4–20, o service exige 8–20 (`UserRequest` 8–20). | A mensagem do DTO ("entre 4 e 20") diverge da regra efetiva ("entre 8 e 20"). Resultado final é 400 em ambos. | Negócio confirma o mínimo (8) e alinha os DTOs. Não mudei: altera o texto de validação visto pelo usuário. |
| D-6 | **Remover aliases legados** `erro`/`mensagem` (filtros) e `mensagem` (Cielo). | O front lido já lê `message`; outros consumidores (scripts, monitoramento externo) não são visíveis daqui. | Após o deploy do front com `cieloService.ts` e confirmação de que nada externo lê `erro`/`mensagem`: remover os aliases e atualizar os testes que os fixam. |
| D-7 | **Perfil `EMPLOYEE` em operações financeiras:** gerar/cancelar boleto, `mark-paid`, `DELETE /combined-scores/{id}` e leitura de `FiscalProductController` dependem só do catch-all. | É o perfil previsto pela regra central; mas é dinheiro. Nenhuma escalada ou IDOR. | Negócio define quais dessas operações são só do gerente; então `@PreAuthorize("hasRole('MANAGER')")` + teste (padrão de `ExternalOperationController`). |
| D-8 | **Agendar `checkDatabaseStorage()`.** | Sem estado: reenvia e-mail a cada execução acima do limiar; em N instâncias, N e-mails (ver `03`, §4). | Definir frequência (sugestão 1×/dia), política de reenvio e limite real do plano de banco; só então `@Scheduled` + flag desligada por padrão. |
| D-9 | **Manter/remover o endpoint de teste de alerta** (3.8) e **sinal/teto de campos de frete** (3.8). | Continuam pendentes de produto. | Sem mudança. |

## C. Riscos residuais conhecidos (aceitos, documentados)

| ID | Risco |
|---|---|
| R-1 | `X-Forwarded-For`: usa o último valor; correto atrás de **um** proxy de confiança. Se entrar CDN/segundo proxy, todos compartilham o IP do proxy (rate limit e lockout por IP deixam de discriminar). Conferir ao mudar a infra. |
| R-2 | `jwt.secret` sem validação de comprimento mínimo (S-9); depende de os segredos por ambiente serem fortes. Sugestão: falhar a subida com < 32 bytes (checar antes que o segredo atual de cada ambiente cumpre). |
| R-3 | Sem propagação de MDC para `@Async`/jobs (`AsyncExecutorConfig` sem `TaskDecorator`): logs desses fluxos saem sem `requestId`. |
| R-4 | Sem health detalhado interno (exigiria porta/autenticação de gerenciamento). `/actuator/health` só `UP/DOWN`; queda do banco → `DOWN` **não foi exercitada** em teste. |
| R-5 | `InitialDataService` com 2 instâncias subindo juntas pode falhar uma delas na criação do admin (unique `username`). Single-instance hoje. |
| R-6 | **Persistência/N+1/índices não medidos** (ver `04`, §3). Nada foi alterado por falta de evidência. |
| R-7 | `CorsFilter` responde `Invalid CORS request` em texto simples para Origin não permitida (fora do contrato JSON); só atinge requisições que o navegador já bloqueia. |
| R-8 | `BBToken` loga o corpo de erro do OAuth do BB; texto de terceiro em log (sem credencial enviada). |
| R-9 | A alteração do frontend (`cieloService.ts`) **não foi executada** (sem `node_modules`/runner no repositório). |

## D. Dependem de homologação externa

Nenhuma integração externa foi acionada (Focus, Sicoob, BB, R2, Gemini, WhatsApp, Maps, OpenWeather, Cielo). Pendências da Etapa 2 (Sicoob S1–S5, AUD-044) seguem como estavam e continuam exigindo homologação. **ARCH-07 = 11 e ARCH-08 = 71** permaneceram exatamente iguais (não eram escopo desta etapa).

## E. Recomendado para a Etapa 5

1. D-7 + D-4 + D-5 (permissões e contrato de senha), com o negócio na mesma conversa.
2. Medir persistência (R-6): ligar log de queries em um cenário real de fechamento de mês e olhar `invoice`/`billet`/`purchase`.
3. Se for escalar: D-2 e D-8 juntos (mesma estratégia de coordenação via MySQL).
4. D-6 após o deploy do front.
5. Teste de front para `fetchInterceptor`/`AuthContext` (hoje sem runner), já que S-2 muda o que acontece em 401 de rota protegida.
6. R-2 (validar comprimento do segredo JWT na subida) — mudança pequena, mas depende de conferir os segredos reais dos três ambientes.
