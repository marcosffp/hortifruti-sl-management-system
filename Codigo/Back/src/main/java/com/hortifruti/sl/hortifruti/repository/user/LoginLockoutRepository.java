package com.hortifruti.sl.hortifruti.repository.user;

import com.hortifruti.sl.hortifruti.model.user.LoginLockout;
import com.hortifruti.sl.hortifruti.model.user.LoginLockout.IdentifierType;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LoginLockoutRepository extends JpaRepository<LoginLockout, Long> {
  Optional<LoginLockout> findByIdentifierTypeAndIdentifier(
      IdentifierType identifierType, String identifier);

  /**
   * Leitura com bloqueio de escrita ({@code SELECT ... FOR UPDATE}): serializa as atualizações
   * concorrentes do mesmo contador e lê o valor MAIS RECENTE confirmado (não o snapshot da
   * transação), evitando perda de incrementos. Deve ser chamada dentro de uma transação.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select l from LoginLockout l where l.identifierType = :type and l.identifier = :identifier")
  Optional<LoginLockout> findForUpdate(
      @Param("type") IdentifierType type, @Param("identifier") String identifier);

  /**
   * Cria a linha do contador se ainda não existir, de forma atômica no banco: nunca lança violação
   * de unicidade (a UNIQUE {@code uk_login_lockouts_type_identifier} continua valendo) e, sendo
   * {@code ON DUPLICATE KEY UPDATE}, já adquire o bloqueio exclusivo da linha existente — sem
   * deixar a sessão do Hibernate em estado inconsistente, como acontecia ao capturar a exceção.
   */
  @Modifying
  @Query(
      value =
          "INSERT INTO login_lockouts (identifier_type, identifier, failed_attempts,"
              + " lockout_level, updated_at) VALUES (:type, :identifier, 0, 0, :now)"
              + " ON DUPLICATE KEY UPDATE identifier = identifier",
      nativeQuery = true)
  int insertIfAbsent(
      @Param("type") String type,
      @Param("identifier") String identifier,
      @Param("now") LocalDateTime now);
}
