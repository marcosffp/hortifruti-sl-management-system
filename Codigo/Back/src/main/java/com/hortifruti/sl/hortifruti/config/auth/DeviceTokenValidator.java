package com.hortifruti.sl.hortifruti.config.auth;

/**
 * Contrato mínimo que o {@link DeviceTokenAuthFilter} (configuração de segurança) precisa do módulo
 * de dispositivos vinculados: validar o token opaco do cookie {@code device_token}. Existe para a
 * dependência apontar de {@code service.device} para {@code config.auth} (quem implementa depende
 * de quem define) e não o contrário — a configuração não conhece o service concreto. Específico de
 * propósito (uma operação, um implementador); não é uma interface genérica.
 */
public interface DeviceTokenValidator {

  /**
   * Valida o token em claro.
   *
   * @throws com.hortifruti.sl.hortifruti.exception.auth.TokenException se o dispositivo não está
   *     vinculado, foi revogado ou ficou inativo por tempo demais
   */
  DispositivoAutenticado validarToken(String tokenClaro);

  /** Resultado da validação de um token de dispositivo: quem ele autentica e qual dispositivo é. */
  record DispositivoAutenticado(Long usuarioId, Long dispositivoId) {}
}
