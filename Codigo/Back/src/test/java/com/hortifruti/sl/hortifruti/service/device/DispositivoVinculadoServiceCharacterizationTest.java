package com.hortifruti.sl.hortifruti.service.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.hortifruti.sl.hortifruti.config.auth.TokenHasher;
import com.hortifruti.sl.hortifruti.dto.device.ConfirmarPareamentoResponse;
import com.hortifruti.sl.hortifruti.dto.device.DispositivoResponse;
import com.hortifruti.sl.hortifruti.dto.device.IniciarPareamentoResponse;
import com.hortifruti.sl.hortifruti.exception.auth.DispositivoException;
import com.hortifruti.sl.hortifruti.exception.auth.DispositivoNaoEncontradoException;
import com.hortifruti.sl.hortifruti.exception.auth.TokenException;
import com.hortifruti.sl.hortifruti.model.device.DispositivoVinculado;
import com.hortifruti.sl.hortifruti.repository.device.DispositivoVinculadoRepository;
import com.hortifruti.sl.hortifruti.service.realtime.RealtimeNotificationRegistry;
import com.hortifruti.sl.hortifruti.util.BrazilTime;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Caracterização (Etapa 2.5) do pareamento/validação/revogação de dispositivos, executada antes e
 * depois da mudança de pacote. Usa o {@link TokenHasher} real (o que é persistido é o hash, nunca o
 * token em claro).
 */
class DispositivoVinculadoServiceCharacterizationTest {

  private DispositivoVinculadoRepository repo;
  private RealtimeNotificationRegistry realtime;
  private TokenHasher hasher;
  private DispositivoVinculadoService service;

  @BeforeEach
  void preparar() {
    repo = mock(DispositivoVinculadoRepository.class);
    realtime = mock(RealtimeNotificationRegistry.class);
    hasher = new TokenHasher();
    service = new DispositivoVinculadoService(repo, realtime, hasher);
    ReflectionTestUtils.setField(service, "ttlMinutos", 5L);
    ReflectionTestUtils.setField(service, "inatividadeMaxDias", 90L);
  }

  private DispositivoVinculado dispositivo(
      Long id, Long userId, LocalDateTime pareadoEm, LocalDateTime ultimoUso) {
    return DispositivoVinculado.builder()
        .id(id)
        .userId(userId)
        .nomeDispositivo("Celular")
        .tokenHash("h")
        .pareadoEm(pareadoEm)
        .ultimoUsoEm(ultimoUso)
        .build();
  }

  @Test
  void codigoTemSeisDigitosEExpiraEmTtlMinutos() {
    LocalDateTime antes = BrazilTime.now();
    IniciarPareamentoResponse r = service.gerarCodigoPareamento(1L);

    assertThat(r.codigo()).matches("\\d{6}");
    assertThat(r.expiraEm())
        .isBetween(antes.plusMinutes(5).minusSeconds(1), BrazilTime.now().plusMinutes(5));
  }

  @Test
  void gerarNovoCodigoInvalidaOAnteriorDoMesmoUsuario() {
    String primeiro = service.gerarCodigoPareamento(1L).codigo();
    String segundo = service.gerarCodigoPareamento(1L).codigo();
    // Evita falso negativo no caso (1 em 1.000.000) de colisão.
    org.junit.jupiter.api.Assumptions.assumeFalse(primeiro.equals(segundo));

    assertThatThrownBy(() -> service.confirmarPareamento(primeiro, "x"))
        .isInstanceOf(DispositivoException.class);
    assertThat(service.confirmarPareamento(segundo, "x")).isNotNull();
  }

  @Test
  void confirmarPersisteSoOHashAssociaAoUsuarioNotificaEDevolveTokenClaro() {
    String codigo = service.gerarCodigoPareamento(7L).codigo();
    when(repo.save(any(DispositivoVinculado.class)))
        .thenAnswer(
            i -> {
              DispositivoVinculado d = i.getArgument(0);
              d.setId(55L);
              return d;
            });

    ConfirmarPareamentoResponse r = service.confirmarPareamento(codigo, "  Moto G  ");

    ArgumentCaptor<DispositivoVinculado> salvo =
        ArgumentCaptor.forClass(DispositivoVinculado.class);
    verify(repo).save(salvo.capture());
    assertThat(salvo.getValue().getUserId()).isEqualTo(7L);
    assertThat(salvo.getValue().getNomeDispositivo()).isEqualTo("Moto G");
    assertThat(salvo.getValue().getTokenHash()).isEqualTo(hasher.hash(r.deviceToken()));
    assertThat(salvo.getValue().getTokenHash()).isNotEqualTo(r.deviceToken());
    assertThat(r.dispositivoId()).isEqualTo(55L);
    verify(realtime).notificarDispositivoPareado(7L);
  }

  @Test
  void nomeVazioOuNuloViraNomePadrao() {
    for (String nome : new String[] {null, "  "}) {
      String codigo = service.gerarCodigoPareamento(1L).codigo();
      service.confirmarPareamento(codigo, nome);
    }
    ArgumentCaptor<DispositivoVinculado> salvo =
        ArgumentCaptor.forClass(DispositivoVinculado.class);
    verify(repo, org.mockito.Mockito.times(2)).save(salvo.capture());
    assertThat(salvo.getAllValues())
        .allMatch(d -> d.getNomeDispositivo().equals("Dispositivo sem nome"));
  }

  @Test
  void codigoEhDeUsoUnicoEInvalidoOuExpiradoLancaDispositivoException() {
    String codigo = service.gerarCodigoPareamento(1L).codigo();
    service.confirmarPareamento(codigo, "a");

    assertThatThrownBy(() -> service.confirmarPareamento(codigo, "a"))
        .isInstanceOf(DispositivoException.class)
        .hasMessage("Código de pareamento inválido ou expirado. Gere um novo código no PC.");
    assertThatThrownBy(() -> service.confirmarPareamento("000000", "a"))
        .isInstanceOf(DispositivoException.class);
    verify(realtime, org.mockito.Mockito.times(1)).notificarDispositivoPareado(any());
  }

  @Test
  void codigoExpiradoEhRecusado() {
    ReflectionTestUtils.setField(service, "ttlMinutos", -1L);
    String codigo = service.gerarCodigoPareamento(1L).codigo();

    assertThatThrownBy(() -> service.confirmarPareamento(codigo, "a"))
        .isInstanceOf(DispositivoException.class);
    verify(repo, never()).save(any());
    verify(realtime, never()).notificarDispositivoPareado(any());
  }

  @Test
  void validarTokenAtualizaUltimoUsoEDevolveUsuarioEDispositivo() {
    DispositivoVinculado d = dispositivo(9L, 3L, BrazilTime.now().minusDays(1), null);
    when(repo.findByTokenHashAndRevogadoEmIsNull(hasher.hash("tok"))).thenReturn(Optional.of(d));

    var r = service.validarToken("tok");

    assertThat(r.usuarioId()).isEqualTo(3L);
    assertThat(r.dispositivoId()).isEqualTo(9L);
    assertThat(d.getUltimoUsoEm()).isNotNull();
    verify(repo).save(d);
  }

  @Test
  void tokenDesconhecidoOuRevogadoLancaTokenException() {
    when(repo.findByTokenHashAndRevogadoEmIsNull(anyString())).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.validarToken("x"))
        .isInstanceOf(TokenException.class)
        .hasMessage("Este dispositivo não está mais vinculado. Peça um novo pareamento no PC.");
  }

  @Test
  void dispositivoInativoHaMaisDeNoventaDiasEhRevogadoNaValidacao() {
    DispositivoVinculado d =
        dispositivo(9L, 3L, BrazilTime.now().minusDays(200), BrazilTime.now().minusDays(91));
    when(repo.findByTokenHashAndRevogadoEmIsNull(hasher.hash("tok"))).thenReturn(Optional.of(d));

    assertThatThrownBy(() -> service.validarToken("tok"))
        .isInstanceOf(TokenException.class)
        .hasMessage("Este dispositivo ficou muito tempo sem uso e precisa ser pareado novamente.");
    assertThat(d.getRevogadoEm()).isNotNull();
    verify(repo).save(d);
  }

  @Test
  void nuncaUsadoCaiParaDataDoPareamentoParaCalcularInatividade() {
    DispositivoVinculado d = dispositivo(9L, 3L, BrazilTime.now().minusDays(91), null);
    when(repo.findByTokenHashAndRevogadoEmIsNull(hasher.hash("tok"))).thenReturn(Optional.of(d));

    assertThat(service.tokenValido("tok")).isFalse();
  }

  @Test
  void tokenValidoNaoTemEfeitoColateral() {
    DispositivoVinculado d =
        dispositivo(9L, 3L, BrazilTime.now().minusDays(1), BrazilTime.now().minusDays(2));
    LocalDateTime uso = d.getUltimoUsoEm();
    when(repo.findByTokenHashAndRevogadoEmIsNull(hasher.hash("tok"))).thenReturn(Optional.of(d));

    assertThat(service.tokenValido("tok")).isTrue();
    assertThat(d.getUltimoUsoEm()).isEqualTo(uso);
    verify(repo, never()).save(any());
  }

  @Test
  void listarMapeiaApenasDispositivosAtivosDoUsuario() {
    LocalDateTime p = BrazilTime.now().minusDays(3);
    when(repo.findByUserIdAndRevogadoEmIsNullOrderByPareadoEmDesc(4L))
        .thenReturn(List.of(dispositivo(1L, 4L, p, null)));

    assertThat(service.listarDispositivos(4L))
        .containsExactly(new DispositivoResponse(1L, "Celular", p, null));
  }

  @Test
  void revogarMarcaRevogadoEmSomenteParaODonoDoDispositivo() {
    DispositivoVinculado d = dispositivo(1L, 4L, BrazilTime.now(), null);
    when(repo.findByIdAndUserId(1L, 4L)).thenReturn(Optional.of(d));
    when(repo.findByIdAndUserId(1L, 99L)).thenReturn(Optional.empty());

    service.revogar(1L, 4L);
    assertThat(d.getRevogadoEm()).isNotNull();
    verify(repo).save(d);

    assertThatThrownBy(() -> service.revogar(1L, 99L))
        .isInstanceOf(DispositivoNaoEncontradoException.class)
        .hasMessage("Dispositivo não encontrado.");
  }
}
