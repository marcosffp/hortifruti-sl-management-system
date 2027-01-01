package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Resultado da leitura de um arquivo. {@code periodoInicio/Fim} vêm do cabeçalho do relatório (não
 * da menor/maior data das linhas, pois há dias sem venda).
 *
 * @param horaFimFiltro fim do filtro de horário (só tipo hoje, quando o usuário filtrou)
 * @param linhas vendas já interpretadas (vazio quando há {@code erros})
 */
public record CieloArquivoLido(
    String nome,
    CieloArquivoTipo tipo,
    String estabelecimentoCabecalho,
    LocalDate periodoInicio,
    LocalDate periodoFim,
    LocalTime horaFimFiltro,
    boolean temTotalizador,
    List<Linha> linhas,
    List<CieloErro> erros) {

  /** Uma venda lida, mais o que o processador precisa saber e que não é coluna do banco. */
  public record Linha(CieloVenda venda, boolean parcelada) {}

  public boolean ok() {
    return erros.isEmpty();
  }
}
