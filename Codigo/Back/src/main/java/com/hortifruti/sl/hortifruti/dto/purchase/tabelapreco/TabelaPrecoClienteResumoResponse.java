package com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco;

import com.hortifruti.sl.hortifruti.model.purchase.StatusTabelaPreco;
import com.hortifruti.sl.hortifruti.model.purchase.TabelaPrecoCliente;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Item do histórico de tabelas de um cliente ({@code GET .../clientes/{clienteId}}), sem os itens.
 * Mantém exatamente os campos que a API já devolvia quando o endpoint serializava a entidade {@link
 * TabelaPrecoCliente} — inclusive {@code origemArquivoNome}, {@code importadoPor} e {@code
 * confirmadoPor}, que o frontend atual não lê mas que fazem parte do contrato existente.
 */
public record TabelaPrecoClienteResumoResponse(
    Long id,
    Long clienteId,
    int competenciaMes,
    int competenciaAno,
    LocalDate vigenciaInicio,
    LocalDate vigenciaFim,
    int versao,
    StatusTabelaPreco status,
    String origemArquivoNome,
    LocalDateTime importadoEm,
    Long importadoPor,
    LocalDateTime confirmadoEm,
    Long confirmadoPor) {

  public static TabelaPrecoClienteResumoResponse from(TabelaPrecoCliente t) {
    return new TabelaPrecoClienteResumoResponse(
        t.getId(),
        t.getClienteId(),
        t.getCompetenciaMes(),
        t.getCompetenciaAno(),
        t.getVigenciaInicio(),
        t.getVigenciaFim(),
        t.getVersao(),
        t.getStatus(),
        t.getOrigemArquivoNome(),
        t.getImportadoEm(),
        t.getImportadoPor(),
        t.getConfirmadoEm(),
        t.getConfirmadoPor());
  }
}
