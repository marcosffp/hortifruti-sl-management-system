package com.hortifruti.sl.hortifruti.repository.purchase;

import com.hortifruti.sl.hortifruti.model.purchase.CombinedScoreStatusHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CombinedScoreStatusHistoryRepository
    extends JpaRepository<CombinedScoreStatusHistory, Long> {

  List<CombinedScoreStatusHistory> findByCombinedScoreIdOrderByIdAsc(Long combinedScoreId);
}
