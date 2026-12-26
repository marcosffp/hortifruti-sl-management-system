package com.hortifruti.sl.hortifruti.architecture.negativo;

import com.hortifruti.sl.hortifruti.model.User;
import com.hortifruti.sl.hortifruti.repository.purchase.TabelaPrecoClienteRepository;

/** Violação deliberada, só para provar que as regras de controller NÃO são vacuosas. */
public class ControllerQueAcessaRepositorio {
  TabelaPrecoClienteRepository repository;

  User usuario() {
    return null;
  }
}
