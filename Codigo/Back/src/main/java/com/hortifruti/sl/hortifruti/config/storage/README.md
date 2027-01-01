# com.hortifruti.sl.hortifruti.config.storage

Configuração do cliente de object storage (Cloudflare R2, compatível com S3) usado para armazenar boletos, notas fiscais e extratos.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `R2Config.java` | `@Configuration` | Declara o bean `S3Client` (AWS SDK v2) apontado para o endpoint do Cloudflare R2, com credenciais estáticas (`r2.access-key-id`/`r2.secret-access-key`), região `auto`, acesso path-style habilitado (exigido pelo R2) e checksums em `WHEN_REQUIRED` (ver abaixo). |

## Checksums do AWS SDK e compatibilidade com o R2

O AWS SDK Java v2 passou, na 2.30.0, a calcular checksum (CRC32) por padrão (`WHEN_SUPPORTED`): o PUT vai como `Content-Encoding: aws-chunked` com trailer `x-amz-checksum-crc32` e as respostas de GET são validadas. A [documentação da Cloudflare](https://developers.cloudflare.com/r2/examples/aws/aws-sdk-java/) registra problemas do R2 com chunked encoding nesse SDK, e o formato que o R2 sempre recebeu do projeto é o PUT simples (`x-amz-content-sha256: UNSIGNED-PAYLOAD`, sem checksum).

Por isso `R2Config` fixa `requestChecksumCalculation` e `responseChecksumValidation` em `WHEN_REQUIRED`, o que preserva esse formato. Desfazer isso só depois de validar o formato novo contra o R2 real.

Diferença conhecida: no SDK 2.29 uma resposta de PUT com ETag diferente do MD5 do corpo virava erro; a partir da 2.30 essa conferência não existe mais (a transferência é por TLS).

### Como validar

- **Automático (sem rede, sem credenciais):** `R2WireCompatibilityTest` sobe um servidor HTTPS local e confere o que `R2Config`/`R2StorageService` enviam (PUT, GET, DELETE, COPY, LIST) e como reagem a 403/404 e a conexão recusada. Rodado por `./mvnw verify`.
- **Manual, contra o R2 de HML (desligado por padrão):** `R2HmlSmokeTest` faz PUT pequeno e de 5 MiB, GET com SHA-256, COPY, LIST e DELETE sob o prefixo exclusivo `etapa3-smoke/<uuid>/`, e se recusa a rodar se o nome do bucket contiver "prod":

```bash
cd Codigo/Back
R2_HML_SMOKE=true \
R2_ENDPOINT=https://<account-id>.r2.cloudflarestorage.com \
HML_R2_ACCESS_KEY_ID=... HML_R2_SECRET_ACCESS_KEY=... HML_R2_BUCKET_NAME=... \
./mvnw -B test -Dtest=R2HmlSmokeTest
```
