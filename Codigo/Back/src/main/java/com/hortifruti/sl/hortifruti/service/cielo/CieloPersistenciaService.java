package com.hortifruti.sl.hortifruti.service.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloAlerta;
import com.hortifruti.sl.hortifruti.model.cielo.CieloCarga;
import com.hortifruti.sl.hortifruti.model.cielo.CieloImportacaoLog;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimentoDiaVenda;
import com.hortifruti.sl.hortifruti.model.cielo.CieloRecusada;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloAlertaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloCargaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloImportacaoLogRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoDiaVendaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecebimentoRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloRecusadaRepository;
import com.hortifruti.sl.hortifruti.repository.cielo.CieloVendaRepository;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grava um envio. A substituição (D2) é ATÔMICA: apaga e insere na mesma transação, e só é chamada
 * depois de tudo validado e calculado em memória — se qualquer passo falhar, ROLLBACK e os dados
 * antigos continuam intactos.
 */
@Service
@RequiredArgsConstructor
public class CieloPersistenciaService {

  private static final int MAX_LOGS_POR_ESTABELECIMENTO = 50;
  private static final int TAMANHO_LOTE_VENDAS = 500;
  private static final String COLUNAS_VENDA =
      "(bandeira,codigo_autorizacao,data_lancamento,data_prevista_pagamento,data_venda,"
          + "estabelecimento,estimado,forma_categoria,forma_pagamento,hora_venda,motivo,nsu,"
          + "numero_maquina,origem,parcelas,status,status_categoria,taxa_cent,tipo_captura,"
          + "valor_bruto_cent,valor_liquido_cent)";
  private static final String LINHA_VENDA = "(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

  private final CieloVendaRepository vendaRepository;
  private final CieloRecebimentoRepository recebimentoRepository;
  private final CieloRecebimentoDiaVendaRepository diaVendaRepository;
  private final CieloRecusadaRepository recusadaRepository;
  private final CieloAlertaRepository alertaRepository;
  private final CieloCargaRepository cargaRepository;
  private final CieloImportacaoLogRepository logRepository;
  private final JdbcTemplate jdbc;

  @Transactional
  public void substituir(
      CieloResultadoCalculo calculo, String usuario, LocalDateTime agora, String arquivosJson) {
    String estab = calculo.estabelecimento();

    // Ordem importa por causa das chaves estrangeiras.
    recusadaRepository.deleteByEstabelecimento(estab);
    alertaRepository.deleteByEstabelecimento(estab);
    diaVendaRepository.deleteByEstabelecimento(estab);
    recebimentoRepository.deleteByEstabelecimento(estab);
    vendaRepository.deleteByEstabelecimento(estab);

    inserirVendasEmLote(calculo.vendas());

    List<CieloRecusada> recusadas = new ArrayList<>();
    for (CieloResultadoCalculo.Recusada r : calculo.recusadas()) {
      recusadas.add(
          CieloRecusada.builder()
              .vendaId(r.venda().getId())
              .refeita(r.refeitaPor() != null)
              .refeitaPorVendaId(r.refeitaPor() == null ? null : r.refeitaPor().getId())
              .build());
    }
    recusadaRepository.saveAll(recusadas);

    List<CieloAlerta> alertas = new ArrayList<>();
    for (CieloResultadoCalculo.Alerta a : calculo.alertas()) {
      alertas.add(
          CieloAlerta.builder()
              .estabelecimento(estab)
              .tipo(a.tipo())
              .vendaId(a.venda() == null ? null : a.venda().getId())
              .texto(a.texto())
              .build());
    }
    alertaRepository.saveAll(alertas);

    for (CieloResultadoCalculo.Recebimento r : calculo.recebimentos()) {
      CieloRecebimento salvo = recebimentoRepository.save(r.recebimento());
      List<CieloRecebimentoDiaVenda> dias = new ArrayList<>();
      for (Map.Entry<java.time.LocalDate, Integer> e : r.diasVenda().entrySet()) {
        dias.add(
            CieloRecebimentoDiaVenda.builder()
                .recebimentoId(salvo.getId())
                .dataVenda(e.getKey())
                .qtd(e.getValue())
                .build());
      }
      diaVendaRepository.saveAll(dias);
    }

    List<Map<String, String>> avisos = new ArrayList<>();
    for (CieloAviso a : calculo.avisos()) {
      avisos.add(Map.of("codigo", a.codigo(), "mensagem", a.mensagem()));
    }
    cargaRepository.save(
        CieloCarga.builder()
            .estabelecimento(estab)
            .historicoInicio(calculo.historicoInicio())
            .historicoFim(calculo.historicoFim())
            .hojeData(calculo.hojeData())
            .hojeAteHora(calculo.hojeAteHora())
            .atualizadoEm(agora)
            .atualizadoPor(usuario)
            .avisos(CieloJson.escrever(avisos))
            .build());

    registrarLog(estab, usuario, agora, arquivosJson, "ok", CieloJson.escrever(avisos));
  }

  /** Em transação própria: o log de erro precisa ficar mesmo que o envio seja revertido. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void registrarErro(
      String estabelecimento,
      String usuario,
      LocalDateTime agora,
      String arquivosJson,
      String detalhes) {
    registrarLog(estabelecimento, usuario, agora, arquivosJson, "erro", detalhes);
  }

  private void registrarLog(
      String estab,
      String usuario,
      LocalDateTime agora,
      String arquivosJson,
      String resultado,
      String detalhes) {
    logRepository.save(
        CieloImportacaoLog.builder()
            .estabelecimento(estab)
            .usuario(usuario)
            .enviadoEm(agora)
            .arquivos(arquivosJson)
            .resultado(resultado)
            .detalhes(detalhes)
            .build());
    // Mantém só os últimos 50 por estabelecimento.
    List<CieloImportacaoLog> todos =
        logRepository.findByEstabelecimentoOrderByEnviadoEmDescIdDesc(estab);
    if (todos.size() > MAX_LOGS_POR_ESTABELECIMENTO) {
      logRepository.deleteAll(todos.subList(MAX_LOGS_POR_ESTABELECIMENTO, todos.size()));
    }
  }

  /**
   * Insere as vendas com INSERT de várias linhas por comando. Com IDENTITY o Hibernate grava uma a
   * uma (milhares de idas ao banco numa transação só); aqui são poucas idas e os ids gerados voltam
   * pra entidade, porque recusadas dependem deles.
   */
  private void inserirVendasEmLote(List<CieloVenda> vendas) {
    for (int ini = 0; ini < vendas.size(); ini += TAMANHO_LOTE_VENDAS) {
      List<CieloVenda> lote =
          vendas.subList(ini, Math.min(ini + TAMANHO_LOTE_VENDAS, vendas.size()));
      String sql =
          "insert into cielo_venda "
              + COLUNAS_VENDA
              + " values "
              + String.join(",", java.util.Collections.nCopies(lote.size(), LINHA_VENDA));
      GeneratedKeyHolder keys = new GeneratedKeyHolder();
      jdbc.update(
          con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            preencher(ps, lote);
            return ps;
          },
          keys);
      List<Map<String, Object>> ids = keys.getKeyList();
      if (ids.size() != lote.size()) {
        throw new IllegalStateException("O banco não devolveu os ids das vendas gravadas.");
      }
      for (int i = 0; i < lote.size(); i++) {
        lote.get(i).setId(((Number) ids.get(i).values().iterator().next()).longValue());
      }
    }
  }

  private static void preencher(PreparedStatement ps, List<CieloVenda> lote) throws SQLException {
    int c = 1;
    for (CieloVenda v : lote) {
      ps.setObject(c++, v.getBandeira());
      ps.setObject(c++, v.getCodigoAutorizacao());
      ps.setObject(c++, v.getDataLancamento());
      ps.setObject(c++, v.getDataPrevistaPagamento());
      ps.setObject(c++, v.getDataVenda());
      ps.setObject(c++, v.getEstabelecimento());
      ps.setBoolean(c++, v.isEstimado());
      ps.setString(c++, v.getFormaCategoria().name());
      ps.setString(c++, v.getFormaPagamento());
      ps.setObject(c++, v.getHoraVenda());
      ps.setObject(c++, v.getMotivo());
      ps.setString(c++, v.getNsu());
      ps.setObject(c++, v.getNumeroMaquina());
      ps.setString(c++, v.getOrigem().name());
      ps.setObject(c++, v.getParcelas());
      ps.setString(c++, v.getStatus());
      ps.setString(c++, v.getStatusCategoria().name());
      ps.setLong(c++, v.getTaxaCent());
      ps.setObject(c++, v.getTipoCaptura());
      ps.setLong(c++, v.getValorBrutoCent());
      ps.setObject(c++, v.getValorLiquidoCent());
    }
  }
}
