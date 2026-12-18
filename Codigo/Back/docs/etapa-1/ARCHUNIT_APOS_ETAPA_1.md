# Relatório ArchUnit (modo diagnóstico)

Classes de produção analisadas: 687

| Regra | Achado relacionado | Violações | Descrição |
|---|---|---:|---|
| ARCH-01 | ARQ-02 | 3 | Sem ciclos entre os domínios de service.<domínio> |
| ARCH-02 | ARQ-02 | 26 | Sem ciclos entre domínios atravessando as camadas (controller/service/repository/model/dto/mapper/exception) |
| ARCH-03 | CTR-01 | 3 | Controllers não devem acessar o pacote repository |
| ARCH-04 | CTR-01 / CTR-02 | 22 | Controllers não devem depender de entidades JPA (@Entity) |
| ARCH-05 | Entidades x infraestrutura | 0 | Classes de model não devem depender de service/controller/repository/config |
| ARCH-06 | Entidades x infraestrutura | 0 | Classes de model não devem depender de web/HTTP/clientes (org.springframework.web/http) |
| ARCH-07 | AUD-032 | 127 | Services não devem depender de org.springframework.http (ResponseEntity/HttpHeaders) |
| ARCH-08 | ARQ-04 | 71 | Services não devem depender de clientes de integração em config (FocusNfe, Billet*, BB*, Sicoob*) |
| ARCH-09 | ARQ-02 | 14 | service.purchase (núcleo) não deve depender de service.invoice nem de service.billet |
| ARCH-10 | STO-01 | 61 | service.storage (infraestrutura) não deve depender de model/repository de domínios de negócio |
| ARCH-11 | AUD-039 | 16 | config não deve depender de service.. |
| ARCH-12 | ARQ-01 / AUD-012 | 0 | Métodos @Transactional não devem chamar diretamente clientes HTTP externos (apenas chamadas DIRETAS; sem fluxo transitivo) |
| ARCH-13 | TRX-07 | 0 | Não misturar jakarta.transaction.Transactional com a do Spring |

> Instantâneo após a 3ª rodada da Etapa 1 (686 classes). ARCH-02 permanece em 26: o alerta aos gestores é uma interface em `service.operation` implementada em `service.notification`, justamente para não criar ciclo de pacote. Baseline: `docs/etapa-0/ARCHUNIT_BASELINE.md`.
