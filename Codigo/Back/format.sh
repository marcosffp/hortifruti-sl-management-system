#!/bin/bash
echo "Formatando o código usando o Google Java Style..."
# O repositório não tem mvnw: usa o `mvn` do sistema (como o format.bat e o CI).
# Spotless (google-java-format 1.28) exige JDK 25; no JDK 27 ele quebra.
if [ -x ./mvnw ]; then ./mvnw spotless:apply; else mvn spotless:apply; fi
if [ $? -eq 0 ]; then
    echo "Código formatado com sucesso!"
else
    echo "Ocorreu um erro ao formatar o código."
fi