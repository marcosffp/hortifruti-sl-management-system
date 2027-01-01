package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloRecusada;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CieloRecusadaRepository extends JpaRepository<CieloRecusada, Long> {

  @Query(
      "select r from CieloRecusada r where r.vendaId in "
          + "(select v.id from CieloVenda v where v.estabelecimento = :estabelecimento)")
  List<CieloRecusada> findByEstabelecimento(@Param("estabelecimento") String estabelecimento);

  @Modifying
  @Query(
      "delete from CieloRecusada r where r.vendaId in "
          + "(select v.id from CieloVenda v where v.estabelecimento = :estabelecimento)")
  void deleteByEstabelecimento(@Param("estabelecimento") String estabelecimento);
}
