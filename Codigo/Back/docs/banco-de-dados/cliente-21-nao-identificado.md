# Cliente 21 (apagado): o que o sistema ainda sabe e o que falta (E5)

Registro **fora do banco**, para a contabilidade completar. O cadastro do cliente 21 foi apagado (B-01) e o agrupamento dele foi reatribuído ao "CLIENTE ARQUIVADO / NÃO IDENTIFICADO" (N-02, 15/12/2026). A identidade original só existe na Sefaz/Focus NFe e na contabilidade.

## O que o banco guarda

| Campo | Valor |
| --- | --- |
| Agrupamento | **232** |
| Status | PAGO |
| Valor | R$ 2.877,08 |
| Confirmado em | 03/05/2026 |
| Tem NF | Sim (`has_invoice = 1`) |
| Ref da NF (Focus NFe) | `ce26064e-7a8c-45f9-b44e-dccd23f7e34f` |
| XML local | **Não** (a NF é anterior a 16/05/2026, quando começou a guarda do XML) |
| Boleto | Não |
| Cliente original | 21 (anotado em `combined_score_client_change_log`, usuário `migracao-N-02`) |

## Como recuperar a identidade

1. Consultar a NF na Focus NFe pela ref acima (a resposta traz destinatário, CNPJ/CPF e número). O destinatário continua constando na Sefaz.
2. Perguntar à contabilidade quem era o cliente 21 e se a NF e o pagamento batem com o extrato.

## Preencher (contabilidade)

| Pergunta | Resposta |
| --- | --- |
| Nome / razão social do cliente 21 | |
| CNPJ/CPF | |
| Número da NF-e | |
| O pagamento de R$ 2.877,08 consta no extrato? | |
| Pode ser recadastrado e o agrupamento 232 religado a ele? | |

## Outros agrupamentos afetados pela N-02 (mesma lacuna de identidade)

Clientes 10 e 11, sem NF (boleto apenas): **agrupamentos 42, 100, 168, 214, 216, 279, 322, 366** (cliente 10) e **43, 101, 163** (cliente 11).

> Atenção: o agrupamento **214** (cliente 10, R$ 591,51, 01/05/2026) está **PENDENTE** há mais de 7 meses, sem boleto. Se for cobrança real, hoje ela não aparece em nenhum cliente. Vale a contabilidade confirmar se foi paga por fora ou se deve ser cancelada.
