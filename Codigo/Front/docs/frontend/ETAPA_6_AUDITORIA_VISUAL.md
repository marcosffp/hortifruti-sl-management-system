# Etapa 6 — Auditoria e evolução visual, UX e responsividade

Base: branch `marcosffp/etapa-6-auditoria`, HEAD `ebd7d0f2` (árvore limpa; as Etapas 5/5.1/5.2 já estavam mergeadas no PR #507, não havia alterações locais pendentes). Sem commit/push/PR/deploy.

Método: build de produção (o `next dev` não hidrata sob a CSP) + backend simulado, Chrome real via Playwright, 24 rotas × 6 larguras (360, 390, 768, 1024, 1280, 1440) e axe-core (ferramenta externa, não é dependência do projeto). Screenshots em `etapa-6-evidencias/` (antes/depois).

## Diagnóstico → situação

| Tela/componente | Problema | Prio | Situação |
|---|---|---|---|
| Header + botões/links verdes | Contraste 2,6–3,2:1 (AA exige 4,5) em 22 rotas | P1 | Corrigido (`--primary` #1b7d45; `text-green-600`→700; `text-gray-400`→500; `bg-blue-500`→600) |
| Modais "excluir cliente"/"excluir usuário" | `bg-opacity-50` (removido no Tailwind v4): fundo preto sólido | P1 | Corrigido; fundos dos 29 modais padronizados em preto/50 |
| Header no celular | Empilhava em 2 linhas (120 px de 844) | P1 | Linha única (68 px), menu à esquerda |
| Recomendações (≤768 px) | Conteúdo 87–239 px além da tela | P1 | Corrigido (wrap); ganhou `<h1>` |
| Lançamentos 360 px | Paginação 2 px além da tela | P2 | Corrigido |
| Cobranças | Abas cortadas no celular, sem semântica | P1 | Componente `Tabs` (ARIA + setas/Home/End, rolagem) |
| Modais (29) | Sem `role=dialog`, nome, foco, Esc, Tab preso | P1 | `utils/dialogBehavior` central + testes |
| Shell | `<main>` aninhado em 17 telas; público sem `<main>` | P2 | 1 `<main>` por tela; link "Pular para o conteúdo" |
| Sidebar | Hover ilegível, sem `aria-current`, sem auto-abrir grupo, focável fechada no celular | P2 | Corrigido |
| Títulos/espaçamento | h1 em 5 tamanhos/cores; padding p-4…p-8 por tela | P2 | `.page-title` / `.page-container` |
| Foco/movimento | 116 `outline-none`, 0 `focus-visible`, 0 reduced-motion | P1 | Anel global + `prefers-reduced-motion` |
| Fonte do corpo | "Inter" nunca carregada | P3 | Usa Geist (já self-hosted) |
| Clientes (linha) | `role=button` com botões dentro; botões sem nome | P2 | Nome vira botão; ações com nome do cliente |
| Voltar (5 telas), selects de Lançamentos | Sem nome acessível | P1 | `BackLink`; `aria-label` |
| Texto do módulo Acesso | Subtítulo copiado de Lançamentos | P3 | Corrigido |

## Validações
tsc OK · Biome OK · Vitest 55 arquivos / 887 testes (880 + 7 novos) · Playwright 64 (era 43; +21 de interface em 6 larguras, modais, abas, teclado, movimento reduzido) · `next build` OK · `git diff --check` OK. axe: 0 violações em 24 rotas, exceto as pendências abaixo.

## Pendências (situação original → ver "Fechamento" abaixo)
Todas as pendências listadas na primeira rodada foram tratadas no fechamento; o que ficou está em "Limitações residuais".

## Fechamento (segunda rodada)

Método: mesmo build de produção + backend simulado, Chrome real (Playwright `channel: chrome`), fixtures locais via `page.route` sobre `/api/**` (hosts externos abortados; nada de produção). Novo `e2e/dados-populados.spec.ts` (45 testes): Cobranças (3 abas), Compras (arquivos/agrupados com paginação), Notificações, Frete (+ modais Favoritos e Configurações), Dashboard com gráficos, e estados vazio/erro, em 360/390/768/1024/1280/1440 px; mede overflow da página e conteúdo que vaza de contêiner sem rolagem; axe-core (wcag2a/aa + best-practice) em 390 px e nos modais a 360 px, ligado por `AXE_CORE_PATH` (ferramenta externa, fora do projeto).

| Item | Achado | Correção | Evidência |
|---|---|---|---|
| Tabelas de Cobranças | Em 768–1024 px a coluna Cliente era espremida (nome longo em ~10 linhas) e Valor cortado | `min-w-[56rem]` na tabela (a rolagem horizontal interna foi mantida) e `min-w-[14rem]` na coluna Cliente | `fechamento-diagnostico/boletos-abertos__768.png` × `fechamento-depois/boletos-abertos__1024.png` |
| Gráficos do Dashboard | 5 `<canvas>` sem nome (axe `role-img-alt`); 2 listas roláveis sem foco por teclado (`scrollable-region-focusable`); pizza com 14 categorias cortava a legenda (Chart.js limita a legenda a 50% da altura) | `aria-label` em cada gráfico; listas viram `<section aria-label tabIndex=0>`; altura da pizza cresce com >6 categorias. Cálculos/dados intocados | `dashboard-dados__*.png`, axe 0 violações |
| Abas | Compras e modais Favoritos, Configurações de Frete e Nota+Boleto usavam botões soltos (sem ARIA/teclado) | `Tabs` ganhou `variant` (`folder`/`underline`/`pill`), `disabled` e `shortLabel`; as 4 telas migradas. `aria-controls` só na aba ativa (painéis montados sob demanda) | `Tabs.test.tsx`, e2e de abas (setas/Home/End) |
| Atalho "Dashboard" duplicado | Não reproduz: o menu não contém Dashboard; o atalho existe uma vez | Teste de regressão (hrefs únicos no grid) | e2e "atalhos do celular" |
| Fonte/CSP | `@import` do Poppins no Google Fonts; a CSP precisava liberar `fonts.googleapis.com`/`fonts.gstatic.com` | Poppins via `next/font/google` (self-hosted no build, mesma estratégia do Geist); `@import` removido; CSP agora `style-src-elem 'self'` e `font-src 'self'` (sem `unsafe-inline`, sem dependência nova). Identidade visual preservada (mesma família/pesos) | `securityHeaders.test.ts` (+1), `seguranca.spec.ts` verde |
| `<Link><Button/></Link>` | HTML inválido (botão dentro de link) e 2 paradas de Tab por ação (6 ocorrências: Novo Cliente, Adicionar Cliente, Novo Usuário, 2×Cancelar, Cancelar do ClientForm) | `ButtonLink` (um `<a>` com as classes do `Button`, via `buttonClasses` compartilhado; `disabled` → `aria-disabled`, fora do Tab, não navega) | `ButtonLink.test.tsx` |
| Botões de fechar de modais | 17 botões só-ícone (X) sem nome acessível (axe `button-name`) | `aria-label="Fechar"` (e "Limpar endereço" no autocomplete) | axe nos modais, 0 violações |

Botões crus (`<button>`, ~280): auditados por busca e não substituídos em massa. Nenhum `role="button"` em contêiner com filhos interativos, nenhum `onClick` em `div/span/tr/td/li`, todos com `type` (Biome `useButtonType`), `outline-none` sempre acompanhado de foco visível. Mantidos por serem semanticamente corretos; o visual diverso (ícones, linhas de tabela, abas) é intencional.

### Validações finais (Node 22.24 / npm 10.9)
`npm ci` OK · `tsc --noEmit` OK · Biome OK (341 arquivos) · Vitest 57 arquivos / 894 testes (887 + 7 novos) · Playwright 109/109 (64 anteriores + 45 novos) · `npm run build` OK · `git diff --check` OK.
Screenshots: `etapa-6-evidencias/fechamento-diagnostico/` (antes das correções do fechamento) e `fechamento-depois/` (depois). As da primeira rodada foram preservadas.

### Limitações residuais
- Notificações: a tela é majoritariamente formulário; "populada" = lista de 40 clientes com nomes/e-mails longos. Resultados de envio já são cobertos por `operacoes.spec.ts`.
- axe-core nos estados populados roda a 390 px (modais a 360 px); as 24 rotas × 6 larguras vazias seguem da primeira rodada (as rotas, sem alteração de estrutura, só ganharam mudanças pontuais acima).
- Contraste/foco/movimento reduzido: cobertos pelo axe (color-contrast) e por `interface.spec.ts`; não houve inspeção manual adicional além das capturas.
- Pizza com >14 categorias: a altura cresce linearmente; o domínio real tem ~7 categorias.
- `PW_REUSE=1` foi adicionado ao `playwright.config.ts` só para iterar localmente (no CI o comportamento é o mesmo de antes: sempre sobe do zero).
