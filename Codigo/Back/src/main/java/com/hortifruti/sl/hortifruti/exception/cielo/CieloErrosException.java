package com.hortifruti.sl.hortifruti.exception.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import java.util.List;
import lombok.Getter;

/** Erros bloqueantes (4.1): nada foi alterado. Tratada em CieloRecebimentoController (422). */
@Getter
public class CieloErrosException extends RuntimeException {

  private final transient List<CieloErro> erros;

  public CieloErrosException(List<CieloErro> erros) {
    super("Não foi possível atualizar. Nada foi alterado.");
    this.erros = List.copyOf(erros);
  }
}
