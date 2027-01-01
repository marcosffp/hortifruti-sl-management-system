package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimentoDiaVenda;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CieloRecebimentoDiaVendaRepository
    extends JpaRepository<CieloRecebimentoDiaVenda, Long> {

  List<CieloRecebimentoDiaVenda> findByRecebimentoIdIn(Collection<Long> recebimentoIds);

  @Modifying
  @Query(
      "delete from CieloRecebimentoDiaVenda d where d.recebimentoId in "
          + "(select r.id from CieloRecebimento r where r.estabelecimento = :estabelecimento)")
  void deleteByEstabelecimento(@Param("estabelecimento") String estabelecimento);
}
