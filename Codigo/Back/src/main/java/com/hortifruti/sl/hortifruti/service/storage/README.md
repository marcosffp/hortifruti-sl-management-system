# com.hortifruti.sl.hortifruti.service.storage

Camada de armazenamento de arquivos no Cloudflare R2 (compatível com S3): upload/download/movimentação genéricos .

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `R2StorageService.java` | `@Service` | Operações genéricas no bucket R2 via `S3Client`: `upload` (lança `StorageException` em falha, pois a operação de negócio não deve ser considerada concluída), `download`, `delete` (desfaz upload órfão) e `moveToCancelled` (copy + delete, só apaga o original se a cópia for bem-sucedida, para nunca perder o arquivo). |
| `StorageKeyGenerator.java` | classe utilitária (métodos estáticos) | Gera chaves de objeto no padrão `prefixo/ambiente/AAAA/MM/idNegocio_timestamp.ext` (ex.: `boletos/prod/2026/07/42_20260718_143210.pdf`) e uma variante que insere um segmento extra (ex.: `cancelados`) logo após prefixo/ambiente, preservando o restante da chave original. |

> Etapa 2 (2.1-b): este pacote ficou só com infraestrutura genérica de R2. `BilletFileStorageService` foi para `service.billet`, `CombinedScorePhotoFileStorageService` para `service.purchase` e a migração de legado (`LegacyStorageMigration*`) para `service.migration`, porque dependiam de model/repository de domínios e fechavam ciclos entre pacotes.
