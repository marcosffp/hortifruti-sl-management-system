package com.hortifruti.sl.hortifruti.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.hortifruti.sl.hortifruti.service.bootstrap.FiscalProductInitializer;
import com.hortifruti.sl.hortifruti.service.bootstrap.InitialDataInitializer;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.annotation.Order;

/**
 * A decodificação dos segredos Base64 (antes dentro de {@code UserInitializer}) continua rodando
 * ANTES da inicialização de dados, na mesma ordem relativa de antes, e uma falha não derruba a
 * subida.
 */
class Base64FilesInitializerTest {

  @Test
  void decodificaOsTresArquivosNaOrdemOriginal() throws Exception {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);

    new Base64FilesInitializer(decoder).run();

    InOrder ordem = inOrder(decoder);
    ordem.verify(decoder).decodeGoogleDriveCredentials();
    ordem.verify(decoder).decodePfx();
    ordem.verify(decoder).decodePem();
  }

  @Test
  void falhaNaDecodificacaoNaoPropaga() throws Exception {
    Base64FileDecoder decoder = mock(Base64FileDecoder.class);
    doThrow(new java.io.IOException("base64 inválido")).when(decoder).decodePfx();

    new Base64FilesInitializer(decoder).run();

    verify(decoder).decodePfx();
  }

  @Test
  void ordemDosRunnersPreservaDecodificarAntesDeInicializarDados() {
    int decodifica =
        AnnotationUtils.findAnnotation(Base64FilesInitializer.class, Order.class).value();
    int dados = AnnotationUtils.findAnnotation(InitialDataInitializer.class, Order.class).value();
    int fiscal =
        AnnotationUtils.findAnnotation(FiscalProductInitializer.class, Order.class).value();

    assertThat(decodifica).isLessThan(dados);
    assertThat(dados).isLessThan(fiscal);
  }
}
