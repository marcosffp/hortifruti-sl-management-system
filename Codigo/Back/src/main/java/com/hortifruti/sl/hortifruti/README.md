# com.hortifruti.sl.hortifruti

Pacote raiz da aplicação Spring Boot do sistema de gestão Hortifruti Santa Luzia LTDA. Contém apenas a classe de bootstrap; toda a lógica de negócio, integrações e camadas da aplicação estão organizadas nos subpacotes abaixo.

| Arquivo | Tipo | Responsabilidade |
| --- | --- | --- |
| `HortifrutiSlApplication.java` | `@SpringBootApplication` | Ponto de entrada da aplicação. Habilita `@EnableAsync` (tarefas assíncronas), `@EnableScheduling` (jobs agendados, ex.: limpeza de refresh tokens) e `@EnableSpringDataWebSupport` com serialização de `Page` via DTO. |

## Subpacotes

- `config/` — configurações do Spring (segurança, JWT, mTLS, Swagger, Jackson, executores) — sem lógica de aplicação (ver `config/README.md` e subpacotes).
- `controller/` — endpoints REST da API.
- `dto/` — objetos de transferência de dados (requests/responses) usados pelos controllers e serviços.
- `exception/` — exceções de domínio e handlers globais.
- `mapper/` — interfaces MapStruct que convertem entre entidades JPA e DTOs (ver `mapper/README.md`).
- `model/` — entidades JPA e enums de domínio.
- `repository/` — interfaces Spring Data JPA de acesso ao banco.
- `service/` — regras de negócio: conciliação bancária, boletos, notas fiscais, compras/vendas, tabela de preços, recebimentos de cartão (Cielo), mapas, backup, clima, frete, notificações, operações idempotentes, storage e dashboard.
- `tools/` — ferramentas de manutenção pontuais, fora do fluxo normal da aplicação (ver `tools/README.md`).
- `websocket/` — transporte WebSocket de tempo real (handler e interceptor de handshake); depende só de `service.realtime` (ver `websocket/README.md`).
- `util/` — utilitários estáticos compartilhados entre serviços (ver `util/README.md`).
- `integration/` — clientes HTTP dos sistemas externos (BB, Sicoob, Focus NFe, Gemini, Google Maps/Places, OSRM, OpenWeather, UltraMsg); ver `integration/README.md`.
