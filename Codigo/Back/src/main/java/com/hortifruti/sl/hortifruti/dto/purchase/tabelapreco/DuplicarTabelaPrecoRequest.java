package com.hortifruti.sl.hortifruti.dto.purchase.tabelapreco;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Competência (mês/ano) de destino da duplicação de uma tabela de preços. Mês fora de 1..12 ou
 * campo ausente = 400 "Competência de destino inválida." (a mesma resposta que {@code
 * TabelaPrecoClienteDuplicacaoService} já dava para mês inválido). Os campos são {@code Integer} só
 * para distinguir "ausente" de zero: antes, um ano ausente virava {@code 0} e era aceito.
 */
public record DuplicarTabelaPrecoRequest(
    @NotNull(message = "Competência de destino inválida.")
        @Min(value = 1, message = "Competência de destino inválida.")
        @Max(value = 12, message = "Competência de destino inválida.")
        Integer competenciaMes,
    @NotNull(message = "Competência de destino inválida.") Integer competenciaAno) {}
