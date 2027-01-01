# com.hortifruti.sl.hortifruti.integration.whatsapp

Transporte do WhatsApp (UltraMsg).

| Arquivo | Tipo | Responsabilidade |
|---|---|---|
| `UltraMsgClient.java` | `@Component` | HTTP da API UltraMsg (URL com instância e token, formulário urlencoded). Recebe o telefone já normalizado; decidir formato e tratar a resposta é do `WhatsAppService`. |
