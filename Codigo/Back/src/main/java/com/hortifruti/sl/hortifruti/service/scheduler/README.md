# com.hortifruti.sl.hortifruti.service.scheduler

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `DatabaseStorageMonitorService.java` | `@Service` | Consulta o tamanho atual do banco via query nativa em `information_schema.tables` e compara com o limite fixo (1024 MB, threshold de 80%). Sem dependência de notificação/e-mail — usado também por `BackupService`, que só precisa dos números de tamanho. |

> Etapa 2.1-e: `DatabaseStorageAlertService` (que compõe e envia o e-mail) foi para `service.notification`. Este pacote não depende de nenhum outro módulo: é consultado por `backup` e `notification`. Hoje **nenhum método é agendado** (`@Scheduled`) — o nome do pacote é histórico (AUD-044).
