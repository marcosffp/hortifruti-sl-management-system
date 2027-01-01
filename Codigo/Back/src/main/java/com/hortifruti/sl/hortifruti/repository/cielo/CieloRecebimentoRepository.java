package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloRecebimento;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CieloRecebimentoRepository extends JpaRepository<CieloRecebimento, Long> {

  List<CieloRecebimento> findByEstabelecimentoOrderByDataPagamentoAsc(String estabelecimento);

  @Modifying
  @Query("delete from CieloRecebimento r where r.estabelecimento = :estabelecimento")
  void deleteByEstabelecimento(@Param("estabelecimento") String estabelecimento);
}
