package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.dto.cielo.CieloErro;
import com.hortifruti.sl.hortifruti.model.cielo.CieloAlertaTipo;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/** Tudo que um envio produz, em memória, antes de gravar. {@code erros} não vazio = não gravar. */
public record CieloResultadoCalculo(
    List<CieloErro> erros,
    String estabelecimento,
    List<CieloVenda> vendas,
    List<Recusada> recusadas,
    List<Recebimento> recebimentos,
    List<Alerta> alertas,
    List<CieloAviso> avisos,
    LocalDate historicoInicio,
    LocalDate historicoFim,
    LocalDate hojeData,
    LocalTime hojeAteHora,
    LocalDate periodoInicio,
    LocalDate periodoFim) {

  public record Recusada(CieloVenda venda, CieloVenda refeitaPor) {}

  public record Recebimento(CieloRecebimento recebimento, Map<LocalDate, Integer> diasVenda) {}

  public record Alerta(CieloAlertaTipo tipo, CieloVenda venda, String texto) {}

  public static CieloResultadoCalculo comErros(List<CieloErro> erros) {
    return new CieloResultadoCalculo(
        erros, null, List.of(), List.of(), List.of(), List.of(), List.of(), null, null, null, null,
        null, null);
  }

  public boolean ok() {
    return erros.isEmpty();
  }

  public long qtdAprovadas() {
    return vendas.stream()
        .filter(
            v ->
                v.getStatusCategoria()
                    == com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria.APROVADA)
        .count();
  }
}
