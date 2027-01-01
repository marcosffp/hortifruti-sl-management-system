package com.hortifruti.sl.hortifruti.service.purchase.combinedscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Fixa o comportamento do {@link PurchasePhotosPdfGenerator} para a orientação EXIF (lida com a
 * biblioteca metadata-extractor): a foto original tem quatro quadrantes de cor distinta
 * (TL=vermelho, TR=verde, BL=azul, BR=amarelo), e o teste confere para onde cada cor vai parar no
 * PDF.
 */
class PurchasePhotosPdfGeneratorOrientationTest {

  private static final int W = 60;
  private static final int H = 40;

  private final PurchasePhotosPdfGenerator generator = new PurchasePhotosPdfGenerator();

  // ---------- fixtures ----------

  private static BufferedImage quadrantes(int w, int h) {
    BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics();
    g.setColor(Color.RED);
    g.fillRect(0, 0, w / 2, h / 2);
    g.setColor(Color.GREEN);
    g.fillRect(w / 2, 0, w - w / 2, h / 2);
    g.setColor(Color.BLUE);
    g.fillRect(0, h / 2, w / 2, h - h / 2);
    g.setColor(Color.YELLOW);
    g.fillRect(w / 2, h / 2, w - w / 2, h - h / 2);
    g.dispose();
    return img;
  }

  private static byte[] encode(BufferedImage img, String formato) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(img, formato, out);
    return out.toByteArray();
  }

  /** Insere um segmento APP1 logo após o SOI do JPEG. */
  private static byte[] comApp1(byte[] jpeg, byte[] payload) {
    ByteBuffer b = ByteBuffer.allocate(jpeg.length + payload.length + 4);
    b.put(jpeg, 0, 2);
    b.put((byte) 0xFF).put((byte) 0xE1).putShort((short) (payload.length + 2)).put(payload);
    b.put(jpeg, 2, jpeg.length - 2);
    return b.array();
  }

  private static byte[] exifOrientacao(int orientacao) {
    ByteBuffer b = ByteBuffer.allocate(6 + 8 + 2 + 12 + 4);
    b.put("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1));
    b.put((byte) 'M').put((byte) 'M').putShort((short) 0x002A).putInt(8); // cabeçalho TIFF
    b.putShort((short) 1); // uma entrada no IFD0
    b.putShort((short) 0x0112).putShort((short) 3).putInt(1); // Orientation, SHORT, 1 valor
    b.putShort((short) orientacao).putShort((short) 0);
    b.putInt(0); // sem próximo IFD
    return b.array();
  }

  private static byte[] jpegComOrientacao(BufferedImage img, int orientacao) throws IOException {
    return comApp1(encode(img, "jpg"), exifOrientacao(orientacao));
  }

  /** Primeira imagem da primeira página do PDF gerado. */
  private static BufferedImage imagemDoPdf(byte[] pdf) throws IOException {
    try (PDDocument doc = Loader.loadPDF(pdf)) {
      var resources = doc.getPage(0).getResources();
      COSName nome = resources.getXObjectNames().iterator().next();
      return ((PDImageXObject) resources.getXObject(nome)).getImage();
    }
  }

  private static char cor(BufferedImage img, double fx, double fy) {
    Color c = new Color(img.getRGB((int) (img.getWidth() * fx), (int) (img.getHeight() * fy)));
    char[] chave = {'R', 'G', 'B', 'Y'};
    Color[] ref = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
    int melhor = 0;
    long menor = Long.MAX_VALUE;
    for (int i = 0; i < ref.length; i++) {
      long d =
          (long) Math.pow(c.getRed() - ref[i].getRed(), 2)
              + (long) Math.pow(c.getGreen() - ref[i].getGreen(), 2)
              + (long) Math.pow(c.getBlue() - ref[i].getBlue(), 2);
      if (d < menor) {
        menor = d;
        melhor = i;
      }
    }
    return chave[melhor];
  }

  /** Cores em TL, TR, BL, BR. */
  private static String quadrantes(BufferedImage img) {
    return "" + cor(img, .25, .25) + cor(img, .75, .25) + cor(img, .25, .75) + cor(img, .75, .75);
  }

  // ---------- testes ----------

  @ParameterizedTest(name = "orientação EXIF {0}: quadrantes {1}, {2}x{3}")
  @CsvSource({
    "1, RGBY, 60, 40", // normal
    "3, YBGR, 60, 40", // 180°
    "6, BRYG, 40, 60", // 90° horário (troca largura/altura)
    "8, GYRB, 40, 60", // 90° anti-horário
    "2, RGBY, 60, 40", // espelhamentos não são tratados: ficam como estão
    "4, RGBY, 60, 40",
    "5, RGBY, 60, 40",
    "7, RGBY, 60, 40",
  })
  @DisplayName("JPEG com EXIF: a foto no PDF fica na orientação correta")
  void orientacaoExif(int orientacao, String esperado, int largura, int altura) throws IOException {
    byte[] pdf = generator.generate(List.of(jpegComOrientacao(quadrantes(W, H), orientacao)));

    BufferedImage no = imagemDoPdf(pdf);

    assertThat(no.getWidth()).isEqualTo(largura);
    assertThat(no.getHeight()).isEqualTo(altura);
    assertThat(quadrantes(no)).isEqualTo(esperado);
  }

  @Test
  @DisplayName("JPEG sem EXIF e PNG (sem metadados): sem rotação")
  void semExif() throws IOException {
    byte[] pdf =
        generator.generate(
            List.of(encode(quadrantes(W, H), "jpg"), encode(quadrantes(W, H), "png")));

    try (PDDocument doc = Loader.loadPDF(pdf)) {
      assertThat(doc.getNumberOfPages()).isEqualTo(2);
    }
    assertThat(quadrantes(imagemDoPdf(pdf))).isEqualTo("RGBY");
  }

  @Test
  @DisplayName("EXIF corrompido, truncado ou sem Orientation: trata como orientação normal")
  void exifInvalido() throws IOException {
    byte[] jpeg = encode(quadrantes(W, H), "jpg");
    byte[][] variantes = {
      comApp1(jpeg, "Exif\0\0lixo-sem-estrutura-tiff".getBytes(StandardCharsets.ISO_8859_1)),
      comApp1(jpeg, java.util.Arrays.copyOf(exifOrientacao(6), 14)), // truncado no meio do IFD
      comApp1(jpeg, "Exif\0\0".getBytes(StandardCharsets.ISO_8859_1)),
    };
    for (byte[] v : variantes) {
      byte[] pdf = generator.generate(List.of(v));
      BufferedImage no = imagemDoPdf(pdf);
      assertThat(no.getWidth()).isEqualTo(W);
      assertThat(quadrantes(no)).isEqualTo("RGBY");
    }
  }

  @Test
  @DisplayName("Orientação fora de 1..8 e IFD que aponta para si mesmo: sem rotação e sem exceção")
  void exifIncomum() throws IOException {
    byte[] jpeg = encode(quadrantes(W, H), "jpg");
    for (int valor : new int[] {0, 9, 255, 65535}) {
      BufferedImage no =
          imagemDoPdf(generator.generate(List.of(jpegComOrientacao(quadrantes(W, H), valor))));
      assertThat(no.getWidth()).as("orientação %d", valor).isEqualTo(W);
      assertThat(quadrantes(no)).as("orientação %d", valor).isEqualTo("RGBY");
    }

    byte[] ciclico = exifOrientacao(6);
    ByteBuffer.wrap(ciclico).putInt(ciclico.length - 4, 8); // próximo IFD = o próprio IFD0
    BufferedImage no = imagemDoPdf(generator.generate(List.of(comApp1(jpeg, ciclico))));
    assertThat(no.getWidth()).isEqualTo(H); // a orientação 6 do IFD0 continua valendo
    assertThat(quadrantes(no)).isEqualTo("BRYG");
  }

  @Test
  @DisplayName("Foto grande é reduzida a 1600px no maior lado e mantém a orientação")
  void reduzMantendoOrientacao() throws IOException {
    byte[] pdf = generator.generate(List.of(jpegComOrientacao(quadrantes(2400, 1200), 6)));

    BufferedImage no = imagemDoPdf(pdf);

    assertThat(no.getHeight()).isEqualTo(1600);
    assertThat(no.getWidth()).isEqualTo(800);
    assertThat(quadrantes(no)).isEqualTo("BRYG");
  }

  @Test
  @DisplayName(
      "Bytes que não são imagem: falha com IllegalArgumentException do PDFBox (comportamento atual, não gera PDF)")
  void naoEImagem() {
    assertThatThrownBy(() -> generator.generate(List.of("isto não é uma imagem".getBytes())))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
