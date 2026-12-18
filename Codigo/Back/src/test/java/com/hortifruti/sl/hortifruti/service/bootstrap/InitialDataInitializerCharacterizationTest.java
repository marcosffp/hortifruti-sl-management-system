package com.hortifruti.sl.hortifruti.service.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.model.climate.ClimateProduct;
import com.hortifruti.sl.hortifruti.model.climate.Month;
import com.hortifruti.sl.hortifruti.model.climate.TemperatureCategory;
import com.hortifruti.sl.hortifruti.model.freight.FreightConfig;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.climate.ClimateProductRepository;
import com.hortifruti.sl.hortifruti.repository.freight.FreightConfigRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Caracterização da inicialização de dados (usuários iniciais, catálogo climático, frete). Usa
 * apenas mocks e dados fictícios; nenhum banco externo é tocado. O comportamento de reexecução
 * (idempotência) também é verificado contra MySQL real em {@code ApplicationStartupTest}.
 */
class InitialDataInitializerCharacterizationTest {

  private UserRepository users;
  private PasswordEncoder encoder;
  private ClimateProductRepository produtos;
  private FreightConfigRepository frete;
  private MockEnvironment env;

  @BeforeEach
  void preparar() {
    users = mock(UserRepository.class);
    encoder = mock(PasswordEncoder.class);
    when(encoder.encode(any())).thenAnswer(i -> "ENC(" + i.getArgument(0) + ")");
    produtos = mock(ClimateProductRepository.class);
    frete = mock(FreightConfigRepository.class);
    env = new MockEnvironment();
    when(produtos.count()).thenReturn(1L);
    when(produtos.findAll()).thenReturn(List.of());
    when(frete.count()).thenReturn(1L);
    when(users.count()).thenReturn(1L);
  }

  private void executar() throws Exception {
    new InitialDataInitializer(new InitialDataService(users, encoder, produtos, frete, env)).run();
  }

  private ClimateProduct produto(List<Month> pico) {
    return new ClimateProduct("X", TemperatureCategory.FRIO, pico, List.of(Month.JANEIRO));
  }

  @Test
  void perfilLocalCriaRootManagerEAdminEmployeeComSenhaCodificada() throws Exception {
    env.setActiveProfiles("local");
    when(users.count()).thenReturn(0L);

    executar();

    ArgumentCaptor<User> c = ArgumentCaptor.forClass(User.class);
    verify(users, times(2)).save(c.capture());
    User root = c.getAllValues().get(0);
    User admin = c.getAllValues().get(1);
    assertThat(root.getUsername()).isEqualTo("root");
    assertThat(root.getPassword()).isEqualTo("ENC(root)");
    assertThat(root.getRole()).isEqualTo(Role.MANAGER);
    assertThat(root.getPosition()).isEqualTo("Desenvolvedor");
    assertThat(root.isMustChangePassword()).isFalse();
    assertThat(admin.getUsername()).isEqualTo("admin");
    assertThat(admin.getPassword()).isEqualTo("ENC(admin)");
    assertThat(admin.getRole()).isEqualTo(Role.EMPLOYEE);
    assertThat(admin.getPosition()).isEqualTo("Administrador");
  }

  @Test
  void jaExistindoUsuariosNaoCriaNenhumEReexecucaoNaoAlteraNada() throws Exception {
    env.setActiveProfiles("prod");

    executar();
    executar();

    verify(users, never()).save(any());
    verify(produtos, never()).save(any());
    verify(produtos, never()).deleteAllInBatch();
    verify(frete, never()).save(any());
  }

  @Test
  void semProdutosPopulaOCatalogoDeExemploCom27Produtos() throws Exception {
    when(produtos.count()).thenReturn(0L);

    executar();

    ArgumentCaptor<ClimateProduct> c = ArgumentCaptor.forClass(ClimateProduct.class);
    verify(produtos, times(27)).save(c.capture());
    assertThat(c.getAllValues().get(0).getName()).isEqualTo("COUVE");
    assertThat(c.getAllValues()).allMatch(p -> !p.getPeakSalesMonths().isEmpty());
    verify(produtos, never()).deleteAllInBatch();
  }

  @Test
  void produtoComMesesDePicoVazioApagaTudoERepopula() throws Exception {
    when(produtos.findAll()).thenReturn(List.of(produto(List.of())));

    executar();

    InOrder ordem = inOrder(produtos);
    ordem.verify(produtos).deleteAllInBatch();
    ordem.verify(produtos, times(27)).save(any());
  }

  @Test
  void produtoComMesesNulosApagaTudoERepopula() throws Exception {
    when(produtos.findAll()).thenReturn(List.of(produto(null)));

    executar();

    verify(produtos).deleteAllInBatch();
    verify(produtos, times(27)).save(any());
  }

  @Test
  void falhaAoLerProdutosTrataComoCorrompidoERepopula() throws Exception {
    when(produtos.findAll()).thenThrow(new IllegalStateException("enum inválido no banco"));

    executar();

    verify(produtos).deleteAllInBatch();
    verify(produtos, times(27)).save(any());
  }

  @Test
  void produtosValidosNaoSaoTocados() throws Exception {
    when(produtos.findAll()).thenReturn(List.of(produto(List.of(Month.MAIO))));

    executar();

    verify(produtos, never()).deleteAllInBatch();
    verify(produtos, never()).save(any());
  }

  @Test
  void semConfiguracaoDeFreteCriaAPadraoComOsValoresDefinidos() throws Exception {
    when(frete.count()).thenReturn(0L);

    executar();

    ArgumentCaptor<FreightConfig> c = ArgumentCaptor.forClass(FreightConfig.class);
    verify(frete).save(c.capture());
    FreightConfig f = c.getValue();
    assertThat(f.getKmPerLiterConsumption()).isEqualByComparingTo(new BigDecimal("10.0"));
    assertThat(f.getFuelPrice()).isEqualByComparingTo(new BigDecimal("6.30"));
    assertThat(f.getBaseSalary()).isEqualByComparingTo(new BigDecimal("1600.00"));
    assertThat(f.getChargesPercentage()).isEqualByComparingTo(new BigDecimal("39.37"));
    assertThat(f.getMarginPercentage()).isEqualByComparingTo(new BigDecimal("20.0"));
    assertThat(f.getFixedFee()).isEqualByComparingTo(new BigDecimal("3.00"));
  }
}
