# com.hortifruti.sl.hortifruti.config.ssl

Infraestrutura compartilhada de mTLS (mutual TLS), reaproveitada pelas integrações do Banco do Brasil (`config.bb`) e do Sicoob/boleto (`config.billet`), que usam o mesmo certificado e-CNPJ da empresa.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `MtlsConnectionSettings.java` | `@Builder` (classe de parâmetros) | Encapsula os parâmetros que variam entre os clientes mTLS: tamanho do pool de conexões (`maxConnTotal`/`maxConnPerRoute`), keep-alive, headers padrão, e as factories de exceção (certificado ausente / erro de configuração) específicas de cada integração. |
| `NoPostStatusRetryStrategy.java` | `HttpRequestRetryStrategy` | Política de retry do Apache usada só pelo cliente do boleto: delega tudo à `DefaultHttpRequestRetryStrategy`, exceto que resposta **429/503 a um POST nunca é repetida** (opt-in via `MtlsConnectionSettings.retryStrategy`; sem ela vale o padrão da biblioteca). |
| `MtlsRestClientFactory.java` | `@Component` | Monta um `RestClient` com `SSLContext` carregado a partir do PFX (decodificado via `Base64FileDecoder`) e senha (`mtls.shared-certificate.pfx-password` — nome com namespace de propósito, já que o mesmo certificado/senha é usado por BB e Sicoob), TLS 1.2/1.3, pool de conexões via Apache HttpClient 5, a partir de um `MtlsConnectionSettings`. Usado por `BBSSLConfig` e `BilletSSLConfig`. |

## Testes e comportamentos conhecidos

`MtlsRestClientFactoryCharacterizationTest` (em `src/test`) sobe um servidor TLS local que **exige certificado de cliente**, com uma PKI fictícia gerada na hora (`support/TestPki`, via `keytool`; nenhum certificado real). Cobre TLS 1.2/1.3, cliente não confiável e expirado (emitido por uma AC de teste), servidor não confiável, PFX ausente, senha errada, headers padrão, retry de I/O e proxy HTTP com `CONNECT` autenticado. É a rede de segurança para trocar a versão do Apache HttpClient 5. O teste de timeout de 30 s é opt-in: `./mvnw test -Dtest=MtlsRestClientFactoryCharacterizationTest -Dmtls.slow=true`.

Comportamentos observados (caracterizados, não alterados):

- **Cada requisição abre uma conexão TLS nova.** Com certificado de cliente o HttpClient 5 amarra a conexão ao "user token" (principal TLS); como cada chamada do cliente HTTP usa um contexto novo, o token não casa e o pool não reaproveita a conexão (há um handshake mTLS por chamada). Com `NoopUserTokenHandler` a conexão seria reaproveitada (provado no teste). Possível melhoria futura, fora do escopo da atualização de dependências.
- **Retry por resposta 429/503 (padrão do Apache):** repete **uma vez** em qualquer método, inclusive POST, após 1 s ou o `Retry-After` (se maior que o timeout de resposta, não repete). Vale para BB e para o token/extrato do Sicoob. **Exceção deliberada:** o `BilletHttpClient` usa o bean `billetBoletoRestClient` com `NoPostStatusRetryStrategy`, então o POST de emissão e de baixa de boleto **não** é repetido em 429/503 (a operação pode já ter sido processada e a idempotência não está comprovada).
- **Retry de I/O:** `GET` (idempotente) é repetido uma vez; `POST` não. A partir do HttpClient 5.7 a repetição espera ~1 s (antes era imediata).
- **Timeouts fixos:** conexão/leitura de 30 s (`RequestConfig` e `TlsConfig`).
- **`httpcore5` precisa acompanhar o `httpclient5`:** o `pom.xml` fixa `httpcore5.version` porque o BOM do Spring Boot gerencia uma versão mais antiga (sem isso, `NoSuchFieldError` em runtime).

