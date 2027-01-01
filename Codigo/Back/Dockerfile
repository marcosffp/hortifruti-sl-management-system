# Etapa 1: Build da aplicação
# O Maven NÃO vem da imagem: é o do Maven Wrapper (`.mvn/wrapper`), o mesmo do desenvolvimento local e do CI
# (uma só versão a manter). Só o JDK (Temurin 25) vem da imagem.
#
# Imagens base: Ubuntu 24.04 (noble), tag LEGÍVEL + DIGEST do manifest list (multi-arquitetura). O digest torna o
# build reprodutível (a tag sozinha muda sem aviso); o Dependabot (ecossistema `docker`) propõe a atualização dele.
# A tag antes do `@` é só documentação: quem manda é o digest.
FROM eclipse-temurin:25-jdk-noble@sha256:4b8048a40721206a8880e8cd3a6a699fb3d94be4afb5c8ff587bbd8b303149a1 AS builder

WORKDIR /app


# Copia primeiro o Wrapper e o pom.xml para aproveitar o cache de camadas do Docker
COPY mvnw ./
COPY .mvn .mvn
COPY pom.xml ./

# Download do Maven (verificado por SHA-256 no Wrapper) e das dependências
RUN ./mvnw dependency:go-offline -B

# Copia o código fonte
COPY src ./src

# lombok.config precisa estar presente durante o build (mvn package) para que
# lombok.copyableAnnotations funcione — sem ele, @Qualifier em campos usados com
# @RequiredArgsConstructor e descartado silenciosamente no construtor gerado, e o
# Spring cai no fallback de autowiring por nome (bug real: ver diagnostico-mtls.md)
COPY lombok.config ./

# Build da aplicação
RUN ./mvnw clean package -DskipTests

# Etapa 2: Imagem final
FROM eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb

# Usuário não-root. A imagem noble já traz o usuário/grupo `ubuntu` com uid/gid 1000, o que faria o `addgroup`
# abaixo falhar; ele é removido (nada na aplicação depende dele) para manter o uid 1000 de `appuser`
# (o mesmo dono dos volumes já existentes).
# `apt-get install --only-upgrade login passwd`: a base noble fixada ainda traz `login`/`passwd` 4.13+dfsg1-4ubuntu3.2
# (CVE-2026-150246, HIGH, com correção publicada em 3.4 pelo noble-security). Só esses dois pacotes são atualizados;
# quando a base já os trouxer corrigidos, o comando vira no-op e pode ser removido.
RUN userdel --remove ubuntu && \
    addgroup --system --gid 1000 appuser && \
    adduser --system --uid 1000 --gid 1000 appuser && \
    apt-get update && \
    apt-get install -y --no-install-recommends --only-upgrade login passwd && \
    rm -rf /var/lib/apt/lists/*

WORKDIR /app

# Copia o JAR
COPY --from=builder --chown=appuser:appuser /app/target/*.jar app.jar

# Cria diretórios temporários
RUN mkdir -p /app/temp/cert/bb_upload /app/temp/google /app/temp/notifications && \
    chown -R appuser:appuser /app/temp && \
    chmod -R 755 /app/temp

# Variáveis de ambiente para Railway
# Para depurar handshake mTLS (Sicoob/BB) de novo no futuro, descomente as duas linhas abaixo
# na declaração de JAVA_OPTS — é bem verboso, então mantenha comentado fora de uma janela de
# diagnóstico:
#   -Djavax.net.debug=ssl,handshake \
#   -Djava.security.debug=certpath
# (`-XX:+UseContainerSupport` já é o padrão e foi removida; `-XX:+UseG1GC` NÃO é redundante: em contêiner com
# menos de 2 CPUs ou ~1,8 GB a JVM escolheria o SerialGC.)
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 \
-XX:+UseG1GC"

ENV SPRING_PROFILES_ACTIVE="prod"
ENV PORT=8080

# Expõe porta (Railway usa variável PORT)
EXPOSE 8080

USER appuser

# Comando de inicialização compatível com Railway. `exec` substitui o `sh` pelo `java`: o Java vira o PID 1 e recebe
# o SIGTERM do `docker stop`/da Railway (com o `sh` como PID 1 o sinal não chegava à JVM).
CMD ["sh", "-c", "exec java $JAVA_OPTS -Dserver.port=$PORT -jar app.jar"]
