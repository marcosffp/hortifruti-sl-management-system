# com.hortifruti.sl.hortifruti.service

Pacote raiz de toda a lógica de negócio do backend. Não contém classes próprias — apenas subpacotes, cada um responsável por um domínio do Sistema de Gestão Hortifruti Santa Luzia. Cada subpacote tem seu próprio README com detalhes de arquivos e regras de negócio.

## Subpacotes

- `backup/` — backup periódico de dados (compras, transações, extratos) para CSV enviado ao Google Drive; possui subpacotes `auth/`, `folders/` e `oauth/` para autenticação/OAuth2 e manipulação de pastas/arquivos do Drive (ver `backup/README.md`).
- `billet/` — emissão, consulta, baixa e conciliação de boletos via API do Sicoob (mTLS) (ver `billet/README.md`).
- `climate/` — recomendação de produtos hortifrúti conforme previsão do tempo (OpenWeather) e sazonalidade, além do CRUD de produtos climáticos (ver `climate/README.md`).
- `dashboard/` — agregações e métricas de receita, custo, margem, fluxo de caixa e ranking de produtos/categorias para o painel administrativo (ver `dashboard/README.md`).
- `finance/` — extratos bancários, transações, relatórios e saldo do Banco do Brasil/Sicoob (ver `finance/README.md`).
- `freight/` — cálculo de frete a partir de distância/tempo (Google Maps Distance Matrix) e configuração de custos operacionais (ver `freight/README.md`).
- `invoice/` — emissão, consulta, cancelamento e anulação de NF-e via Focus NFe, relatórios fiscais (ver `invoice/README.md`).
- `notification/` — e-mail (SendGrid, Gmail SMTP ou Gmail API) e WhatsApp (UltraMsg), com idempotência e alertas a gestores (ver `notification/README.md`).
- `purchase/` — compras, clientes, agrupamento (`CombinedScore`), captura de notas por foto e tabela de preços por cliente (ver `purchase/README.md`).
- `storage/` — upload/download/movimentação de arquivos (PDFs de boletos) no Cloudflare R2 (ver `storage/README.md`).
- `user/` — cadastro de usuários e papéis, login, proteção contra brute-force e refresh tokens (ver `user/README.md`).
- `device/` — pareamento e validação de dispositivos vinculados (ver `device/README.md`).
- `bootstrap/` — dados iniciais na subida (usuários de partida, catálogo, frete, catálogo fiscal) (ver `bootstrap/README.md`).
- `cielo/` — importação e consulta dos recebimentos de cartão a partir dos CSVs da Cielo (ver `cielo/README.md`).
- `maps/` — autocomplete, detalhes e rota do mapa de frete, com cota por usuário (ver `maps/README.md`).
- `operation/` — operações idempotentes e conciliação de operações externas (ver `operation/README.md`).
- `product/` — catálogo de produtos fiscais e import de conversão caixa→kg (ver `product/README.md`).
- `realtime/` — registro de conexões WebSocket e ticket de handshake (ver `realtime/README.md`).
- `billing/` — cancelamento e exclusão definitiva de agrupamentos (ver `billing/README.md`).
- `googleauth/` — credenciais OAuth2 do Google, persistidas e criptografadas (ver `googleauth/README.md`).
- `migration/` — migração única de armazenamento legado para o R2 (ver `migration/README.md`).
- `scheduler/` — monitoramento de armazenamento do banco (ver `scheduler/README.md`).
