package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloAlerta;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CieloAlertaRepository extends JpaRepository<CieloAlerta, Long> {

  List<CieloAlerta> findByEstabelecimentoOrderByIdAsc(String estabelecimento);

  @Modifying
  @Query("delete from CieloAlerta a where a.estabelecimento = :estabelecimento")
  void deleteByEstabelecimento(@Param("estabelecimento") String estabelecimento);
}
