# Etapa 2 — Contratos Frontend/Backend

| Item | Valor |
| --- | --- |
| Data | 2026-12-17 |
| Módulo | `Codigo/Front` (o backend foi **lido**, não alterado) |
| Base | Branch `marcosffp/docs-diagnostico-frontend`, a partir de `e44143a7` (Etapa 0 já na `prod`) |
| Natureza | Correção do frontend para respeitar os contratos reais do backend. Alterações **locais, não commitadas**. |
| Relação com o diagnóstico | Achados novos usam IDs `FRONT-028` em diante. A Etapa 2 também atua sobre `FRONT-002`, `FRONT-003`, `FRONT-017` e `FRONT-024` (seção 9). Ver também a seção "Etapa 2" em `DIAGNOSTICO_TECNICO_FRONTEND.md`. |

> **Atualização:** as pendências desta etapa (`PUT /users`, metadados e documento de lançamentos, `GET` que emitia boleto, destinatários contábeis) foram fechadas na Etapa 2.1; ver a seção 21 de `DIAGNOSTICO_TECNICO_FRONTEND.md`. Os trechos abaixo registram o estado ao fim da Etapa 2.

> **Rótulos.** *Comprovado* = lido no código (arquivo) ou reproduzido por teste/comando. *Suspeita* = depende de comportamento que não foi observado. Nenhuma chamada real a backend, integração externa ou serviço de negócio foi feita; os testes usam mocks de `fetch`.

---

## 1. Resumo

- **124 chamadas HTTP** nos serviços do frontend foram mapeadas contra **143 rotas** dos controllers do backend: 123 a rotas do backend e 1 ao ViaCEP (externo).
- **Antes:** 8 chamadas apontavam para rotas que **não existem** no backend (todas em código sem chamador). **Depois:** 0. As 123 restantes têm verbo e caminho existentes.
- Foram corrigidas **5 incompatibilidades comprovadas** de campo/payload/contrato (seção 4) e unificado o tratamento de erro HTTP (seção 5).
- **Fluxo de troca obrigatória de senha implementado** (`mustChangePassword` / `PASSWORD_CHANGE_REQUIRED`), que era a incompatibilidade prioritária (seção 6).
- As **Server Actions do Google/OSRM** passaram a exigir sessão válida confirmada no backend (seção 7).
- **Testes:** 136 → **255** (+119). Um teste de deriva de contrato falha se um serviço chamar rota/verbo que o backend não tem.
- **Backend: nenhuma alteração.** Itens que dependem dele estão na seção 10.

---

## 2. Método

1. **Frontend:** varredura de todo `fetch(` e `fetchWithAuth(` em `src/services` e `useRealtimeSocket`; resolução de constantes de prefixo (`BASE_PATH`, `DISPOSITIVOS_PATH`, `API_BASE_URL_WITH_API_PREFIX`) e de variáveis `url`.
2. **Backend:** extração de `@RequestMapping` de classe + `@Get/Post/Put/Patch/DeleteMapping` de método em todos os `*Controller.java`, mais `@PreAuthorize` e as regras centrais de `SecurityConfig`.
3. **Cruzamento** por (verbo, caminho normalizado). Para os DTOs: comparação de campos entre interfaces TypeScript e `record`s Java, com leitura manual de cada divergência.
4. **Leitura direta** de `SecurityFilter`, `AuthController`, `UserController`, `UserService`, `GlobalExceptionHandler` e `SecurityErrorResponses` para autenticação e erros.

**Limites do levantamento.** Verbos e caminhos foram comparados para **todas** as chamadas. Corpos e parâmetros foram comparados campo a campo nos DTOs que a comparação automática pareou, e por leitura nos fluxos de autenticação, lançamentos, boletos, notas, extratos e notificações. **Não foi feita** validação ponta a ponta contra um backend em execução.

---

## 3. Inventário de contratos

Cada linha é uma chamada do frontend. "Autenticação" é derivada de `@PreAuthorize` (método ou classe) e das regras centrais de `SecurityConfig`; "MANAGER/EMPLOYEE" significa qualquer usuário autenticado dessas duas funções. `{}` marca parâmetro de caminho.

| Funcionalidade | Método | Endpoint | Autenticação | Frontend | Backend | Situação |
|---|---|---|---|---|---|---|
| Agrupamentos | GET | `/combined-scores` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:24` | CombinedScoreController.listGroupings | Compatível |
| Agrupamentos | POST | `/combined-scores/create` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:55` | CombinedScoreController.createCombinedScore | Compatível |
| Agrupamentos | DELETE | `/combined-scores/{}` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:72` | CombinedScoreCancellationController.cancelGrouping | Compatível |
| Agrupamentos | PATCH | `/combined-scores/{}/client` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:87` | CombinedScoreController.changeClient | Compatível |
| Agrupamentos | POST | `/combined-scores/{}/recalculate` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:108` | CombinedScoreController.recalculate | Compatível |
| Agrupamentos | PATCH | `/combined-scores/confirm-payment/{}` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:128` | CombinedScoreController.confirmPayment | Compatível |
| Agrupamentos | PATCH | `/combined-scores/cancel-payment/{}` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:143` | CombinedScoreController.cancelPayment | Compatível |
| Agrupamentos | GET | `/combined-scores/{}/grouped-products` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:160` | CombinedScoreController.getGroupedProductsByCombinedScoreId | Compatível |
| Agrupamentos | GET | `/combined-scores/{}/imagens` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:170` | CombinedScoreController.listImages | Compatível |
| Agrupamentos | GET | `/combined-scores/{}/fotos/pdf` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:180` | CombinedScoreController.downloadPhotosPdf | Compatível |
| Agrupamentos | GET | `/combined-scores/last-per-client` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:193` | CombinedScoreController.getLastGroupingPerClient | Compatível |
| Agrupamentos | POST | `/combined-scores/create-wildcard-billet` | MANAGER/EMPLOYEE | `services/combinedScoreService.ts:206` | CombinedScoreController.createWildcardBillet | Compatível |
| Autenticação | POST | `/auth` | pública | `services/authService.ts:75` | AuthController.login | Compatível |
| Autenticação | GET | `/auth/me` | pública | `services/authService.ts:109` | AuthController.me | Compatível |
| Autenticação | POST | `/auth/refresh` | pública | `services/authService.ts:130` | AuthController.refresh | Compatível |
| Autenticação | POST | `/auth/logout` | pública | `services/authService.ts:148` | AuthController.logout | Compatível |
| Backup | GET | `/backup/storage` | MANAGER | `services/backupService.ts:26` | BackupController.getDatabaseStorage | Compatível |
| Backup | POST | `/backup` | MANAGER | `services/backupService.ts:58` | BackupController.performBackup | Compatível |
| Boletos | GET | `/billet/generate/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:24` | BilletController.generateBillet | Compatível |
| Boletos | GET | `/billet/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:50` | BilletController.getBilletCombinedScore | Compatível |
| Boletos | GET | `/billet/client/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:86` | BilletController.listBilletByPayer | Compatível |
| Boletos | GET | `/billet/open` | MANAGER/EMPLOYEE | `services/billetService.ts:109` | BilletController.listAllOpenBillets | Compatível |
| Boletos | GET | `/billet/issue-copy/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:129` | BilletController.issueCopy | Compatível |
| Boletos | GET | `/billet/{}/file` | MANAGER/EMPLOYEE | `services/billetService.ts:152` | BilletController.downloadStoredBillet | Compatível |
| Boletos | POST | `/billet/cancel/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:180` | BilletController.cancelBillet | Compatível |
| Boletos | POST | `/billet/cancel-by-number` | MANAGER/EMPLOYEE | `services/billetService.ts:203` | BilletController.cancelBilletByNumber | Compatível |
| Boletos | PATCH | `/billet/mark-paid/{}` | MANAGER/EMPLOYEE | `services/billetService.ts:231` | BilletController.markBilletAsPaid | Compatível |
| CEP | GET | `https://viacep.com.br/ws/${cepLimpo}/json/` | — | `services/cepService.ts:29` | (externo) | Externo (ViaCEP) |
| Captura de nota | POST | `/api/compras/notas/capturas` | MANAGER/EMPLOYEE/DEVICE_CAPTURE | `services/capturaNotaService.ts:40` | NotaController.capturar | Compatível |
| Captura de nota | GET | `/api/compras/notas/pendentes` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:59` | NotaController.pendentes | Compatível |
| Captura de nota | GET | `/api/compras/notas/pendentes/{}/imagem` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:74` | NotaController.imagem | Compatível |
| Captura de nota | POST | `/api/compras/notas/pendentes/{}/descartar` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:90` | NotaController.descartar | Compatível |
| Captura de nota | POST | `/api/compras/notas/pendentes/{}/reprocessar` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:102` | NotaController.reprocessar | Compatível |
| Captura de nota | GET | `/api/compras/notas/tabela-preco-vigente` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:123` | NotaController.tabelaPrecoVigente | Compatível |
| Captura de nota | POST | `/api/compras/notas/pendentes/{}/confirmar` | MANAGER/EMPLOYEE | `services/capturaNotaService.ts:142` | NotaController.confirmarCaptura | Compatível |
| Catálogo fiscal | GET | `/fiscal-products` | MANAGER/EMPLOYEE | `services/fiscalProductService.ts:8` | FiscalProductController.getAllFiscalProducts | Compatível |
| Clientes | GET | `/clients` | MANAGER/EMPLOYEE | `services/clientService.ts:16` | ClientController.getAllClients | Compatível |
| Clientes | GET | `/clients/{}` | MANAGER/EMPLOYEE | `services/clientService.ts:36` | ClientController.getClientById | Compatível |
| Clientes | POST | `/clients/register` | MANAGER/EMPLOYEE | `services/clientService.ts:56` | ClientController.registerClient | Compatível |
| Clientes | PUT | `/clients/{}` | MANAGER/EMPLOYEE | `services/clientService.ts:83` | ClientController.updateClient | Compatível |
| Clientes | DELETE | `/clients/{}` | MANAGER/EMPLOYEE | `services/clientService.ts:106` | ClientController.deleteClient | Compatível |
| Clientes | GET | `/clients/name/{}` | MANAGER/EMPLOYEE | `services/clientService.ts:123` | ClientController.getClienteByName | Compatível |
| Clientes | GET | `/clients/{}/summary` | MANAGER/EMPLOYEE | `services/clientService.ts:146` | ClientController.getClientSummary | Compatível |
| Clientes | GET | `/clients/for-selection` | MANAGER/EMPLOYEE | `services/clientService.ts:165` | ClientController.getAllClientsForSelection | Compatível |
| Compras | POST | `/purchases/process` | MANAGER | `services/purchaseService.ts:20` | PurchaseController.processPurchase | Compatível |
| Compras | POST | `/purchases/manual` | MANAGER | `services/purchaseService.ts:43` | PurchaseController.createManualPurchase | Compatível |
| Compras | GET | `/purchases/client/{}/ordered` | MANAGER/EMPLOYEE | `services/purchaseService.ts:65` | PurchaseController.getPurchasesByClientOrdered | Compatível |
| Compras | DELETE | `/purchases/{}` | MANAGER | `services/purchaseService.ts:90` | PurchaseController.deletePurchase | Compatível |
| Compras | GET | `/purchases/{}/products` | MANAGER/EMPLOYEE | `services/purchaseService.ts:108` | PurchaseController.getInvoiceProductsByPurchaseId | Compatível |
| Compras | POST | `/purchases/{}/products` | MANAGER | `services/purchaseService.ts:125` | PurchaseController.addInvoiceProduct | Compatível |
| Compras | POST | `/purchases/{}/duplicate` | MANAGER | `services/purchaseService.ts:150` | PurchaseController.duplicatePurchase | Compatível |
| Compras | PATCH | `/purchases/{}/date` | MANAGER | `services/purchaseService.ts:177` | PurchaseController.updatePurchaseDate | Compatível |
| Compras | PATCH | `/purchases/{}/client` | MANAGER | `services/purchaseService.ts:205` | PurchaseController.changeClient | Compatível |
| Compras | PUT | `/invoice-products/{}` | MANAGER | `services/purchaseService.ts:233` | InvoiceProductController.updateInvoiceProduct | Compatível |
| Compras | DELETE | `/invoice-products/{}` | MANAGER | `services/purchaseService.ts:252` | InvoiceProductController.deleteInvoiceProduct | Compatível |
| Compras | GET | `/purchases/{}/imagem` | MANAGER/EMPLOYEE | `services/purchaseService.ts:265` | PurchaseController.getImagem | Compatível |
| Conversão caixa→kg | POST | `/api/produtos/conversao-caixa/importar` | MANAGER | `services/conversaoCaixaService.ts:11` | ConversaoCaixaController.importar | Compatível |
| Dashboard | GET | `/dashboard` | MANAGER | `services/dashboardService.ts:73` | DashboardController.getDashboardData | Compatível |
| Dispositivos | POST | `/api/dispositivos/pareamento/iniciar` | MANAGER/EMPLOYEE | `services/dispositivoService.ts:32` | DispositivoController.iniciarPareamento | Compatível |
| Dispositivos | POST | `/api/dispositivos/pareamento/confirmar` | pública | `services/dispositivoService.ts:59` | DispositivoController.confirmarPareamento | Compatível |
| Dispositivos | GET | `/api/dispositivos/pareamento/status` | pública | `services/dispositivoService.ts:81` | DispositivoController.status | Compatível |
| Dispositivos | POST | `/api/dispositivos/pareamento/desvincular` | pública | `services/dispositivoService.ts:105` | DispositivoController.desvincularLocal | Compatível |
| Dispositivos | GET | `/api/dispositivos` | MANAGER/EMPLOYEE | `services/dispositivoService.ts:122` | DispositivoController.listar | Compatível |
| Dispositivos | DELETE | `/api/dispositivos/{}` | MANAGER/EMPLOYEE | `services/dispositivoService.ts:140` | DispositivoController.revogar | Compatível |
| Extratos bancários | POST | `/statements/sicoob-api/import` | MANAGER | `services/statementApiService.ts:42` | StatementController.importFromSicoobApi | Compatível |
| Extratos bancários | POST | `/statements/bb-api/import` | MANAGER | `services/statementApiService.ts:66` | StatementController.importFromBBApi | Compatível |
| Extratos bancários | GET | `/statements/sicoob-api/export/pdf` | MANAGER | `services/statementApiService.ts:94` | StatementController.exportSicoobExtratoPdf | Compatível |
| Extratos bancários | GET | `/statements/sicoob-api/export/excel` | MANAGER | `services/statementApiService.ts:118` | StatementController.exportSicoobExtratoExcel | Compatível |
| Extratos bancários | GET | `/statements/bb-api/export/pdf` | MANAGER | `services/statementApiService.ts:135` | StatementController.exportBBExtratoPdf | Compatível |
| Extratos bancários | GET | `/statements/bb-api/export/excel` | MANAGER | `services/statementApiService.ts:152` | StatementController.exportBBExtratoExcel | Compatível |
| Frete | POST | `/distance` | MANAGER/EMPLOYEE | `services/freightService.ts:26` | DistanceController.getDistance | Compatível |
| Frete | GET | `/distance/freight-config` | MANAGER/EMPLOYEE | `services/freightService.ts:46` | DistanceController.getFreightConfig | Compatível |
| Frete | PATCH | `/distance/freight-config` | MANAGER/EMPLOYEE | `services/freightService.ts:70` | DistanceController.updateFreightConfig | Compatível |
| Lançamentos | GET | `/transactions/revenue` | MANAGER | `services/transactionService.ts:66` | TransactionController.getTotalRevenue | Compatível |
| Lançamentos | GET | `/transactions/expenses` | MANAGER | `services/transactionService.ts:96` | TransactionController.getTotalExpenses | Compatível |
| Lançamentos | GET | `/transactions/balance` | MANAGER | `services/transactionService.ts:126` | TransactionController.getTotalBalance | Compatível |
| Lançamentos | GET | `/transactions` | MANAGER | `services/transactionService.ts:164` | TransactionController.getAllTransactions | Compatível |
| Lançamentos | PUT | `/transactions/{}` | MANAGER | `services/transactionService.ts:197` | TransactionController.updateTransaction | Compatível |
| Lançamentos | DELETE | `/transactions/{}` | MANAGER | `services/transactionService.ts:218` | TransactionController.deleteTransaction | Compatível |
| Lançamentos | POST | `/transactions/export` | MANAGER | `services/transactionService.ts:242` | TransactionController.exportTransactionsAsExcel | Compatível |
| Lançamentos | POST | `/transactions/export-complete` | MANAGER | `services/transactionService.ts:271` | TransactionController.exportTransactionsComplete | Compatível |
| Lançamentos | GET | `/transactions/categories` | MANAGER/EMPLOYEE | `services/transactionService.ts:294` | TransactionController.getAllCategories | Compatível |
| Notas fiscais | POST | `/invoices/issue/{}` | MANAGER/EMPLOYEE | `services/invoiceService.ts:53` | InvoiceController.issueInvoice | Compatível |
| Notas fiscais | GET | `/invoices/consulta/{}` | MANAGER/EMPLOYEE | `services/invoiceService.ts:78` | InvoiceController.consultInvoice | Compatível |
| Notas fiscais | GET | `/invoices/{}/danfe` | MANAGER/EMPLOYEE | `services/invoiceService.ts:103` | InvoiceController.downloadDanfe | Compatível |
| Notas fiscais | GET | `/invoices/{}/xml/download` | MANAGER/EMPLOYEE | `services/invoiceService.ts:123` | InvoiceController.downloadXml | Compatível |
| Notas fiscais | POST | `/invoices/issue-with-billet/{}` | MANAGER/EMPLOYEE | `services/invoiceService.ts:160` | InvoiceController.issueInvoiceWithBillet | Compatível |
| Notas fiscais | GET | `/invoices/open` | MANAGER/EMPLOYEE | `services/invoiceService.ts:200` | InvoiceController.listOpenInvoiceOnly | Compatível |
| Notas fiscais | POST | `/invoices/{}/reconciliar` | MANAGER/EMPLOYEE | `services/invoiceService.ts:223` | InvoiceController.reconcileInvoice | Compatível |
| Notas fiscais | DELETE | `/invoices/{}/cancel` | MANAGER/EMPLOYEE | `services/invoiceService.ts:250` | InvoiceController.cancelInvoice | Compatível |
| Notas fiscais | POST | `/invoices/{}/annul` | MANAGER | `services/invoiceService.ts:275` | InvoiceController.annulInvoice | Compatível |
| Notas fiscais | GET | `/invoices/annulments/{}` | MANAGER/EMPLOYEE | `services/invoiceService.ts:301` | InvoiceController.getAnnulment | Compatível |
| Notificações | POST | `/api/notifications/accounting/generic-files` | MANAGER/EMPLOYEE | `services/bulkNotificationService.ts:96` | NotificationController.sendGenericFilesToAccounting | Compatível |
| Notificações | POST | `/api/notifications/client/documents` | MANAGER/EMPLOYEE | `services/bulkNotificationService.ts:172` | NotificationController.sendDocumentsToClient | Compatível |
| Notificações | GET | `/api/notifications/accounting/recipients` | MANAGER | `services/bulkNotificationService.ts:231` | NotificationController.getAccountingRecipients | Compatível |
| Produtos e recomendações | GET | `/api/weather/forecast/5days` | MANAGER/EMPLOYEE | `services/productService.ts:54` | WeatherForecastController.getFiveDayForecast | Compatível |
| Produtos e recomendações | GET | `/api/recommendations/by-date` | MANAGER | `services/productService.ts:76` | ClimateProductRecommendationController.getRecommendationsByDate | Compatível |
| Produtos e recomendações | GET | `/api/recommendations/by-temperature/{}` | MANAGER | `services/productService.ts:98` | ClimateProductRecommendationController.getProductsByTemperature | Compatível |
| Produtos e recomendações | POST | `/products` | MANAGER | `services/productService.ts:116` | ProductController.createProduct | Compatível |
| Produtos e recomendações | GET | `/products` | MANAGER | `services/productService.ts:132` | ProductController.getAllProducts | Compatível |
| Produtos e recomendações | PUT | `/products/{}` | MANAGER | `services/productService.ts:150` | ProductController.updateProduct | Compatível |
| Produtos e recomendações | DELETE | `/products/{}` | MANAGER | `services/productService.ts:166` | ProductController.deleteProduct | Compatível |
| Recebimentos de cartão | GET | `/api/recebimentos-cartao` | MANAGER | `services/cieloService.ts:15` | CieloRecebimentoController.consultar | Compatível |
| Recebimentos de cartão | POST | `/api/recebimentos-cartao/importar` | MANAGER | `services/cieloService.ts:43` | CieloRecebimentoController.importar | Compatível |
| Relatórios | GET | `/dashboard/icms-report/monthly/{}/{}` | MANAGER | `services/reportService.ts:7` | ReportTaxController.generateMonthlyReports | Compatível |
| Saldo bancário | GET | `/finance/bank-balance` | MANAGER | `services/bankBalanceService.ts:13` | BankBalanceController.getSaldoDisponivel | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/clientes/{}/importar` | MANAGER | `services/tabelaPrecoClienteService.ts:20` | TabelaPrecoClienteController.importar | Compatível |
| Tabela de preços do cliente | GET | `/api/compras/tabelas-preco-cliente/{}` | MANAGER | `services/tabelaPrecoClienteService.ts:42` | TabelaPrecoClienteController.buscar | Compatível |
| Tabela de preços do cliente | GET | `/api/compras/tabelas-preco-cliente/clientes/{}` | MANAGER | `services/tabelaPrecoClienteService.ts:60` | TabelaPrecoClienteController.listarPorCliente | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/{}/itens/{}/confirmar` | MANAGER | `services/tabelaPrecoClienteService.ts:80` | TabelaPrecoClienteController.confirmarItem | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/{}/itens/{}/sem-correspondencia` | MANAGER | `services/tabelaPrecoClienteService.ts:101` | TabelaPrecoClienteController.marcarSemCorrespondencia | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/{}/confirmar-lote` | MANAGER | `services/tabelaPrecoClienteService.ts:117` | TabelaPrecoClienteController.confirmarEmLote | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/{}/confirmar` | MANAGER | `services/tabelaPrecoClienteService.ts:131` | TabelaPrecoClienteController.confirmarTabela | Compatível |
| Tabela de preços do cliente | POST | `/api/compras/tabelas-preco-cliente/{}/duplicar` | MANAGER | `services/tabelaPrecoClienteService.ts:152` | TabelaPrecoClienteController.duplicar | Compatível |
| Tabela de preços do cliente | GET | `/api/compras/tabelas-preco-cliente/{}/exportar/csv` | MANAGER | `services/tabelaPrecoClienteService.ts:170` | TabelaPrecoClienteController.exportarCsv | Compatível |
| Tabela de preços do cliente | GET | `/api/compras/tabelas-preco-cliente/{}/exportar/pdf` | MANAGER | `services/tabelaPrecoClienteService.ts:182` | TabelaPrecoClienteController.exportarPdf | Compatível |
| Tempo real | POST | `/realtime/ws-ticket` | MANAGER/EMPLOYEE | `hooks/useRealtimeSocket.ts:64` | RealtimeTicketController.emitirTicket | Compatível |
| Usuários | POST | `/users/register` | MANAGER | `services/userService.ts:26` | UserController.registerUser | Compatível |
| Usuários | GET | `/users/all` | MANAGER | `services/userService.ts:46` | UserController.getAllUsers | Compatível |
| Usuários | PUT | `/users` | MANAGER | `services/userService.ts:85` | UserController.updateUser | Compatível |
| Usuários | PUT | `/users/{}` | MANAGER | `services/userService.ts:104` | UserController.updateUserById | Compatível |
| Usuários | DELETE | `/users/{}` | MANAGER | `services/userService.ts:124` | UserController.deleteUser | Compatível |
| XMLs fiscais | GET | `/invoices/xml-storage` | MANAGER | `services/fiscalNoteXmlStorageService.ts:12` | InvoiceController.getFiscalNoteXmlsByPeriod | Compatível |
| XMLs fiscais | GET | `/invoices/xml-storage/{}/download` | MANAGER | `services/fiscalNoteXmlStorageService.ts:23` | InvoiceController.downloadStoredXml | Compatível |

### 3.1 Rotas do backend que o frontend não usa (20)

Informativo; não são incompatibilidades.

- `GET /backup/oauth2callback` (BackupController.handleOAuth2Callback)
- `GET /clients/with-last-purchase` (ClientController.getClientsWithLastPurchase)
- `GET /external-operations/summary` (ExternalOperationController.summary)
- `GET /external-operations/{}` (ExternalOperationController.get)
- `GET /external-operations` (ExternalOperationController.list)
- `GET /invoices/{}/annulments` (InvoiceController.listAnnulments)
- `GET /products/count` (ProductController.countProducts)
- `GET /products/search` (ProductController.searchProducts)
- `GET /products/{}` (ProductController.getProductById)
- `GET /purchases/date-range` (PurchaseController.getPurchasesByDateRange)
- `GET /statements` (StatementController.list)
- `GET /transactions/report/excel` (TransactionController.exportTransactionsReportExcel)
- `GET /transactions/report/pdf` (TransactionController.exportTransactionsReportPdf)
- `GET /users/count` (UserController.getUsersCount)
- `POST /api/compras/notas/extrair` (NotaController.extrair)
- `POST /api/compras/notas/upload` (NotaController.upload)
- `POST /api/notifications/send-bulk` (NotificationController.sendBulkNotifications)
- `POST /api/notifications/test/database-storage-alert` (NotificationController.testDatabaseStorageAlert)
- `POST /external-operations/{}/reconcile` (ExternalOperationController.reconcile)
- `POST /external-operations/{}/resolve-not-executed` (ExternalOperationController.resolveNotExecuted)

### 3.2 Contratos conferidos por leitura (sem divergência)

| Contrato | Resultado |
| --- | --- |
| Paginação (`Page<T>`) | O backend serializa `PagedModel` com metadados em `page`; os serviços aceitam `page.*` e os campos na raiz (`combinedScoreService`, `transactionService`, `purchaseService`). Compatível. |
| Dashboard | `DashboardResponse` usa `@JsonProperty("Totais")`, `"FluxoDeCaixa"`, `"Fluxo de Vendas"` etc.; as chaves do TypeScript coincidem. |
| `InvoiceWithBilletResponse` | O backend envia `*Base64`; `invoiceService` converte para `Blob` (`base64ToBlob`). Compatível. |
| Parâmetros de query | `billet/generate` (`number`, `dueDate`), `billet/client` (`codigoSituacao`, `dataInicio`, `dataFim`), extratos (`mes`, `ano`, `diaInicial`, `diaFinal`; BB: `dataInicio`, `dataFim`), `transactions` (`search`, `type`, `category`, `page`, `size`), `dashboard`, `backup` (`startDate`, `endDate`). Nomes coincidem. |
| Multipart | `files`, `file`, `arquivos`, `confirmarSubstituicao`, `to`/`cc`/`bcc`, `clientId`, `channel`, `customMessage`. Nomes coincidem com os `@RequestParam` do backend. |
| Cielo | 409 `precisaConfirmar` e 422 `erros` continuam tratados em `cieloService` (usa o alias legado `mensagem`). |
| Enumerações | `transactionType` `CREDITO`/`DEBITO`, `role` `MANAGER`/`EMPLOYEE`, `status` de agrupamento como texto livre. Sem divergência encontrada. |

---

## 4. Incompatibilidades encontradas e corrigidas

### FRONT-028 — O número do agrupamento nunca chegava à tela (P2)

| Campo | Descrição |
| --- | --- |
| Problema | `CombinedScoreType.number` era lido em 10 pontos, mas `CombinedScoreResponse` (backend) envia **`yourNumber`**. |
| Evidência | `CombinedScoreResponse.java` tem `String yourNumber` e nenhum `number`. O título do card (`CombinedScoreCard`) e os rótulos usavam `score.number || score.id`, então **sempre mostravam o id**. Os modais de produtos e de fotos recebiam `scoreNumber={undefined}`, gerando títulos como "Fotos do Agrupamento undefined". |
| Causa | Campo renomeado no backend; o tipo do frontend não acompanhou. |
| Correção | `CombinedScoreType.yourNumber: string \| null`; usos em `CombinedScoreCard`, `CombinedScoreModals`, `EditGroupingModal`, `SendGroupingDocumentsModal` e `CombinedScoresCards` atualizados. Os modais de produtos/fotos recebem `yourNumber \|\| String(id)`. |
| Arquivos | `types/combinedScoreType.ts`, `components/modules/combined-scores/*`, `components/modules/CombinedScoresCards.tsx`, `components/modals/EditGroupingModal.tsx`, `components/modals/SendGroupingDocumentsModal.tsx` |
| Teste | `CombinedScoreCard.test.tsx`, `combinedScoreService.test.ts` |

### FRONT-029 — Chamadas a rotas que não existem (P2)

| Campo | Descrição |
| --- | --- |
| Problema | 8 chamadas a rotas ausentes do backend: `GET/POST/DELETE/PATCH /grouped-products…` (4), `GET /purchases/client/products`, `POST /acesso`, `POST /acesso/restore`, `GET /notifications/test`. |
| Evidência | Nenhum controller as mapeia. Todas só eram alcançáveis por código **sem chamador**: `ClientProductsTable` (0 importações) → `useGroupedProducts` / `fetchClientProducts`; e métodos de serviço sem uso. |
| Correção | Removidos: `ClientProductsTable.tsx`, `useGroupedProducts.ts`, `groupedProductsService.ts`, `types/groupedType.ts`, `purchaseService.fetchClientProducts` (e o espelho em `usePurchase`), `userAdminService.performBackup/restoreBackup`, `bulkNotificationService.testService`. Nenhuma funcionalidade visível mudou (não havia entrada para elas). |
| Teste | `src/test/contracts.test.ts` (guarda de deriva, seção 8) |

### FRONT-030 — `PUT /transactions/{id}`: payload fora do contrato (P2, parcial)

| Campo | Descrição |
| --- | --- |
| Problema | (a) O frontend enviava `bank`, que `TransactionRequest` **não tem** (o backend ignora). (b) O tipo declarava `document: string \| null`, mas o backend exige `@NotBlank String document`; a tela rotula o campo "opcional". (c) Ao falhar, a mensagem de validação do backend era descartada ("Erro ao atualizar transação: 400"). |
| Correção | `TransactionRequest` sem `bank` e com `document: string`; o campo "Banco" do modal virou somente leitura (editá-lo não tinha efeito); a falha agora exibe a mensagem do backend (seção 5). `TransactionResponse` ganhou `origin?`. |
| **Não corrigido** | O rótulo "Documento (opcional)" continua: um lançamento sem documento **não pode ser editado** (400 do backend). Decisão de negócio/backend (seção 10). `TransactionResponse` também **não traz** `codHistory`, `batch` e `sourceAgency`; o modal usa `"001"` como padrão e, ao salvar, **sobrescreve** os valores reais. Só o backend resolve. |
| Teste | `transactionService.test.ts` |

### FRONT-031 — Tipo `ClientWithLastPurchaseResponse` com campo errado (P3)

`totalPurchases` não existe; o backend envia `lastPurchaseTotal`. Corrigido em `types/clientType.ts`. O tipo não tem usos hoje, então não houve efeito visível.

### FRONT-032 — Server Actions: formato de retorno inconsistente (P3)

`getPlacesAutocomplete` devolvia `{ predictions: [] }` (objeto) nos caminhos de erro e um **array** no sucesso; o consumidor faz `results.map(...)`, que quebra com o objeto. Agora devolve sempre `PlacePrediction[]`. Também foi removido o `cache()` do React, que não tem efeito em Server Actions. Teste: `actions.test.ts`.

---

## 5. Tratamento padronizado de erros

### 5.1 Contrato real do backend

| Origem | Corpo |
| --- | --- |
| `GlobalExceptionHandler` | `{ error, message, timestamp, requestId }` (`error` é o título curto; **`message` é a explicação**). Status: 400 validação, 401, 403, 404, 405, 409, 413, 415, 422 (Cielo), 500, 503. |
| `SecurityErrorResponses` (filtros) | O mesmo corpo, mais campos legados `erro` / `mensagem`, e `code: "PASSWORD_CHANGE_REQUIRED"` no 403 de troca de senha. |
| Login bloqueado | 401 com `retryAfter` (segundos). |
| Cielo | 409 com `precisaConfirmar`; 422 com `erros[]`; alias `mensagem` mantido. |

### 5.2 Problemas encontrados (comprovados)

- **5 funções locais duplicadas** de leitura de erro (`dispositivoService`, `statementApiService`, `tabelaPrecoClienteService`, `capturaNotaService`, `conversaoCaixaService`), algumas usando `error` (título) como mensagem.
- **Dezenas de pontos** que descartavam o corpo e mostravam só `"Erro ao …: 400"` ou `statusText`. Em HTTP/2 o `statusText` é vazio, então o usuário via `"Erro ao criar produto: "`, sem status nem motivo.
- Falha de rede aparecia como "Failed to fetch".

### 5.3 Solução (na infraestrutura existente, sem nova camada)

Novo `src/utils/httpError.ts`, ao lado de `httpUtils.ts` e `sanitizeErrorMessage.ts`:

| Função | Uso |
| --- | --- |
| `readApiError(response, fallback)` → `ApiError` | Lê `message` > `mensagem` > `erro` (nunca o título `error`), passa por `sanitizeErrorMessage`, e expõe `status`, `code`, `requestId`, `retryAfter` e `fromBackend`. Sem mensagem útil: `"<fallback> (HTTP <status>)"`. Usa `response.clone()`, então não consome o corpo. |
| `readErrorMessage(response, fallback)` | Só o texto (backend ou fallback exato), para as telas que já têm fallback próprio. Substitui as 5 funções duplicadas. |
| `isNetworkError`, `isTimeoutError` | `getErrorMessage` (já usado nas telas) passou a distinguir falha de conexão ("Não foi possível conectar ao servidor…") e timeout, em vez de exibir "Failed to fetch". |

Aplicado em: `userService`, `transactionService`, `productService`, `freightService`, `clientService`, `billetService`, `invoiceService`, `combinedScoreService`, `purchaseService`, `bankBalanceService`, `dashboardService`, `reportService`, `fiscalProductService`, `fiscalNoteXmlStorageService`, `cieloService` e os 5 que tinham função local. Cerca de **55 pontos** que descartavam a mensagem (38 de texto com status e 17 de texto fixo) passaram a usar `readApiError`.

### 5.4 Garantias mantidas

| Requisito | Situação |
| --- | --- |
| Não generalizar todo erro | Mensagem do backend é preservada; o fallback só entra sem mensagem útil. |
| Não esconder o status | `ApiError.status` e `(HTTP n)` no fallback. |
| Não descartar validação | `message` de 400 chega ao usuário (testado). |
| Rede ≠ sessão expirada | `getErrorMessage` e o `AuthContext` distinguem; falha de rede nunca causa logout (Etapa 0 preservada). |
| Sem logout em qualquer erro | Só 401 recusado pelo refresh redireciona (inalterado). |
| Sem repetição automática de escrita | Inalterado: só `GET` é repetido em falha de rede. |
| Sem regra de negócio no HTTP | `httpError.ts` só interpreta o corpo; nada decide fluxo. |

### 5.5 Ainda não migrado

Ainda há trechos com leitura própria do corpo (ex.: `authService` e `billetService`, que já usam `sanitizeErrorMessage`; `clientService`/`combinedScoreService` em criação e troca de cliente, que leem `message || error`; `bulkNotificationService`; `backupService`; `capturaNotaService.confirmar`). Funcionam, mas ainda duplicam a leitura. A unificação total (cliente HTTP único) pertence à etapa de camada HTTP (`FRONT-009`).

---

## 6. Autenticação e troca obrigatória de senha

### 6.1 Contrato real (lido no backend)

| Ponto | Comportamento |
| --- | --- |
| Quem recebe a flag | Só a conta criada no *bootstrap* (`InitialDataService`): `mustChangePassword = true`. Contas criadas por `POST /users/register` nascem `false`. |
| Como o frontend sabe | `AuthUserResponse.mustChangePassword` em `POST /auth` e `GET /auth/me` (e `POST /auth/refresh`). |
| Bloqueio | `SecurityFilter` autentica normalmente, mas responde **403** `{ error: "Troca de senha obrigatória", message: "Troque sua senha temporária antes de continuar.", code: "PASSWORD_CHANGE_REQUIRED" }` a qualquer rota exceto `GET /auth/me` e `PUT /users` (URI exata `/users`). Por isso `PUT /users/{id}` **também é bloqueado** e não serve para a troca. |
| Endpoint | `PUT /users` com `ChangeOwnPasswordRequest { username, password }`. Exige papel `MANAGER`. |
| Validação | `trim` e 8–20 caracteres (`UserService.normalizeAndValidatePassword`). O DTO diz 4–20, mas a regra do serviço prevalece; a mensagem de erro cita 8–20. |
| Efeito | `mustChangePassword = false`, `refreshTokenService.revokeAllForUser` e invalidação dos access tokens pela versão da credencial: **todas as sessões da conta caem**. A resposta é o `UserResponse`; **não há novo cookie**. |

### 6.2 Como era

`AuthUser` não tinha o campo; nenhuma tela chamava `PUT /users` (o método existente `userService.updateUser` não tinha chamadores); `PASSWORD_CHANGE_REQUIRED` não aparecia em `src`. A conta temporária entrava no shell e toda chamada falhava com 403 e mensagem genérica, sem caminho na UI para resolver.

### 6.3 Como ficou

```
login / reload ──► GET /auth/me ──► mustChangePassword = true
                                      │
              AuthGuard (shell) / app/page.tsx ──► router.replace("/trocar-senha")
                                      │
              /trocar-senha: valida 8–20 + confirmação ──► PUT /users { username, password }
                                      │
        sucesso ──► completePasswordChange() (descarta o estado local)
                ──► router.replace("/login?senhaAlterada=1") ──► "Entre com a nova senha"
        falha   ──► mostra a mensagem do backend; sessão e formulário continuam
```

| Item | Implementação |
| --- | --- |
| Tipo | `AuthUser.mustChangePassword: boolean` (`authService.ts`). |
| Estado | `AuthContext` expõe `mustChangePassword`, `username` e `completePasswordChange()`. A flag é recalculada a cada `/auth/me` (inclusive no *reload*), então atualizar a página **não** contorna a exigência. Indisponibilidade do backend mantém o último estado conhecido (Etapa 0). |
| Bloqueio de navegação | `AuthGuard` não renderiza nenhuma página do shell e redireciona para `/trocar-senha`; `app/page.tsx` faz o mesmo no pós-login. A tela fica **fora** do shell (sem menu). |
| Fallback no interceptor | 403 de URL da API com `code: PASSWORD_CHANGE_REQUIRED` dispara o evento `auth:password-change-required`; o `AuthContext` reconsulta `/auth/me`. Cobre o caso da flag aparecer com a aba já aberta. **Não** tenta refresh nem repete a requisição; a resposta original segue intacta. |
| Tela `/trocar-senha` | Campos "Nova senha" e "Confirmar" (`autocomplete=new-password`, máx. 20). Validação local espelha a regra do serviço (`utils/passwordRules.ts`). Botão desabilitado durante o envio (sem envio duplo). |
| Sessão após a troca | O estado local é descartado e o usuário volta ao `/login`, onde entra com a nova senha. O backend já derrubou os tokens; não é feito `POST /auth/logout` porque, com o token inválido, o filtro responderia 401 sem limpar cookies. Os cookies vencidos são substituídos no próximo login. |
| Senha em storage | **Nunca.** Vive só no estado do formulário; não vai a `localStorage`, `sessionStorage`, URL, cookie ou log (testado: `Storage.setItem` não é chamado e a URL do `PUT` não a contém). |
| Anti-loop | O efeito da tela ignora o estado depois do envio (`submitting`), para não sobrescrever o redirecionamento com um `/login` limpo; `AuthGuard` só redireciona quando há flag; `/trocar-senha` devolve a `/` quem não precisa dela. |

### 6.4 Demais estados de autenticação

| Estado | Comportamento (inalterado da Etapa 0, salvo o novo) |
| --- | --- |
| Autenticado | `/auth/me` devolve o usuário. |
| Não autenticado | 200 com `null` ou 401 sem refresh possível → `/login`. |
| Sessão indisponível | 5xx/429/rede: tentativas em 2 s, 5 s e 10 s; mantém o último estado; **nunca** desloga. |
| Sessão expirada | 401 → um refresh → **uma** repetição → senão `/login`. |
| Sem permissão | 403 comum: sem refresh e sem logout; mensagem do backend. |
| **Senha temporária pendente** | Novo: ver 6.3. |

### 6.5 Limitações conhecidas (dependem do backend)

- `PUT /users` **não confere** se `username` é o do usuário autenticado (o DTO se chama "ChangeOwnPassword", mas a rota troca a senha de qualquer usuário informado, para qualquer `MANAGER`). O frontend envia sempre o próprio `username`.
- A rota exige `MANAGER`. Uma conta `EMPLOYEE` com `mustChangePassword = true` não conseguiria trocar (403). Hoje só o administrador do *bootstrap* recebe a flag, então não ocorre; a tela mostra "Você não tem permissão para trocar esta senha. Procure um gestor." se acontecer.
- Não é possível provar ponta a ponta contra o backend real neste ambiente: o fluxo foi validado por testes com `fetch` simulado, a partir do contrato lido no código.

---

## 7. Server Actions e chamadas intermediárias

| Ação | Antes | Depois |
| --- | --- | --- |
| `getPlacesAutocomplete` | Sem checagem de sessão; usa a chave paga do Google. Retorno ora objeto, ora array. | Exige sessão válida; entrada limitada a 200 caracteres e codificada; sempre `PlacePrediction[]`. |
| `getPlaceDetails` | Sem sessão; `place_id` interpolado **sem codificação** (um valor com `&fields=` mudava a consulta cobrada). | Exige sessão; `place_id` só aceito se casar `[A-Za-z0-9_-]{1,300}`; codificado na URL. |
| `getRoute` | Sem sessão; coordenadas sem validação. | Exige sessão; coordenadas precisam ser números finitos. |

**Como a sessão é verificada** (`src/server/session.ts`): lê o cookie `auth_token` do chamador e consulta `GET {BACKEND_URL}/auth/me` no servidor, com timeout de 5 s. Falha **fechada**: sem cookie, sem `BACKEND_URL`, resposta não-OK, corpo inválido, timeout, **ou `mustChangePassword = true`** resultam em "sem sessão". Aceita `MANAGER` e `EMPLOYEE` (a tela de frete é usada pelos dois; `POST /distance` não restringe papel no backend). O papel `DEVICE_CAPTURE` (celular pareado) não é aceito.

**Revisão de outras chamadas:** não há chamadas duplicadas para o mesmo endpoint nos serviços. As operações de escrita são todas autorizadas **no backend** (`@PreAuthorize` ou regra central); nenhuma depende só de esconder a tela. `getAccountingRecipients` devolve lista vazia em qualquer falha (erro silencioso deliberado para preencher um campo); mantido, registrado na seção 10.

**Fora do escopo:** `FRONT-001` (versão do Next.js, que inclui um advisory de DoS em Server Actions) continua aberto.

---

## 8. Testes

| Arquivo | Testes | O que prova |
| --- | ---: | --- |
| `utils/httpError.test.ts` | 27 | Leitura de erro para 400/401/403/404/409/422/500; campos `message`/`mensagem`/`erro`; título `error` ignorado; corpo vazio, não-JSON, HTML, stack trace; `PASSWORD_CHANGE_REQUIRED`; `retryAfter`; corpo não consumido; falha de rede e timeout em `getErrorMessage`. |
| `services/userService.test.ts` | 11 | `PUT /users` com exatamente `{username, password}`; não usa `PUT /users/{id}`; 400/403/404/500/rede; criar e excluir usuário preservam a mensagem do backend; 204 sem corpo. |
| `utils/fetchInterceptor.test.ts` (+5) | 35 | 403 `PASSWORD_CHANGE_REQUIRED` avisa a UI **sem** refresh e com a resposta legível; 403 comum, vazio e não-JSON não avisam; URL fora da API ignorada; escrita não é repetida. |
| `contexts/AuthContext.test.tsx` (+7) | 26 | Flag e `username` do `/auth/me`; login de conta temporária; evento do interceptor reconsulta e liga a flag; `completePasswordChange`; indisponibilidade mantém a flag; desmontagem remove o *listener*. |
| `components/auth/AuthGuard.test.tsx` | 4 | Sessão normal mostra a página; senha temporária **não** mostra e redireciona; recarregar não contorna; sem sessão vai ao login. |
| `app/trocar-senha/page.test.tsx` | 14 | Acesso à tela; validação local (4 casos, sem ir ao servidor); sucesso (corpo do `PUT`, `trim`, redirecionamento sem sobrescrita, senha fora de storage/URL); 400, 403, rede; sem envio duplo. |
| `actions/actions.test.ts` | 19 | Sem sessão não há chamada ao Google/OSRM; formato de retorno; `place_id` malicioso (6 casos); codificação; coordenadas inválidas. |
| `server/session.test.ts` | 14 | Cookie repassado ao `/auth/me`; falha fechada (9 casos); flag de senha pendente; filtro de papéis; papel de dispositivo recusado. |
| `services/transactionService.test.ts` | 5 | Corpo sem `bank`; mensagem de validação do backend; 403/404; 500 sem corpo; rede. |
| `services/combinedScoreService.test.ts` | 4 | Paginação com `yourNumber`; `DELETE`; 409 com mensagem do backend. |
| `components/modules/combined-scores/CombinedScoreCard.test.tsx` | 2 | Título usa `yourNumber`; `null` cai no id. |
| `test/contracts.test.ts` | 7 | **Guarda de deriva:** toda chamada dos serviços precisa existir (verbo + caminho) nos controllers. Verificado por mutação: uma chamada a `/acesso` e um verbo errado em `/billet/cancel/1` fazem o teste falhar. |

**Total: 136 (Etapa 0) → 255.** Os testes da Etapa 0 foram **apenas acrescidos** (`git diff --numstat`: +99/0 e +120/0 nos dois arquivos que receberam novos casos; os demais intactos). Foram feitas **mutações** (remover a checagem de sessão das ações, remover o redirecionamento do guard, remover o status do fallback) e os testes falharam, como esperado.

**Cenários mínimos do pedido:**

| Cenário | Onde |
| --- | --- |
| 400, 401, 403, 404, 409, 422, 500 | `httpError.test.ts` |
| Falha de rede e timeout | `httpError.test.ts`, `userService`, `transactionService`, tela de senha |
| Login normal, sessão expirada, refresh ok/indisponível | Etapa 0 (preservados) |
| Usuário obrigado a trocar senha | `AuthContext`, `AuthGuard`, `fetchInterceptor` |
| Troca bem-sucedida / rejeitada / sem autorização | `trocar-senha/page.test.tsx` |
| Resposta vazia, campos nulos | `httpError`, `userService` (204), `combinedScoreService` (`yourNumber` nulo) |

**Limitação dos testes:** simulam o backend; não substituem uma validação ponta a ponta. O timeout é testado como tipo de erro (`TimeoutError`), não como mecanismo de cancelamento nos serviços (que ainda não usam `AbortSignal`, `FRONT-022`).

---

## 9. Situação dos achados do diagnóstico

| ID | Situação após a Etapa 2 |
| --- | --- |
| FRONT-002 (troca de senha) | **Resolvido no frontend**, validado por testes. Falta confirmação ponta a ponta com o backend real (seção 6.5). |
| FRONT-003 (Server Actions) | **Resolvido quanto a sessão e a `place_id`.** O limite de abuso por usuário autenticado (rate limit) e a restrição da chave no Google Cloud **não** foram tratados. |
| FRONT-017 (código morto/rotas inexistentes) | **Parcialmente resolvido:** as rotas inexistentes saíram. Permanecem outros métodos sem chamador, não conferidos um a um. |
| FRONT-024 (Server Actions) | **Parcial:** retorno unificado e `cache()` removido; o servidor OSRM público segue como está (decisão de negócio/infra). |
| FRONT-009 (camada HTTP) | **Parcial:** `httpError.ts` e ~55 pontos migrados; cliente HTTP único **não** foi criado (etapa própria). |
| FRONT-028 a FRONT-032 | Novos, **resolvidos** (FRONT-030 parcial). |

---

## 10. Pendências

### Dependem do backend
- `TransactionResponse` deveria trazer `codHistory`, `batch` e `sourceAgency`; sem eles a edição de lançamento sobrescreve os valores reais por `"001"`.
- `TransactionRequest.document` é `@NotBlank`, mas a UI trata como opcional; lançamentos sem documento não podem ser editados.
- `PUT /users` não valida que `username` seja o do autenticado, e o DTO diz 4–20 caracteres enquanto o serviço aplica 8–20.
- `GET /billet/generate/{id}` **emite** boleto por `GET` (não idempotente). O frontend acompanha; mudar para `POST` exige alteração coordenada.
- O corpo de erro ainda carrega campos legados (`erro`, `mensagem`); o frontend os lê para compatibilidade.
- Papel da conta com senha temporária (`EMPLOYEE`) não conseguiria trocar a senha (rota só para `MANAGER`).

### Dependem de decisão de negócio
- Rótulo "Documento (opcional)" × exigência do backend.
- Editar o banco de um lançamento (hoje impossível; o campo ficou somente leitura).
- `getAccountingRecipients` silenciar erros: manter ou avisar o usuário?

### Não resolvidos nesta etapa (outras etapas)
- `FRONT-001` (atualização do Next.js), `FRONT-007` (datas), `FRONT-009` completo, `FRONT-022` (timeout/cancelamento nos serviços), `FRONT-021`, `FRONT-023`.
- Validação do layout do modal da Etapa 0 em navegador.

### Validação não realizada
- Execução contra um backend real (login com conta temporária, troca de senha, retorno ao login).
- Execução da CI no GitHub para estas alterações.

---

## 11. Arquivos alterados

**Novos:** `src/utils/httpError.ts`, `src/utils/passwordRules.ts`, `src/server/session.ts`, `src/app/trocar-senha/{page.tsx,layout.tsx}`, e os testes listados na seção 8.

**Removidos (código morto com rotas inexistentes):** `ClientProductsTable.tsx`, `useGroupedProducts.ts`, `groupedProductsService.ts`, `groupedType.ts`.

**Alterados (principais):** `authService.ts`, `AuthContext.tsx`, `fetchInterceptor.ts`, `AuthGuard.tsx`, `app/page.tsx`, `app/login/page.tsx`, `userService.ts`, `userAdminService.ts`, `transactionService.ts`, `TransactionEditModal.tsx`, `placesActions.ts`, `routeActions.ts`, `types/errorType.ts`, `types/combinedScoreType.ts`, `types/clientType.ts`, componentes de agrupamento, e os serviços migrados para `readApiError`.

Nenhuma alteração no backend, em `package.json`, no lockfile ou em workflows. Nenhum commit, push, merge, PR ou deploy.
