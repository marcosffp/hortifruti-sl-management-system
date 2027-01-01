# Changelog

As notas de cada release ficam na página de **Releases** do GitHub: o `release.yml` gera a lista de PRs integrados na `prod`
desde a baseline anterior e a proveniência (commit, execução, SHA-256 do JAR). Este arquivo só guarda as baselines **anteriores**
à política atual. Fluxo e regras: [`Documentacao/gcs.md`](Documentacao/gcs.md).

## Baselines anteriores

Marcos de sprint, publicados na ferramenta de Releases do GitHub antes desta política. As tags `v0.0.1`, `v0.0.2`,
`v0.0.2-r` e `v1.0.0` apontam para um histórico órfão (sem ancestral comum com a `prod`); o conteúdo de cada uma tem
um commit equivalente no histórico atual (mesma árvore), na tabela abaixo.
O primeiro release desta política lista os PRs integrados desde `v1.0.0`.

| Tag | Commit equivalente no histórico atual |
|---|---|
| `v1.0.0` (Sprint 4, homologação) | `2a789744` |
| `v0.0.2-r` (Sprint 2, revisada) | `5117ca72` |
| `v0.0.2` (Sprint 2) | `66bb2f70` |
| `v0.0.1` (Sprint 1) | `02dcdbc2` |
