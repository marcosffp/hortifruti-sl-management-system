#!/bin/bash
echo "Formatando o código usando o Google Java Style..."
# Spotless (google-java-format 1.28) exige JDK 25; no JDK 27 ele quebra.
cd "$(dirname "$0")/.." || exit 1
./mvnw spotless:apply
if [ $? -eq 0 ]; then
    echo "Código formatado com sucesso!"
else
    echo "Ocorreu um erro ao formatar o código."
fi