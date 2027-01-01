package com.hortifruti.sl.hortifruti.dto.cielo;

/** Erro bloqueante (E01..E10, seção 4.1) — impede qualquer alteração nos dados. */
public record CieloErro(String codigo, String mensagem) {}
