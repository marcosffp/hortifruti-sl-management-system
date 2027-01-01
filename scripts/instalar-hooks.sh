#!/usr/bin/env bash
# Instalador ÚNICO dos Git hooks do projeto. Rode a partir de qualquer pasta do clone:
#
#     bash scripts/instalar-hooks.sh            # instala (idempotente: pode rodar de novo)
#     bash scripts/instalar-hooks.sh --forcar   # assume o controle mesmo se já houver outro hooksPath/hooks próprios
#
# O que faz: aponta `core.hooksPath` DESTE clone para `.githooks` (caminho relativo: vale também em git worktrees),
# garante a permissão de execução e mostra o que o ambiente tem e o que falta. Não apaga nem sobrescreve hooks
# próprios: se houver, para e explica. Funciona no macOS, no Linux e no Windows (Git Bash, que acompanha o Git).
set -euo pipefail

FORCAR=0
case "${1:-}" in
  "") ;;
  --forcar) FORCAR=1 ;;
  -h | --help) sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
  *) echo "uso: bash scripts/instalar-hooks.sh [--forcar]" >&2; exit 2 ;;
esac

erro() { echo "ERRO: $*" >&2; exit 1; }
command -v git >/dev/null 2>&1 || erro "git não encontrado no PATH."
ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || erro "execute dentro de um clone do repositório (git rev-parse falhou)."
cd "$ROOT"
[ -f .githooks/pre-commit ] || erro ".githooks/pre-commit não existe neste clone (branch antiga?)."
# shellcheck source=../.githooks/lib/ambiente.sh
. .githooks/lib/ambiente.sh

# 1. Sintaxe dos hooks (um hook quebrado instalado bloquearia todo commit)
for f in .githooks/pre-commit .githooks/lib/ambiente.sh; do
  bash -n "$f" || erro "erro de sintaxe em $f."
done

# 2. Hooks próprios do desenvolvedor / outro hooksPath: nunca sobrescrever sem decisão explícita
ATUAL="$(git config --local --get core.hooksPath || true)"
GLOBAL="$(git config --global --get core.hooksPath || true)"
if [ -n "$ATUAL" ] && [ "$ATUAL" != ".githooks" ] && [ "$FORCAR" -eq 0 ]; then
  erro "core.hooksPath deste clone já aponta para '$ATUAL' (outra ferramenta de hooks?). Nada foi alterado.
       Para trocar por .githooks: bash scripts/instalar-hooks.sh --forcar   (restaurar depois: git config core.hooksPath '$ATUAL')"
fi
# Pasta PADRÃO de hooks do Git (no diretório comum: vale também em worktrees), e não a efetiva (que já é .githooks após instalar)
PADRAO="$(cd "$(git rev-parse --git-common-dir)" && pwd)/hooks"
PROPRIOS=""
if [ -d "$PADRAO" ]; then
  for h in "$PADRAO"/*; do
    [ -f "$h" ] || continue
    case "$h" in *.sample) continue ;; esac
    PROPRIOS="$PROPRIOS $(basename "$h")"
  done
fi
if [ -n "$PROPRIOS" ] && [ "$ATUAL" != ".githooks" ] && [ "$FORCAR" -eq 0 ]; then
  erro "há hooks próprios em $PADRAO:$PROPRIOS. Com core.hooksPath=.githooks eles DEIXAM de rodar (não foram apagados). Nada foi alterado.
       Se aceita isso: bash scripts/instalar-hooks.sh --forcar   (desfazer: git config --unset core.hooksPath)"
fi

# 3. Instala
git config --local core.hooksPath .githooks || erro "git config falhou."
[ "$(git config --local --get core.hooksPath)" = ".githooks" ] || erro "core.hooksPath não ficou em .githooks."
chmod +x .githooks/pre-commit 2>/dev/null || true
if [ "$(git config --get core.fileMode || echo true)" != "false" ] && [ ! -x .githooks/pre-commit ]; then
  erro "não foi possível dar permissão de execução a .githooks/pre-commit."
fi
if [ "$ATUAL" = ".githooks" ]; then echo "[ok] hooks já estavam instalados (core.hooksPath=.githooks); nada a mudar."; else echo "[ok] core.hooksPath=.githooks configurado neste clone."; fi
[ -z "$GLOBAL" ] || echo "[aviso] há core.hooksPath GLOBAL ($GLOBAL); o configurado neste clone tem precedência."
[ -z "$PROPRIOS" ] || echo "[aviso] hooks próprios em $PADRAO ficaram inativos:$PROPRIOS"

# 4. Diagnóstico do ambiente: o que o hook vai exigir
FALTA=0
if achar_jdk; then echo "[ok] JDK $JDK_EXIGIDO: $JDK_HOME_ACHADO"; else echo "[FALTA] JDK $JDK_EXIGIDO (o hook BLOQUEIA commits com Java/pom/configuração do back sem ele)"; FALTA=1; fi
if command -v node >/dev/null 2>&1; then
  NM="$(node -p 'process.versions.node.split(".")[0]')"; NA="$(node_exigido)"
  if [ "$NM" = "$NA" ]; then echo "[ok] Node $(node -v) (referência: $NA)"; else echo "[aviso] Node $(node -v); a referência do projeto e do CI é o Node $NA (.nvmrc)"; [ "$NM" -ge "$NA" ] || FALTA=1; fi
else echo "[FALTA] Node $(node_exigido) (o hook BLOQUEIA commits do front sem ele)"; FALTA=1; fi
[ -d Codigo/Front/node_modules ] && echo "[ok] Codigo/Front/node_modules presente" || { echo "[FALTA] dependências do front: cd Codigo/Front && npm ci"; FALTA=1; }
if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then echo "[ok] Docker em execução (testes com MySQL/Testcontainers)"; else echo "[aviso] Docker não está em execução: os testes *MysqlIntegration* (CI) não rodam localmente"; fi
echo
if [ "$FALTA" -eq 0 ]; then echo "Pronto: hooks instalados e ambiente completo."; else echo "Hooks instalados, mas faltam itens acima. Veja CONTRIBUTING.md, seção 'Ambiente de desenvolvimento'."; fi
