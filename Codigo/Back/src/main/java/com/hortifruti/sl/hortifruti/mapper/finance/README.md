# com.hortifruti.sl.hortifruti.mapper.finance

Mapper do domínio financeiro.

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `TransactionMapper.java` | `interface` (`@Mapper`) | `Transaction` ↔ `TransactionRequest`/`TransactionResponse`, com dados do extrato (`bank`, `origin`); atualização parcial ignora `id`, `createdAt`, `updatedAt` e `hash`. |
