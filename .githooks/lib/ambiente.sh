# Funções compartilhadas pelo hook `pre-commit` e por `scripts/instalar-hooks.sh`.
# Compatível com bash 3.2 (macOS) e com o Git Bash do Windows. Não executa nada ao ser carregado.

# Versão do JDK exigida pelo projeto (pom.xml: java.version e maven-enforcer; Dockerfile; CI).
JDK_EXIGIDO=25
# Major do Node usado pelo front (Codigo/Front/.nvmrc é a fonte; o CI lê esse arquivo).
node_exigido() { tr -d "[:space:]" <"${1:-.}/Codigo/Front/.nvmrc"; }

# Major de um JDK a partir do diretório (JAVA_HOME). Vazio se não for um JDK executável.
java_major_de() {
  [ -x "$1/bin/java" ] || return 0
  "$1/bin/java" -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+).*/\1/'
}

# Procura um JDK $JDK_EXIGIDO e deixa o resultado em $JDK_HOME_ACHADO (vazio se não achar). Ordem: JAVA_HOME,
# diretórios conhecidos e, por último, o `java` do PATH. `HOOK_JDK_DIRS` (lista separada por ':') SUBSTITUI os
# diretórios conhecidos, para instalações em lugares fora do padrão.
achar_jdk() {
  JDK_HOME_ACHADO=""
  local candidatos=() h d IFS_ORIG="$IFS"
  candidatos+=("${JAVA_HOME:-}")
  if [ -n "${HOOK_JDK_DIRS:-}" ]; then
    IFS=':'
    # shellcheck disable=SC2206
    for d in $HOOK_JDK_DIRS; do candidatos+=("$d"); done
    IFS="$IFS_ORIG"
  else
    if [ -x /usr/libexec/java_home ]; then candidatos+=("$(/usr/libexec/java_home -v "$JDK_EXIGIDO" 2>/dev/null || true)"); fi
    for d in /opt/homebrew/opt/openjdk@"$JDK_EXIGIDO"/libexec/openjdk.jdk/Contents/Home \
      /usr/local/opt/openjdk@"$JDK_EXIGIDO"/libexec/openjdk.jdk/Contents/Home \
      /usr/lib/jvm/temurin-"$JDK_EXIGIDO"-jdk-* /usr/lib/jvm/java-"$JDK_EXIGIDO"-openjdk-* \
      "/c/Program Files/Eclipse Adoptium/jdk-$JDK_EXIGIDO"* "/c/Program Files/Java/jdk-$JDK_EXIGIDO"* \
      "$HOME"/.sdkman/candidates/java/"$JDK_EXIGIDO".* "$HOME"/.jdks/*-"$JDK_EXIGIDO".* ; do
      candidatos+=("$d")
    done
    if command -v java >/dev/null 2>&1; then
      candidatos+=("$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java\.home = //p' | head -1)")
    fi
  fi
  for h in "${candidatos[@]}"; do
    [ -n "$h" ] || continue
    if [ "$(java_major_de "$h")" = "$JDK_EXIGIDO" ]; then JDK_HOME_ACHADO="$h"; return 0; fi
  done
  return 1
}

mensagem_sem_jdk() {
  cat >&2 <<MSG
ERRO: JDK $JDK_EXIGIDO não encontrado. A verificação do backend NÃO foi executada e o commit foi bloqueado.
      Instale o JDK $JDK_EXIGIDO (Temurin) e aponte JAVA_HOME para ele:
        macOS:   brew install openjdk@$JDK_EXIGIDO && export JAVA_HOME="\$(/usr/libexec/java_home -v $JDK_EXIGIDO)"
        Linux:   instale temurin-$JDK_EXIGIDO-jdk e exporte JAVA_HOME
        Windows: instale o Temurin $JDK_EXIGIDO e defina JAVA_HOME
      JDKs fora do padrão: HOOK_JDK_DIRS=/caminho/do/jdk25 git commit ...   (CONTRIBUTING.md, "Ambiente de desenvolvimento")
      Em emergência, e sabendo que o CI vai rodar tudo: git commit --no-verify
MSG
}
