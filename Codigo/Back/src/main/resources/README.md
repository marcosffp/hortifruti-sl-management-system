# src/main/resources

Configurações da aplicação Spring Boot por ambiente, dados estáticos usados na inicialização e recursos servidos/utilizados em runtime (templates de e-mail, migrations SQL, imagens).

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `application.properties` | Configuração Spring Boot | Configurações comuns a todos os ambientes: datasource (driver, pool HikariCP), JWT/cookie de autenticação, proteção de login (tentativas/lockout), integrações (Google Maps/Drive, Sicoob, Banco do Brasil, OpenWeather, Focus NFe, UltraMsg, SendGrid/Gmail, Cloudflare R2), upload de arquivos e formato de data JSON. O profile ativo é escolhido via `SPRING_PROFILES_ACTIVE` (padrão `local`). |
| `application-local.properties` | Configuração Spring Boot (profile `local`) | Datasource MySQL local (`docker-compose.yml` ou instalação local), `ddl-auto=update`, `LOCAL_JWT_SECRET`, credenciais de homologação da Focus NFe (não há sandbox própria para local) e bucket R2 de homologação. |
| `application-hml.properties` | Configuração Spring Boot (profile `hml`) | Datasource MySQL de homologação (Railway, prefixo `HML_`, `ddl-auto=validate`), `HML_JWT_SECRET`, cookie de autenticação cross-site (`Secure=true`, `SameSite=None`), URLs de front/back de homologação, credenciais Focus NFe e bucket R2 de homologação. |
| `application-prod.properties` | Configuração Spring Boot (profile `prod`) | Datasource MySQL de produção (Railway, prefixo `PROD_`, `ddl-auto=validate`, Flyway sem baseline automático), `PROD_JWT_SECRET`, cookie cross-site, credenciais Focus NFe/bucket R2 de produção, e desativação do Swagger/OpenAPI (`springdoc.api-docs.enabled=false`) por segurança. |
| `db/migration/` | Migrations Flyway (`V1`..`V40`) | Única forma de alterar o schema em `hml` e `prod` (`ddl-auto=validate`); só o perfil `local` usa `ddl-auto=update`. Em `prod` o baseline automático é desligado (`baseline-on-migrate=false`). **As migrations sozinhas não constroem um banco vazio** (a V23 altera `combined_scores` sem que a tabela exista): a primeira execução exige carregar o esquema de produção e usar baseline 27 (ver README da raiz, seção Banco de Dados; coberto por `EmptyDatabaseBootstrapMysqlTest`). |
| `products.yml` | Dados estáticos (YAML) | Catálogo de produtos usado na emissão de nota fiscal: código, descrição, NCM, CFOP, código ICMS e unidades comercial/tributável de cada item (hortifrutigranjeiros, bebidas, taxa de entrega, etc.). Carregado por serviços de nota fiscal para montar os itens da NF-e a partir do código do produto. |

## Subpacotes

- `static/` — imagens estáticas (ver `static/README.md`).
- `templates/` — templates de e-mail (ver `templates/README.md`).
