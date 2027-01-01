# com.hortifruti.sl.hortifruti.service.purchase.client

Regras de cliente.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `ClientService.java` | `@Service` | CRUD de `Client`, busca por ID/nome/documento, resumos e clientes com última compra. |
| `ClienteMatchingService.java` | `@Service` | Cruza o cliente lido pela extração (nome parcial/com erro) com o cadastro e sugere o cliente certo. |
| `ClientAddressParser.java` | `@Component` | Parser único do endereço em texto livre (`Rua, Número, Complemento, Bairro, Cidade - UF, CEP`), compartilhado com a emissão de NF-e. |
| `ClientBusinessRules.java` | classe utilitária | Regras de negócio por cliente (vencimento, texto de nota) centralizadas num cadastro único. |
