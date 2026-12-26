# Etapa 2 — Fase 2.1-d: `purchase → realtime → purchase`

Data: 2026-12-16 · branch `backend-architecture-review` · **sem commit** · JDK 25 · Docker disponível.

## 1. Diagnóstico da dependência original

| Sentido | Onde | O quê |
|---|---|---|
| `purchase → realtime` (legítimo) | `CapturaExtracaoAsyncService.notificar` (único ponto de chamada) | chama `RealtimeNotificationRegistry.notificarCapturaAtualizada(usuarioId, capturaId, StatusCaptura)` a cada mudança de status |
| `realtime → purchase` (**indevido**) | `RealtimeNotificationRegistry` | importava `model.purchase.StatusCaptura` (parâmetro do método e componente do record privado `EventoCapturaAtualizada`) |

- `StatusCaptura` é um enum **só de estado** (`RECEBIDA, EXTRAINDO, PRONTA, ERRO, CONFIRMADA, DESCARTADA`), sem lógica. O dono é `purchase` (entidade `CapturaNotaPendente`, DTO, repository e `CapturaNotaPendenteService`).
- No realtime ele **só era serializado**: o JSON enviado ao front é `{"type":"captura-atualizada","capturaId":N,"status":"<NOME>"}`; o Jackson já emitia `name()` (sem configuração de enum no projeto). O realtime não toma decisão alguma sobre o estado.
- Não havia outra dependência entre os módulos: `realtime → purchase` = 1 (essa) e `purchase → realtime` = 1 (a chamada acima). Fora deles, `DispositivoVinculadoService`, `AuthHandshakeInterceptor`, `RealtimeWebSocketHandler` e `RealtimeTicketController` usam o realtime, mas não `purchase`.
- Não havia testes do realtime nem do produtor das notificações.

## 2. Solução e justificativa

`RealtimeNotificationRegistry.notificarCapturaAtualizada` passou a receber **o nome do estado como `String`**; o record do evento usa `String status`. A conversão explícita fica na fronteira, em `CapturaExtracaoAsyncService.notificar`: `status == null ? null : status.name()`.

Por que `String` e não um enum próprio do realtime: o realtime não precisa **conhecer** os estados, só transmiti-los. Um enum espelho duplicaria seis valores e criaria um ponto de divergência sem benefício; `String` é a representação mais simples e idêntica à que já trafega no JSON. O dono do estado continua sendo `purchase`, `StatusCaptura` não foi movido e nenhuma regra foi duplicada. Sem eventos, interfaces ou abstração nova.

## 3. Arquivos

| Tipo | Arquivo |
|---|---|
| Alterado (main) | `service/realtime/RealtimeNotificationRegistry` (sem import de `purchase`; param/record `String`; Javadoc) |
| Alterado (main) | `service/purchase/CapturaExtracaoAsyncService` (`notificar` converte `name()`) |
| Novo (teste) | `service/realtime/RealtimeNotificationRegistryTest` (13) |
| Novo (teste) | `service/purchase/CapturaExtracaoAsyncServiceNotificationTest` (4) |
| Novo (teste) | `architecture/RealtimeIndependenceTest` (1, regra executável) |
| Removidos | nenhum |

Nenhum outro arquivo de `main` foi tocado (+0 em controllers, configs, entidades, DTOs).

## 4. Dependências antes × depois

| | Antes | Depois |
|---|---|---|
| `realtime → purchase` | 1 (`StatusCaptura`) | **0** |
| `purchase → realtime` | 1 | 1 (inalterada, legítima) |

## 5. Testes

Os testes foram **escritos e executados antes da alteração** (17 verdes contra o código antigo, com o enum). Depois, só mudou a forma de chamar (enum → `name()`); **as strings de payload esperadas não foram alteradas**.

- `RealtimeNotificationRegistryTest` (ObjectMapper real, `WebSocketSession` simulada): payload JSON **exato** para **cada um dos 6 estados** (gerados a partir de `StatusCaptura.values()`, incluindo checagem de que o mapa de payloads cobre todos); `status:null`; payload de `dispositivo-pareado`; destinatários (só as sessões do usuário, todas elas; outro usuário não recebe); sem conexão = não faz nada; sessão fechada não recebe; falha de envio remove a sessão sem afetar as demais; `remover` encerra notificações.
- `CapturaExtracaoAsyncServiceNotificationTest`: **momento e destinatário** — sucesso notifica `EXTRAINDO` e depois `PRONTA` (depois do `save`), para o usuário e o id da captura; falha → `EXTRAINDO` e `ERRO`; reprocessamento atento falho com extração anterior → `PRONTA` (nunca `ERRO`); captura inexistente não notifica.
- `RealtimeIndependenceTest`: `noClasses()` de `service/controller/dto/config.realtime` **não dependem** de `*.purchase`. **Prova de não-vacuidade:** inseri temporariamente uma classe em `service.realtime` que referencia `StatusCaptura` e o teste **falhou** como esperado; a classe foi removida.

| Execução | Resultado |
|---|---|
| Testes novos/pertinentes | 18 verdes |
| `mvn -B test` (JDK 25) | **509 testes** (491 + 18), **0 falhas, 0 erros, 3 ignorados** (os mesmos) |
| `ApplicationStartupTest` (dentro da suíte) | 4 verdes: contexto completo, MySQL 8.4, esquema de produção V27 + Flyway real V28–V38 (11 migrations aplicadas), Hibernate `validate`, 145 rotas idênticas ao contrato congelado |

## 6. ArchUnit

| Regra | Antes (2.1-c) | Depois |
|---|---:|---:|
| ARCH-01 / 09 / 10 | 0 / 0 / 0 | 0 / 0 / 0 |
| ARCH-03 / 04 / 07 / 08 / 11 | 3 / 22 / 127 / 71 / 16 | iguais |
| ARCH-12 / 13 | 0 / 0 | 0 / 0 |
| ARCH-02 (reportado, **não usado como prova**) | 2 | 4 |

**A validação da 2.1-d não usa a contagem do ARCH-02**: é a regra explícita `RealtimeIndependenceTest` (verde, e comprovadamente capaz de falhar) mais a ausência do ciclo na lista.
Observação sobre a limitação já conhecida: o valor reportado subiu de 2 para 4 **porque o ArchUnit passou a listar três ciclos de `backup/googleauth/notification/scheduler` que antes omitia**, não por regressão; o ciclo `purchase>realtime>purchase` **não aparece mais**. Ciclos reais restantes (todos da 2.1-e): `notification↔scheduler`, `backup↔googleauth`, `backup→scheduler→notification→backup`, `backup→scheduler→notification→googleauth→backup` = **4**. A definição da regra ARCH-02 não foi alterada.

## 7. Compatibilidade dos eventos WebSocket

| Item | Situação |
|---|---|
| Nomes/valores de estado | idênticos (`name()` do mesmo enum; coberto por teste para os 6 valores) |
| JSON | idêntico, ordem e nomes de campo (`type`, `capturaId`, `status`) — comparação de string exata |
| `status` nulo | idêntico (`"status":null`) |
| Tipos de evento | `captura-atualizada` e `dispositivo-pareado` inalterados |
| Destinatários / momento | inalterados (testes acima) |
| Atualização de status, compra e captura | não tocados |
| Front, rotas, contratos de API | não alterados (145 rotas idênticas) |

## 8. Riscos e pendências

- O realtime passou a aceitar **qualquer** `String` como estado: um chamador futuro poderia enviar um valor que não existe em `StatusCaptura`. Mitigação atual: o único chamador converte do enum; se aparecerem outros, considerar um tipo próprio. Aceito por simplicidade.
- O teste de payload exercita o registry com `WebSocketSession` simulada; **não** há teste com um cliente WebSocket real (handshake/ticket) — pré-existente, não alterado.
- A regra `RealtimeIndependenceTest` é nova e **falha o build** (ao contrário do diagnóstico). Sugestão para a 2.6: reunir regras desse tipo.
- Formatação (`spotless`) não executada.
- Pendente: **2.1-e** (4 ciclos reais, `BackupException` e `NotificationController`/`scheduler`, sem testes hoje) — **não iniciada**, aguardando aprovação.
