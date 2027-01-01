package com.hortifruti.sl.hortifruti.schema;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Quem pode alterar o esquema (auditoria do Grupo 6, achado G6-02).
 *
 * <p>Em produção e em homologação o esquema só muda por migration Flyway: o Hibernate apenas {@code
 * validate} (a aplicação falha no boot se uma entidade divergir do banco). Só o perfil {@code
 * local} mantém {@code update}, para o desenvolvimento. Com {@code update} em hml, o Hibernate
 * criava e alterava colunas sozinho, escondia migration ausente e deixava hml divergir de produção.
 *
 * <p>Lê o valor EFETIVO de cada perfil como a aplicação o carrega ({@code application.properties} +
 * {@code application-<perfil>.properties}), sem subir o contexto nem precisar das variáveis de
 * ambiente. Nenhum perfil pode usar {@code create}, {@code create-drop} ou {@code update} além do
 * {@code local}.
 */
class DdlAutoPorPerfilTest {

  @ParameterizedTest(name = "{0} -> ddl-auto={1}")
  @CsvSource({"prod,validate", "hml,validate", "local,update"})
  void ddlAutoEfetivoDeCadaPerfil(String perfil, String esperado) {
    new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withPropertyValues("spring.profiles.active=" + perfil)
        .run(
            contexto ->
                assertThat(contexto.getEnvironment().getProperty("spring.jpa.hibernate.ddl-auto"))
                    .as("spring.jpa.hibernate.ddl-auto do perfil %s", perfil)
                    .isEqualTo(esperado));
  }
}
