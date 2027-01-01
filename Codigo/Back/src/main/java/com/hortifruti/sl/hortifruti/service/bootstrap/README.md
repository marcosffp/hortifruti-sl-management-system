# com.hortifruti.sl.hortifruti.service.bootstrap

Dados iniciais executados na subida da aplicação (`CommandLineRunner`). Pacote-folha: nada depende dele (regra em `ConfigBoundaryRulesTest`).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `InitialDataInitializer.java` | `@Component` (`@Order(1)`) | Runner fino: só orquestra a ordem (usuários → catálogo se vazio → frete → reposição se corrompido) chamando `InitialDataService`. |
| `InitialDataService.java` | `@Service` | Antes `config.UserInitializer`. Cada passo é uma **transação própria** (a criação/reposição do catálogo é atômica: ou os 27 produtos, ou nada). A leitura que detecta catálogo corrompido NÃO é transacional, para a falha de leitura não marcar a reposição para rollback. Cria usuários iniciais só se a tabela está vazia (perfil `local`: `root` MANAGER e `admin` EMPLOYEE; demais perfis: um único `admin` MANAGER com senha aleatória no console e troca obrigatória), popula o catálogo climático (ou repopula se corrompido) e cria o frete padrão se inexistente. Idempotente. |
| `FiscalProductInitializer.java` | `@Component` (`@Order(2)`) | Antes `config.FiscalProductInitializer`. Sincroniza `products.yml` com `fiscal_products`. |

A decodificação dos segredos Base64 (`@Order(0)`) ficou em `config.Base64FilesInitializer`.

**Administrador inicial (fora do perfil `local`):** a senha vem só de `BOOTSTRAP_ADMIN_PASSWORD` (propriedade `bootstrap.admin.password`, ou a chave literal). Sem ela, ou fora da regra 8–20 de `UserService.normalizeAndValidatePassword`, a subida **falha** com mensagem que nomeia a variável e nunca o valor. Nada é impresso ou logado além de "conta criada". Só roda com a tabela `users` vazia: usuários existentes nunca são alterados. Operação completa em `Codigo/Back/README.md`, seção "Administrador inicial".

