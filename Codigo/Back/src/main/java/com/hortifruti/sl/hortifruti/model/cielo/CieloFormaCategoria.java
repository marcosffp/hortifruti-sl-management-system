package com.hortifruti.sl.hortifruti.model.cielo;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Classificação da forma de pagamento da Cielo. O rótulo exibido na tela fica aqui (ponto único de
 * configuração): "Vale-refeição" é o rótulo aprovado no protótipo, mas o nome na Cielo é
 * "Multibenefícios" — PENDENTE confirmar com o cliente se prefere "Vale-alimentação".
 */
public enum CieloFormaCategoria {
  CREDITO_A_VISTA("Crédito à vista"),
  DEBITO_A_VISTA("Débito à vista"),
  CREDITO_PRE_PAGO("Crédito pré-pago"),
  DEBITO_PRE_PAGO("Débito pré-pago"),
  PIX("Pix"),
  VALE("Vale-refeição"),
  OUTRA(null);

  private final String rotulo;

  CieloFormaCategoria(String rotulo) {
    this.rotulo = rotulo;
  }

  /** Rótulo da tela; para {@link #OUTRA} usa o texto original da Cielo. */
  public String rotulo(String textoOriginal) {
    return rotulo != null ? rotulo : textoOriginal;
  }

  /** Casa pelo texto da Cielo ignorando maiúsculas, acentos e hífens. */
  public static CieloFormaCategoria classificar(String formaPagamento) {
    String n = normalizar(formaPagamento);
    return switch (n) {
      case "credito a vista" -> CREDITO_A_VISTA;
      case "debito a vista" -> DEBITO_A_VISTA;
      case "credito pre pago" -> CREDITO_PRE_PAGO;
      case "debito pre pago" -> DEBITO_PRE_PAGO;
      case "qr code dinamico" -> PIX;
      case "multibeneficios" -> VALE;
      default -> OUTRA;
    };
  }

  /** Minúsculas, sem acento, hífen vira espaço e espaços repetidos colapsados. */
  public static String normalizar(String texto) {
    if (texto == null) {
      return "";
    }
    String semAcento = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return semAcento.toLowerCase(Locale.ROOT).replace('-', ' ').replaceAll("\\s+", " ").trim();
  }
}
