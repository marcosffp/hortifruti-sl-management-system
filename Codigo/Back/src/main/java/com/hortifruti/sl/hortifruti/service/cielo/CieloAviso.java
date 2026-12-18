package com.hortifruti.sl.hortifruti.service.cielo;

/** Aviso (A01..A04, seção 4.2): não bloqueia; aparece no resultado do envio e na tela. */
public record CieloAviso(String codigo, String mensagem) {}
