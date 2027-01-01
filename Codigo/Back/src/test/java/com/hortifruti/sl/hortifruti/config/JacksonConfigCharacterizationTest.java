package com.hortifruti.sl.hortifruti.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hortifruti.sl.hortifruti.dto.device.IniciarPareamentoResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Caracterização do {@code ObjectMapper} GLOBAL ({@code @Primary}) antes/depois de mover o {@code
 * JacksonConfig} de {@code config.billet}. Os literais JSON abaixo são o contrato: qualquer
 * diferença de formato (datas, nulos, enums, records, tolerância a campos desconhecidos) é
 * regressão para o frontend e para os clientes de integração que injetam este mapper.
 */
class JacksonConfigCharacterizationTest {

  enum Cor {
    VERDE,
    AMARELO
  }

  record Item(String nome, BigDecimal valor, Cor cor, String obs) {}

  record Datas(LocalDate dia, LocalDateTime hora, Instant instante, ZonedDateTime zonada) {}

  static class Bean {
    public String a;
    public Integer b;
    public List<String> lista;
  }

  static class Vazio {}

  private final ObjectMapper mapper = new JacksonConfig().objectMapper();

  @Test
  void datasSaoSerializadasComoTextoIsoNuncaComoTimestamp() throws Exception {
    Datas d =
        new Datas(
            LocalDate.of(2026, 12, 15),
            LocalDateTime.of(2026, 12, 15, 10, 30, 5),
            Instant.parse("2026-12-15T13:30:05Z"),
            ZonedDateTime.of(2026, 12, 15, 10, 30, 5, 0, ZoneOffset.ofHours(-3)));

    assertThat(mapper.writeValueAsString(d))
        .isEqualTo(
            "{\"dia\":\"2026-12-15\",\"hora\":\"2026-12-15T10:30:05\","
                + "\"instante\":\"2026-12-15T13:30:05Z\","
                + "\"zonada\":\"2026-12-15T10:30:05-03:00\"}");
  }

  @Test
  void datasSaoLidasDeTextoIsoSemDeslocarFusoDeLocalDateTime() throws Exception {
    Datas d =
        mapper.readValue(
            "{\"dia\":\"2026-12-15\",\"hora\":\"2026-12-15T10:30:05\","
                + "\"instante\":\"2026-12-15T13:30:05Z\",\"zonada\":null}",
            Datas.class);

    assertThat(d.dia()).isEqualTo(LocalDate.of(2026, 12, 15));
    assertThat(d.hora()).isEqualTo(LocalDateTime.of(2026, 12, 15, 10, 30, 5));
    assertThat(d.instante()).isEqualTo(Instant.parse("2026-12-15T13:30:05Z"));
    assertThat(d.zonada()).isNull();
  }

  @Test
  void recordsSaoSerializadosPorNomeDeComponenteComNulosEEnumPeloNome() throws Exception {
    Item i = new Item("couve", new BigDecimal("12.50"), Cor.VERDE, null);

    assertThat(mapper.writeValueAsString(i))
        .isEqualTo("{\"nome\":\"couve\",\"valor\":12.50,\"cor\":\"VERDE\",\"obs\":null}");
    assertThat(mapper.readValue("{\"nome\":\"x\",\"valor\":1,\"cor\":\"AMARELO\"}", Item.class))
        .isEqualTo(new Item("x", BigDecimal.ONE, Cor.AMARELO, null));
  }

  @Test
  void dtoRealDoProjetoMantemOFormatoDeData() throws Exception {
    var dto = new IniciarPareamentoResponse("123456", LocalDateTime.of(2026, 1, 2, 3, 4, 5));
    assertThat(mapper.writeValueAsString(dto))
        .isEqualTo("{\"codigo\":\"123456\",\"expiraEm\":\"2026-01-02T03:04:05\"}");
  }

  @Test
  void camposDesconhecidosSaoIgnoradosNaDesserializacao() throws Exception {
    Bean b = mapper.readValue("{\"a\":\"x\",\"naoExiste\":{\"y\":1},\"b\":2}", Bean.class);
    assertThat(b.a).isEqualTo("x");
    assertThat(b.b).isEqualTo(2);
  }

  @Test
  void beanVazioNaoFalhaNaSerializacao() throws Exception {
    assertThat(mapper.writeValueAsString(new Vazio())).isEqualTo("{}");
  }

  @Test
  void valorUnicoNaoEhAceitoComoArray() {
    assertThatThrownBy(() -> mapper.readValue("{\"lista\":\"x\"}", Bean.class))
        .isInstanceOf(MismatchedInputException.class);
  }

  @Test
  void nuloEMapasListasSaoPreservadosNaSaida() throws Exception {
    Bean b = new Bean();
    assertThat(mapper.writeValueAsString(b)).isEqualTo("{\"a\":null,\"b\":null,\"lista\":null}");
    assertThat(mapper.writeValueAsString(Map.of("k", List.of(1, 2)))).isEqualTo("{\"k\":[1,2]}");
  }

  @Test
  void aninhamentoProfundoAte2000NiveisEhSuportado() throws Exception {
    // Respostas externas (ex.: boleto) podem ser profundas: o limite de escrita foi elevado a 2000.
    JsonNode raiz = mapper.createObjectNode();
    tools.jackson.databind.node.ObjectNode atual = (tools.jackson.databind.node.ObjectNode) raiz;
    for (int i = 0; i < 1500; i++) {
      atual = atual.putObject("n");
    }
    assertThat(mapper.writeValueAsString(raiz)).hasSizeGreaterThan(1500);
    assertThat(mapper.tokenStreamFactory().streamWriteConstraints().getMaxNestingDepth())
        .isEqualTo(2000);
  }

  @Test
  void beanDeIntegracaoEQualificadoNaoPrimaryENaoEJsonMapper() throws Exception {
    try (var ctx = new AnnotationConfigApplicationContext(JacksonConfig.class)) {
      assertThat(ctx.getBeansOfType(ObjectMapper.class))
          .containsOnlyKeys("integrationObjectMapper");
      assertThat(ctx.getBeanFactory().getBeanDefinition("integrationObjectMapper").isPrimary())
          .isFalse();
      assertThat(ctx.getBean(ObjectMapper.class))
          .isNotInstanceOf(tools.jackson.databind.json.JsonMapper.class);
      assertThat(ctx.getBean(ObjectMapper.class).writeValueAsString(LocalDate.of(2026, 1, 1)))
          .isEqualTo("\"2026-01-01\"");
    }
  }

  @Test
  void jsonInvalidoContinuaLancandoJsonProcessingException() {
    assertThatThrownBy(() -> mapper.readValue("{", Bean.class))
        .isInstanceOf(JacksonException.class);
  }
}
