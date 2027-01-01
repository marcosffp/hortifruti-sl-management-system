package com.hortifruti.sl.hortifruti.service.bootstrap;

import com.hortifruti.sl.hortifruti.exception.user.UserException;
import com.hortifruti.sl.hortifruti.model.Role;
import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.model.climate.ClimateProduct;
import com.hortifruti.sl.hortifruti.model.climate.Month;
import com.hortifruti.sl.hortifruti.model.climate.TemperatureCategory;
import com.hortifruti.sl.hortifruti.model.freight.FreightConfig;
import com.hortifruti.sl.hortifruti.repository.UserRepository;
import com.hortifruti.sl.hortifruti.repository.climate.ClimateProductRepository;
import com.hortifruti.sl.hortifruti.repository.freight.FreightConfigRepository;
import com.hortifruti.sl.hortifruti.service.user.UserService;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regras e persistência dos dados iniciais (usuários de partida, catálogo climático de exemplo e
 * configuração de frete padrão). Cada operação pública é uma TRANSAÇÃO PRÓPRIA e curta, chamada por
 * {@link InitialDataInitializer} (outro bean, logo através do proxy — sem self-invocation): a
 * criação ou a reposição do catálogo é atômica (ou todos os produtos esperados, ou nenhuma
 * alteração), sem uma transação gigante para a subida inteira e sem misturar a decodificação de
 * arquivos ({@code Base64FilesInitializer}) com persistência.
 *
 * <p>Idempotente: só cria usuários se a tabela está vazia, só popula o catálogo se vazio (ou
 * corrompido) e só cria o frete se inexistente. Fora do perfil {@code local} cria uma única conta
 * {@code admin} (MANAGER) com a senha de {@code BOOTSTRAP_ADMIN_PASSWORD} (obrigatória nesse caso)
 * e troca obrigatória.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class InitialDataService {

  /** {@code BOOTSTRAP_ADMIN_PASSWORD} no ambiente (relaxed binding do Spring). */
  private static final String BOOTSTRAP_PASSWORD_PROPERTY = "bootstrap.admin.password";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final ClimateProductRepository productRepository;
  private final FreightConfigRepository freightConfigRepository;
  private final Environment environment;

  /** Usuários de partida: só se a tabela de usuários está vazia. */
  @Transactional
  public void createInitialUsersIfEmpty() {
    if (userRepository.count() == 0) {
      if (environment.matchesProfiles("local")) {
        createUser("root", "root", Role.MANAGER, "Desenvolvedor");
        createUser("admin", "admin", Role.EMPLOYEE, "Administrador");
      } else {
        createBootstrapManager();
      }
    }
  }

  /** Catálogo de exemplo: só se não há nenhum produto; os 27 são gravados atomicamente. */
  @Transactional
  public void populateCatalogIfEmpty() {
    if (productRepository.count() == 0) {
      log.info("Populando dados de exemplo de produtos...");
      createSampleProducts();
      log.info("Dados de exemplo criados com sucesso!");
    } else {
      log.info("Produtos já existem no banco de dados. Pulando inicialização de dados.");
    }
  }

  @Transactional
  public void createDefaultFreightConfigIfMissing() {
    initializeFreightConfig();
  }

  /**
   * Deliberadamente SEM {@code @Transactional}: a leitura roda na transação do próprio repository,
   * de modo que uma falha de leitura (dado corrompido) não deixa a transação da reposição marcada
   * para rollback.
   */
  public boolean catalogNeedsRepopulation() {
    try {
      return productRepository.findAll().stream()
          .anyMatch(p -> p.getPeakSalesMonths() == null || p.getPeakSalesMonths().isEmpty());
    } catch (Exception e) {
      log.error("Falha ao ler produtos existentes (dados corrompidos?). Repopulando do zero...", e);
      return true;
    }
  }

  /**
   * Reposição ATÔMICA: apaga e recria o catálogo na mesma transação; qualquer falha reverte tudo.
   */
  @Transactional
  public void replaceCatalog() {
    log.info("Detectado produtos com listas vazias ou inválidas. Repopulando...");
    productRepository.deleteAllInBatch();
    createSampleProducts();
    log.info("Produtos repopulados com sucesso!");
  }

  private void createSampleProducts() {
    productRepository.save(
        new ClimateProduct(
            "COUVE",
            TemperatureCategory.FRIO,
            List.of(
                Month.ABRIL, Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO, Month.SETEMBRO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "CEBOLINHA",
            TemperatureCategory.FRIO,
            List.of(
                Month.ABRIL, Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO, Month.SETEMBRO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "MOSTARDA",
            TemperatureCategory.FRIO,
            List.of(Month.ABRIL, Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.SETEMBRO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "MANDIOCA",
            TemperatureCategory.FRIO,
            List.of(
                Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO, Month.SETEMBRO, Month.OUTUBRO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "ALMEIRÃO",
            TemperatureCategory.FRIO,
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "BATATA",
            TemperatureCategory.FRIO,
            List.of(Month.AGOSTO, Month.JUNHO, Month.JULHO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));

    productRepository.save(
        new ClimateProduct(
            "ABOBORA D'ÁGUA",
            TemperatureCategory.FRIO,
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));

    productRepository.save(
        new ClimateProduct(
            "AMEIXA",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.MARCO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "KIWI",
            TemperatureCategory.QUENTE,
            List.of(
                Month.FEVEREIRO, Month.MARCO, Month.ABRIL, Month.MAIO, Month.JUNHO, Month.JULHO),
            List.of(Month.SETEMBRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "UVA SEM SEMENTE",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.JULHO, Month.JUNHO, Month.AGOSTO, Month.MAIO)));
    productRepository.save(
        new ClimateProduct(
            "QUIABO",
            TemperatureCategory.QUENTE,
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL,
                Month.MAIO,
                Month.SETEMBRO,
                Month.OUTUBRO,
                Month.NOVEMBRO,
                Month.DEZEMBRO),
            List.of(Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "MELÂNCIA",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.MARCO, Month.DEZEMBRO),
            List.of(Month.JUNHO, Month.JULHO, Month.AGOSTO, Month.MAIO)));
    productRepository.save(
        new ClimateProduct(
            "MELÃO",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MARCO, Month.ABRIL, Month.SETEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "MARACUJÁ",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "ALFACE",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.SETEMBRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "REPOLHO",
            TemperatureCategory.QUENTE,
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "RUCULA",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.SETEMBRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));

    productRepository.save(
        new ClimateProduct(
            "ÁGUA DE COCO",
            TemperatureCategory.QUENTE,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.SETEMBRO, Month.DEZEMBRO),
            List.of(Month.JUNHO, Month.JULHO, Month.AGOSTO, Month.OUTUBRO)));

    productRepository.save(
        new ClimateProduct(
            "LARANJA",
            TemperatureCategory.AMENO,
            List.of(Month.JUNHO, Month.JULHO, Month.MAIO, Month.AGOSTO),
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.MARCO, Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "LIMÃO",
            TemperatureCategory.AMENO,
            List.of(Month.JANEIRO, Month.SETEMBRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "TOMATE",
            TemperatureCategory.AMENO,
            List.of(Month.SETEMBRO, Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO),
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO, Month.AGOSTO)));
    productRepository.save(
        new ClimateProduct(
            "CENOURA",
            TemperatureCategory.AMENO,
            List.of(Month.MAIO, Month.JUNHO, Month.JULHO),
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL,
                Month.NOVEMBRO,
                Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "COENTRO",
            TemperatureCategory.AMENO,
            List.of(
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.JULHO,
                Month.JULHO,
                Month.AGOSTO,
                Month.SETEMBRO),
            List.of(Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "MORANGO",
            TemperatureCategory.AMENO,
            List.of(Month.MAIO, Month.ABRIL, Month.JUNHO, Month.DEZEMBRO),
            List.of(Month.OUTUBRO, Month.NOVEMBRO, Month.JANEIRO, Month.FEVEREIRO, Month.MARCO)));
    productRepository.save(
        new ClimateProduct(
            "MEXERICA",
            TemperatureCategory.AMENO,
            List.of(Month.JUNHO, Month.JULHO, Month.MAIO),
            List.of(
                Month.NOVEMBRO,
                Month.DEZEMBRO,
                Month.JANEIRO,
                Month.FEVEREIRO,
                Month.MARCO,
                Month.ABRIL)));
    productRepository.save(
        new ClimateProduct(
            "OVO",
            TemperatureCategory.AMENO,
            List.of(Month.JANEIRO, Month.FEVEREIRO, Month.MARCO, Month.JUNHO),
            List.of(Month.OUTUBRO, Month.NOVEMBRO, Month.DEZEMBRO)));
    productRepository.save(
        new ClimateProduct(
            "MILHO VERDE",
            TemperatureCategory.AMENO,
            List.of(Month.JUNHO, Month.JULHO, Month.AGOSTO),
            List.of(Month.OUTUBRO, Month.ABRIL)));
  }

  /**
   * Administrador inicial (fora do perfil {@code local}): a senha vem EXCLUSIVAMENTE da variável de
   * ambiente {@code BOOTSTRAP_ADMIN_PASSWORD} (propriedade {@code bootstrap.admin.password}). Sem
   * ela, ou com senha fora da regra de {@link UserService#normalizeAndValidatePassword}, a subida é
   * interrompida — nunca se cria conta com credencial previsível nem se gera senha que teria de ser
   * impressa. Nenhuma mensagem, log ou exceção contém o valor. A conta nasce com {@code
   * mustChangePassword=true}: a troca no primeiro login tira a senha da variável de circulação.
   */
  private void createBootstrapManager() {
    String configured = environment.getProperty(BOOTSTRAP_PASSWORD_PROPERTY);
    if (configured == null) {
      // Fontes que expõem a chave literal (ex.: arquivo .env importado por spring.config.import)
      // não passam pelo
      // relaxed binding do ambiente do sistema.
      configured = environment.getProperty("BOOTSTRAP_ADMIN_PASSWORD");
    }
    if (configured == null || configured.isBlank()) {
      throw new IllegalStateException(
          "Nenhum usuário cadastrado e a variável de ambiente BOOTSTRAP_ADMIN_PASSWORD não está"
              + " configurada: defina-a (8 a 20 caracteres) para criar o administrador inicial.");
    }
    String password;
    try {
      password = UserService.normalizeAndValidatePassword(configured);
    } catch (UserException e) {
      throw new IllegalStateException(
          "BOOTSTRAP_ADMIN_PASSWORD inválida: "
              + e.getMessage()
              + ". Corrija a variável para criar o administrador inicial.");
    }
    createUser("admin", password, Role.MANAGER, "Administrador", true);
    log.warn(
        "Nenhum usuário encontrado. Conta administrativa inicial 'admin' criada a partir de"
            + " BOOTSTRAP_ADMIN_PASSWORD. Troca de senha obrigatória no primeiro login.");
  }

  private void createUser(String username, String password, Role role, String position) {
    createUser(username, password, role, position, false);
  }

  private void createUser(
      String username, String password, Role role, String position, boolean mustChangePassword) {
    User user =
        User.builder()
            .username(username)
            .password(passwordEncoder.encode(password))
            .role(role)
            .position(position)
            .mustChangePassword(mustChangePassword)
            .build();
    userRepository.save(user);
  }

  private void initializeFreightConfig() {
    if (freightConfigRepository.count() == 0) {
      FreightConfig defaultConfig = createDefaultFreightConfig();
      freightConfigRepository.save(defaultConfig);
      log.info("Configuração de frete padrão criada com sucesso!");
    }
  }

  private FreightConfig createDefaultFreightConfig() {
    return FreightConfig.builder()
        .kmPerLiterConsumption(new BigDecimal("10.0"))
        .fuelPrice(new BigDecimal("6.30"))
        .maintenanceCostPerKm(new BigDecimal("0.15"))
        .tireCostPerKm(new BigDecimal("0.04"))
        .depreciationCostPerKm(new BigDecimal("0.53"))
        .insuranceCostPerKm(new BigDecimal("0.14"))
        .baseSalary(new BigDecimal("1600.00"))
        .chargesPercentage(new BigDecimal("39.37"))
        .monthlyHoursWorked(new BigDecimal("192.0"))
        .administrativeCostsPercentage(new BigDecimal("15.0"))
        .marginPercentage(new BigDecimal("20.0"))
        .fixedFee(new BigDecimal("3.00"))
        .build();
  }
}
