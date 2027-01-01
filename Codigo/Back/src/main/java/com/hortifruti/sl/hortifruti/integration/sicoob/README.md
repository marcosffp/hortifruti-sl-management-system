# com.hortifruti.sl.hortifruti.config.sicoob

Cliente da API Conta Corrente v4 do Sicoob (extrato bancário por mês/ano), usada na conciliação bancária como alternativa/complemento ao extrato do BB.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `BilletSSLConfig.java` | `@Configuration` | Declara dois clientes mTLS do Sicoob, com o mesmo certificado, proxy, headers, prazos e limites de pool: `billetRestClient` (token e extrato; retry padrão do Apache) e `billetBoletoRestClient` (só o `BilletHttpClient`; sem repetição de POST em 429/503, ver `config/ssl/README.md`). |
| `SicoobExtratoClient.java` | `@Component` | Consulta o extrato mensal da conta corrente Sicoob (`getExtrato`), com retry único após invalidar o token em 401. Reaproveita o token e o `RestClient` mTLS já usados para boleto (`SicoobToken`, bean `billetRestClient`), mas exige o header `client_id` na própria requisição (diferente das chamadas de boleto). |
| `SicoobEnvironmentGuard.java` | `@Component` | O Sicoob não oferece ambiente de homologação/sandbox. Fora do profile "prod" (fail-closed), bloqueia boleto/extrato reais, retornando resultado vazio sem chamar o Sicoob nem gravar nada. |
| `EgressIpLogger.java` | `@Component` | Diagnóstico na subida (`ApplicationReadyEvent`): consulta um serviço de echo para logar o IP de saída da aplicação, útil para investigar bloqueio por allowlist de IP no Sicoob (o IP de saída da Railway pode variar). |
