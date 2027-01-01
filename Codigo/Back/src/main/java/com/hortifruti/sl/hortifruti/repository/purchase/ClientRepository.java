package com.hortifruti.sl.hortifruti.repository.purchase;

import com.hortifruti.sl.hortifruti.model.purchase.Client;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClientRepository extends JpaRepository<Client, Long> {
  Optional<Client> findByEmail(String email);

  Optional<Client> findByClientName(String clientName);

  Optional<Client> findByClientNameIgnoreCase(String clientName);

  Optional<Client> findByNicknameIgnoreCase(String nickname);

  Optional<Client> findByDocument(String document);

  // Só para ESCOLHER cliente (listas, seletores, matching). Ler o cliente de um registro existente
  // continua sendo findById, que não filtra — senão agrupamentos antigos perdem o nome.
  List<Client> findByAtivoTrue();

  Page<Client> findByAtivoTrue(Pageable pageable);
}
