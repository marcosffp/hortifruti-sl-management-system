package com.hortifruti.sl.hortifruti.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.hortifruti.sl.hortifruti.dto.climate.ProductRequest;
import com.hortifruti.sl.hortifruti.dto.finance.TransactionRequest;
import com.hortifruti.sl.hortifruti.dto.purchase.combinedscore.CombinedScoreRequest;
import com.hortifruti.sl.hortifruti.mapper.climate.ProductMapper;
import com.hortifruti.sl.hortifruti.mapper.finance.TransactionMapper;
import com.hortifruti.sl.hortifruti.mapper.freight.FreightConfigMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.ClientMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.CombinedScoreMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.GroupedProductMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.InvoiceProductMapper;
import com.hortifruti.sl.hortifruti.mapper.purchase.PurchaseMapper;
import com.hortifruti.sl.hortifruti.mapper.user.UserMapper;
import com.hortifruti.sl.hortifruti.model.climate.ClimateProduct;
import com.hortifruti.sl.hortifruti.model.climate.Month;
import com.hortifruti.sl.hortifruti.model.climate.TemperatureCategory;
import com.hortifruti.sl.hortifruti.model.finance.Category;
import com.hortifruti.sl.hortifruti.model.finance.Transaction;
import com.hortifruti.sl.hortifruti.model.finance.TransactionType;
import com.hortifruti.sl.hortifruti.model.purchase.CombinedScore;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;

/**
 * Caracteriza o comportamento do código GERADO pelo MapStruct nos pontos sensíveis a mudanças de
 * versão do gerador: atualização de objeto existente ({@code @MappingTarget}), tratamento de {@code
 * null}, coleções e campos ignorados. Não altera nem especifica regra de negócio nova: fixa o que o
 * código gerado já fazia (MapStruct 1.6.3) para que uma troca de versão não o mude em silêncio.
 *
 * <p>Cobre os mappers com atualização ({@code ProductMapper}, {@code CombinedScoreMapper}, {@code
 * TransactionMapper}) e varre por reflexão os nove mappers para garantir que entrada {@code null}
 * nunca lança exceção. {@code FreightConfigMapper} já tem teste próprio ({@code
 * FreightConfigMapperPatchTest}).
 */
class MapperCharacterizationTest {

  private final ProductMapper productMapper = Mappers.getMapper(ProductMapper.class);
  private final CombinedScoreMapper combinedScoreMapper =
      Mappers.getMapper(CombinedScoreMapper.class);
  private final TransactionMapper transactionMapper = Mappers.getMapper(TransactionMapper.class);

  // ---------------------------------------------------------------- ProductMapper

  @Test
  @DisplayName("ProductMapper.toProduct copia campos e listas; id fica nulo")
  void productToProduct() {
    ProductRequest req =
        new ProductRequest(
            "Tomate",
            TemperatureCategory.values()[0],
            List.of(Month.values()[0], Month.values()[1]),
            List.of(Month.values()[2]));

    ClimateProduct p = productMapper.toProduct(req);

    assertThat(p.getId()).isNull();
    assertThat(p.getName()).isEqualTo("Tomate");
    assertThat(p.getTemperatureCategory()).isEqualTo(TemperatureCategory.values()[0]);
    assertThat(p.getPeakSalesMonths()).containsExactly(Month.values()[0], Month.values()[1]);
    assertThat(p.getLowSalesMonths()).containsExactly(Month.values()[2]);
    assertThat(p.getPeakSalesMonths()).isNotSameAs(req.peakSalesMonths());
  }

  @Test
  @DisplayName("ProductMapper.toProduct: listas ausentes no pedido viram listas vazias, não null")
  void productToProductListasNulas() {
    ProductRequest req = new ProductRequest("Alface", TemperatureCategory.values()[0], null, null);

    ClimateProduct p = productMapper.toProduct(req);

    assertThat(p.getPeakSalesMonths()).isNotNull().isEmpty();
    assertThat(p.getLowSalesMonths()).isNotNull().isEmpty();
  }

  @Test
  @DisplayName("ProductMapper.updateProduct substitui campos e listas e preserva o id")
  void productUpdate() {
    ClimateProduct alvo =
        ClimateProduct.builder()
            .id(7L)
            .name("Antigo")
            .temperatureCategory(TemperatureCategory.values()[0])
            .peakSalesMonths(new ArrayList<>(List.of(Month.values()[5])))
            .lowSalesMonths(new ArrayList<>(List.of(Month.values()[6])))
            .build();
    ProductRequest req =
        new ProductRequest(
            "Novo",
            TemperatureCategory.values()[TemperatureCategory.values().length - 1],
            List.of(Month.values()[1]),
            List.of());

    productMapper.updateProduct(alvo, req);

    assertThat(alvo.getId()).isEqualTo(7L);
    assertThat(alvo.getName()).isEqualTo("Novo");
    assertThat(alvo.getTemperatureCategory())
        .isEqualTo(TemperatureCategory.values()[TemperatureCategory.values().length - 1]);
    assertThat(alvo.getPeakSalesMonths()).containsExactly(Month.values()[1]);
    assertThat(alvo.getLowSalesMonths()).isEmpty();
  }

  // ---------------------------------------------------------------- CombinedScoreMapper

  @Test
  @DisplayName("CombinedScoreMapper.toEntity mapeia só clientId (datas do pedido não são copiadas)")
  void combinedScoreToEntity() {
    CombinedScoreRequest req =
        new CombinedScoreRequest(
            9L, LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 1, 31, 0, 0), null);

    CombinedScore e = combinedScoreMapper.toEntity(req);

    assertThat(e.getClientId()).isEqualTo(9L);
    assertThat(e.getId()).isNull();
    assertThat(e.getConfirmedAt()).isNull();
    assertThat(e.getPeriodStart()).isNull();
    assertThat(e.getPeriodEnd()).isNull();
  }

  @Test
  @DisplayName("CombinedScoreMapper.updateEntityFromRequest altera só clientId e preserva o resto")
  void combinedScoreUpdate() {
    CombinedScore e =
        CombinedScore.builder()
            .id(3L)
            .clientId(1L)
            .totalValue(new BigDecimal("150.00"))
            .confirmedAt(LocalDate.of(2026, 2, 2))
            .periodStart(LocalDateTime.of(2026, 1, 1, 0, 0))
            .build();
    CombinedScoreRequest req =
        new CombinedScoreRequest(
            2L, LocalDateTime.of(2027, 1, 1, 0, 0), LocalDateTime.of(2027, 1, 31, 0, 0), null);

    combinedScoreMapper.updateEntityFromRequest(req, e);

    assertThat(e.getClientId()).isEqualTo(2L);
    assertThat(e.getId()).isEqualTo(3L);
    assertThat(e.getTotalValue()).isEqualByComparingTo("150.00");
    assertThat(e.getConfirmedAt()).isEqualTo(LocalDate.of(2026, 2, 2));
    assertThat(e.getPeriodStart()).isEqualTo(LocalDateTime.of(2026, 1, 1, 0, 0));
  }

  // ---------------------------------------------------------------- TransactionMapper

  private static Transaction transacao() {
    return Transaction.builder()
        .id(5L)
        .transactionDate(LocalDate.of(2026, 3, 3))
        .codHistory("001")
        .history("Original")
        .amount(new BigDecimal("10.00"))
        .category(Category.values()[0])
        .transactionType(TransactionType.values()[0])
        .document("DOC-1")
        .sourceAgency("AG-1")
        .batch("LOTE-1")
        .hash("hash-original")
        .build();
  }

  @Test
  @DisplayName("updateTransactionFromRequest: null no pedido = não alterar; hash e id preservados")
  void transactionUpdateFromRequestIgnoraNulos() {
    Transaction alvo = transacao();
    TransactionRequest req =
        new TransactionRequest(
            LocalDate.of(2026, 4, 4),
            null,
            "Editado",
            new BigDecimal("99.90"),
            Category.values()[Category.values().length - 1],
            TransactionType.values()[TransactionType.values().length - 1],
            null,
            null,
            null);

    transactionMapper.updateTransactionFromRequest(alvo, req);

    assertThat(alvo.getTransactionDate()).isEqualTo(LocalDate.of(2026, 4, 4));
    assertThat(alvo.getHistory()).isEqualTo("Editado");
    assertThat(alvo.getAmount()).isEqualByComparingTo("99.90");
    assertThat(alvo.getCodHistory()).isEqualTo("001");
    assertThat(alvo.getDocument()).isEqualTo("DOC-1");
    assertThat(alvo.getSourceAgency()).isEqualTo("AG-1");
    assertThat(alvo.getBatch()).isEqualTo("LOTE-1");
    assertThat(alvo.getId()).isEqualTo(5L);
    assertThat(alvo.getHash()).isEqualTo("hash-original");
  }

  @Test
  @DisplayName("updateTransactionFromRequest: texto vazio é valor e substitui (não é ausência)")
  void transactionUpdateFromRequestVazioSubstitui() {
    Transaction alvo = transacao();
    TransactionRequest req =
        new TransactionRequest(
            alvo.getTransactionDate(),
            "",
            alvo.getHistory(),
            alvo.getAmount(),
            alvo.getCategory(),
            alvo.getTransactionType(),
            "",
            "",
            "");

    transactionMapper.updateTransactionFromRequest(alvo, req);

    assertThat(alvo.getCodHistory()).isEmpty();
    assertThat(alvo.getDocument()).isEmpty();
    assertThat(alvo.getSourceAgency()).isEmpty();
    assertThat(alvo.getBatch()).isEmpty();
  }

  @Test
  @DisplayName("updateTransaction copia todos os campos da origem, inclusive null (sem estratégia)")
  void transactionUpdateCopiaTudo() {
    Transaction alvo = transacao();
    Transaction origem = Transaction.builder().id(8L).history("Outra").build();

    transactionMapper.updateTransaction(alvo, origem);

    assertThat(alvo.getId()).isEqualTo(8L);
    assertThat(alvo.getHistory()).isEqualTo("Outra");
    assertThat(alvo.getDocument()).isNull();
    assertThat(alvo.getAmount()).isNull();
    assertThat(alvo.getHash()).isNull();
  }

  @Test
  @DisplayName("TransactionMapper.toResponse sem statement: bank e origin nulos, sem exceção")
  void transactionToResponseSemStatement() {
    assertThat(transactionMapper.toResponse(transacao())).isNotNull();
    assertThat(transactionMapper.toResponse(transacao()).bank()).isNull();
    assertThat(transactionMapper.toResponse(transacao()).origin()).isNull();
  }

  // ---------------------------------------------------------------- varredura nos 9 mappers

  @ParameterizedTest(name = "{0}: entrada nula não lança exceção")
  @ValueSource(
      classes = {
        ProductMapper.class,
        TransactionMapper.class,
        FreightConfigMapper.class,
        ClientMapper.class,
        CombinedScoreMapper.class,
        GroupedProductMapper.class,
        InvoiceProductMapper.class,
        PurchaseMapper.class,
        UserMapper.class
      })
  void entradaNulaNaoLancaExcecao(Class<?> tipo) throws Exception {
    Object mapper = Mappers.getMapper(tipo);
    List<Method> abstratos =
        Arrays.stream(tipo.getMethods())
            .filter(m -> Modifier.isAbstract(m.getModifiers()) && !m.isDefault())
            .toList();
    assertThat(abstratos).as("métodos gerados de %s", tipo.getSimpleName()).isNotEmpty();

    for (Method m : abstratos) {
      Object[] args = new Object[m.getParameterCount()];
      Object resultado = m.invoke(mapper, args);
      if (m.getReturnType() != void.class && !m.getReturnType().isPrimitive()) {
        assertThat(resultado).as("%s.%s(null...)", tipo.getSimpleName(), m.getName()).isNull();
      }
    }
  }
}
