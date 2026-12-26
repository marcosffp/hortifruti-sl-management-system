# Etapa 2 — Fase 2.1-e: ciclos entre `backup`, `googleauth`, `notification` e `scheduler`

Data: 2026-12-16 · branch `backend-architecture-review` · **sem commit** · JDK 25 · Docker disponível.

## 1. Diagnóstico (antes de qualquer alteração)

Achados que mudam a leitura inicial:
- O pacote `scheduler` **não tem nenhum job**: não há `@Scheduled` nele, e `DatabaseStorageAlertService.checkDatabaseStorage()` não é chamado por ninguém (AUD-044, já registrado). Ele contém dois serviços: o **monitor** (consulta pura do tamanho do banco, sem dependências) e o **alerta** (compõe e envia e-mail). Por isso "preservar a execução dos jobs" = não existe job a preservar; o teste abaixo fixa esse fato.
- `BackupException` é, na prática, a exceção da **integração Google** (credenciais, Drive, OAuth, Gmail), não só de backup.
- O `GlobalExceptionHandler` **não tem handler dedicado** para ela: ela cai no handler genérico de `DomainException` (500, título "Erro de Backup", stack trace).

| Origem | Destino | Classe | Motivo | Solução |
|---|---|---|---|---|
| backup | googleauth | `GoogleAuthService`, `AuthorizationFlowFactory` | usa `CredentialManager`/`CredentialConfig`/`DatabaseDataStoreFactory` | **legítima** — mantida |
| backup | scheduler | `BackupService` | tamanho do banco (`DatabaseStorageMonitorService`) | **legítima** — mantida (monitor não depende de nada) |
| **googleauth** | **backup** | `CredentialManager`, `DatabaseDataStore`, `TokenEncryptionService`, `TokenExceptionHandler` | só `exception.backup.BackupException` | **mover a exceção** para o pacote neutro |
| **notification** | **backup** | `GmailApiEmailSender` | só `BackupException` (captura-a e traduz) | idem |
| notification | googleauth | `GmailApiEmailSender` | credenciais Google | **legítima** — mantida |
| **notification** | **scheduler** | `NotificationController` | endpoint de teste usa monitor **e** alerta | alerta sai de `scheduler` (abaixo); monitor: legítima |
| **scheduler** | **notification** | `DatabaseStorageAlertService` | usa `NotificationCoordinator` e `EmailTemplateService` | **mover o alerta** para `notification` |

Ciclos e quais arestas os sustentavam: (1) `notification↔scheduler` = controller→scheduler + alerta→notification; (2) `backup↔googleauth` = `BackupException`; (3) e (4) `backup→scheduler→notification→(backup | googleauth→backup)` = alerta→notification + `BackupException`.

## 2. Solução

1. **`BackupException`: `exception.backup` → `exception` (pacote neutro, junto de `DomainException`).** Justificativa: ela é lançada por backup, googleauth, `Base64FileDecoder` e Gmail; o uso real é "erro da integração Google". Mudou **só o pacote**: mesmo nome, construtores, mensagens, status 500, título e tratamento no `GlobalExceptionHandler`. Não criei exceção genérica nem nova (os `catch (BackupException)` que traduzem o sentinel `AUTHORIZATION_REQUIRED:` em backup/Gmail continuam idênticos). O pacote `exception.backup` ficou vazio e foi removido (README incluso).
2. **`DatabaseStorageAlertService`: `service.scheduler` → `service.notification`.** Justificativa: sua responsabilidade é compor e enviar e-mail (notificação); depende de `NotificationCoordinator`/`EmailTemplateService`. O monitor permanece em `scheduler`, sem dependências. **Nenhum controller foi movido**: `NotificationController` fica onde está (rota, método, payload, status e `@PreAuthorize` intactos) e passou a depender de `notification` (mesmo domínio) e do monitor.

Resultado: grafo em "camadas" sem volta — `googleauth` e `scheduler` não dependem de ninguém dos outros três; `backup` e `notification` não dependem entre si; ambos dependem de `googleauth` e `scheduler`.

## 3. Arquivos

| Tipo | Arquivo |
|---|---|
| Movido (main) | `exception/backup/BackupException` → `exception/BackupException` (pacote + import de `DomainException` removido por ser o mesmo pacote) |
| Movido (main) | `service/scheduler/DatabaseStorageAlertService` → `service/notification/` (+ import do monitor) |
| Removido | `exception/backup/README.md` (e o pacote vazio) |
| Alterados (imports) | 15 arquivos de `main` que importam `BackupException` (backup, googleauth, notification, `Base64FileDecoder`) e 4 de teste, `NotificationController`; READMEs de `scheduler`, `notification`, `exception` |
| Novos (teste) | ver seção 4 |
Nenhuma linha de lógica foi alterada.

## 4. Testes de caracterização (escritos e verdes **antes** da mudança: 31 novos + matriz)

| Arquivo | Testes | O que fixa |
|---|---:|---|
| `BackupExceptionContractTest` | 3 | tipo `DomainException`, 500, título, `logStackTrace`, construtores/causa; **resposta HTTP real** do `GlobalExceptionHandler` (`error`/`message`), inclusive com o sentinel |
| `BackupServiceCharacterizationTest` | 9 | CSV→pasta→upload→apaga temporário (ordem e efeito em disco); mensagens de sucesso/falha; sentinel `AUTHORIZATION_REQUIRED:` passa sem embrulhar e vira link em `…WithAuthLink`; datas inválidas; parâmetros ausentes; delegação ao monitor |
| `BackupControllerCharacterizationTest` | 3 | `POST /backup` 200 / 500 `"Erro: …"`; `GET /backup/storage` `"12.50/1024 MB"` |
| `GoogleAuthBackupExceptionCharacterizationTest` | 4 | criptografia ida/volta; dado corrompido → `BackupException` "Erro ao descriptografar credencial do Google." com causa; arquivo de credenciais inexistente; erro de token ≠ `invalid_grant` → "Erro de autenticação no Google Drive." |
| `GmailApiEmailSenderBackupExceptionTest` | 2 | tradução `BackupException`→`NotificationException` (link de autorização / falha ao autenticar) |
| `DatabaseStorageAlertServiceTest` | 6 | abaixo/no limite; destinatários; template e variáveis (80,0 %; 819,2; 1024); falha de um destinatário não impede os demais; sem e-mail; envio de teste; **nenhum `@Scheduled` hoje** |
| `DatabaseStorageMonitorServiceTest` | 3 | leitura do tamanho, vazio/nulo→0, limite 819,2 e fronteira |
| `NotificationControllerStorageAlertTest` | 1 | JSON do `POST /api/notifications/test/database-storage-alert` (`success`, `message`, percentuais, `isOverThreshold`…) |
| `AuthorizationMatrixCharacterizationTest` | +4 linhas (36 total) | `POST /backup`, `GET /backup/storage`, `POST /api/notifications/test/database-storage-alert`, `GET /api/notifications/accounting/recipients`: **só MANAGER**; anônimo, EMPLOYEE e DEVICE_CAPTURE barrados |

Depois da mudança, os testes foram movidos de pacote junto com a classe quando preciso (`BackupExceptionContractTest`, `DatabaseStorageAlertServiceTest`) e **nenhuma asserção foi alterada**.

## 5. Regras arquiteturais explícitas — `GoogleBackupNotificationDependencyRulesTest` (executável, 4 testes)

| Regra | Resultado |
|---|---|
| `googleauth` não depende de `backup`, `notification`, `scheduler` (qualquer camada) | ✔ |
| `scheduler` não depende de `backup`, `googleauth`, `notification` | ✔ |
| `backup` e `notification` não dependem um do outro | ✔ |
| As 4 fatias não formam ciclo direto ou indireto (ArchUnit restrito ao recorte, onde a enumeração é correta) | ✔ |

**Não vacuosas:** com duas violações temporárias (googleauth→backup e scheduler→notification) 3 das 4 regras falharam; removidas. Dependências legítimas restantes documentadas no Javadoc da classe: `backup→googleauth`, `backup→scheduler`, `notification→googleauth`, `notification→scheduler`.

## 6. Resultados

| Verificação | Resultado |
|---|---|
| `mvn -B test` (JDK 25) | **548 testes** (509 + 39), **0 falhas, 0 erros, 3 ignorados** (os mesmos) |
| `ApplicationStartupTest` | 4 verdes: MySQL 8.4, esquema de produção V27 + Flyway real V28–V38 (11 migrations), Hibernate `validate`, **145 rotas idênticas** ao contrato congelado, beans fiados |
| Matriz de autorização | 36 verdes (as linhas antigas inalteradas) |
| ArchUnit (diagnóstico) | ARCH-01 0, ARCH-02 0*, ARCH-09 0, ARCH-10 0, ARCH-12/13 0; ARCH-03/04/07/08/11 = 3/22/127/71/16 (iguais) |
| Verificação independente | análise de componentes fortemente conexos sobre o grafo de imports dos **24 domínios**: **nenhum ciclo** |

\* o valor global do ARCH-02 **não foi usado como prova** (enumeração não exaustiva, conhecida); a prova são as regras acima e a verificação independente. A definição do ARCH-02 não foi alterada.

## 7. Ciclos reais restantes

**Nenhum** entre domínios, segundo a verificação independente e as regras executáveis. (Esta fase fechava os últimos 4: total eliminado na 2.1: 26 → 0, medido por grupos.) Persistem outras violações não-cíclicas (ARCH-03/04/07/08/11), das fases 2.2–2.5.

## 8. Contratos e comportamentos preservados

- Rotas: 145, idênticas (contrato congelado); nenhum controller movido; autorização: matriz verde, `NotificationController`/`BackupController` não alterados.
- Tipo, mensagens, status e título de `BackupException`; tradução do sentinel de autorização em backup e Gmail; resposta do `GlobalExceptionHandler`.
- Alerta de armazenamento: limite, template, variáveis, destinatários e tolerância a falhas; **sem job** hoje, como antes.
- Transações, integrações Focus/Sicoob, Flyway/V23 e configurações de produção: intocados.

## 9. Riscos e pendências

- `BackupException` no pacote raiz `exception` reflete o uso real, mas o nome continua enganoso para Gmail/OAuth; renomear (ex.: `GoogleIntegrationException`) seria mudança de tipo e fica como decisão futura, não feita aqui.
- `DatabaseStorageAlertService` segue sem agendamento (AUD-044) e o endpoint "excluir depois" de teste continua existindo — fora de escopo.
- Não há teste de integração do fluxo OAuth/Drive/Gmail reais (sem credenciais); cobertos só os pontos que lançam/traduzem `BackupException`.
- `spotless` não executado.
- Fases 2.2 em diante (ARCH-07/08/10-rest/11) **não iniciadas**; aguardando aprovação.
