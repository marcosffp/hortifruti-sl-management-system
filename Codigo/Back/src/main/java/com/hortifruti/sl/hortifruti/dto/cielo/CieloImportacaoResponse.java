package com.hortifruti.sl.hortifruti.dto.cielo;

import java.time.LocalDate;
import java.util.List;

/** Resumo de um envio bem-sucedido. */
public record CieloImportacaoResponse(
    String mensagem,
    int arquivos,
    long vendasAprovadas,
    long vendasRecusadas,
    LocalDate periodoInicio,
    LocalDate periodoFim,
    List<Aviso> avisos) {

  public record Aviso(String codigo, String mensagem) {}
}
