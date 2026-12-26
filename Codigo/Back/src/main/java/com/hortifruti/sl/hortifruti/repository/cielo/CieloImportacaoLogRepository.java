package com.hortifruti.sl.hortifruti.repository.cielo;

import com.hortifruti.sl.hortifruti.model.cielo.CieloImportacaoLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CieloImportacaoLogRepository extends JpaRepository<CieloImportacaoLog, Long> {

  List<CieloImportacaoLog> findByEstabelecimentoOrderByEnviadoEmDescIdDesc(String estabelecimento);
}
