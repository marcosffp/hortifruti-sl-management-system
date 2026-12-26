package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloStatusCategoria;
import com.hortifruti.sl.hortifruti.model.cielo.CieloVenda;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CieloVendaRepository extends JpaRepository<CieloVenda, Long> {

  List<CieloVenda> findByEstabelecimentoAndStatusCategoriaOrderByDataVendaAscHoraVendaAsc(
      String estabelecimento, CieloStatusCategoria statusCategoria);

  List<CieloVenda> findByIdIn(Collection<Long> ids);

  @Modifying
  @Query("delete from CieloVenda v where v.estabelecimento = :estabelecimento")
  void deleteByEstabelecimento(@Param("estabelecimento") String estabelecimento);
}
